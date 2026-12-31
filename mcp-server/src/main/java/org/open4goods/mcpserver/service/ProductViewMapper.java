package org.open4goods.mcpserver.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.open4goods.mcpserver.client.dto.FrontApiDtos.AttributeConfig;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.BrandCriterionSource;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.CategoryDetails;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.CriterionDetail;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.CriterionScale;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ImpactScoreConfig;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ImpactScoreStatus;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.IndexedAttribute;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Offers;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Price;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.PriceHistory;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.PriceHistoryEntry;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.PriceTrend;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Product;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Score;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.dto.ToolResults;
import org.open4goods.mcpserver.dto.ToolResults.AttributeView;
import org.open4goods.mcpserver.dto.ToolResults.CriterionView;
import org.open4goods.mcpserver.dto.ToolResults.CriterionWeightView;
import org.open4goods.mcpserver.dto.ToolResults.GradeView;
import org.open4goods.mcpserver.dto.ToolResults.ImpactScoreView;
import org.open4goods.mcpserver.dto.ToolResults.OfferView;
import org.open4goods.mcpserver.dto.ToolResults.PriceTrendView;
import org.open4goods.mcpserver.dto.ToolResults.ProductSummary;
import org.open4goods.mcpserver.dto.ToolResults.SourceView;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Maps front-api products to the views returned to agents.
 *
 * <p>The ImpactScore is {@code scores.ECOSCORE.value}, out of 20, as on the product page. A product
 * is {@link ImpactScoreView#rated() rated} only when it has that value and its V2 status is not
 * {@code NOT_RATED}; outside the covered categories it is never rated.</p>
 *
 * <p>The criteria of a product are the keys of its category's ImpactScore matrix
 * ({@code impactScoreConfig.criteriasPonderation}); the composite scores of the product page (energy, durability...)
 * are not criteria and are left out. A criterion counts when the product has a measured (not virtual) relative
 * score: the V2 ImpactScore is {@code 4 × Σ w × relativ.value / Σ w} over those criteria
 * ({@code EcoScoreAggregationService}), so each criterion is shown with {@code relativ.value × 4} and its weight
 * renormalised over the criteria filled in.</p>
 */
@Service
public class ProductViewMapper {

    /** Key of the ImpactScore in {@code scores.scores}. */
    public static final String IMPACT_SCORE_KEY = "ECOSCORE";

    /** Condition values of front-api offers. */
    public static final String NEW = "NEW";
    public static final String OCCASION = "OCCASION";
    /** Refurbished: counted as second-hand ({@link #OCCASION}) by every reader here (GOU-4578). */
    public static final String REFURBISHED = "REFURBISHED";

    /** Not rated: the product has no category yet, which says nothing about whether its category is rated. */
    public static final String UNCLASSIFIED = "UNCLASSIFIED";

    /** Not rated: the product belongs to a known category that Nudger does not rate. */
    public static final String CATEGORY_NOT_COVERED = "CATEGORY_NOT_COVERED";

    /** No position: the category still uses methodology 1, whose ranks the server does not show. */
    static final String METHODOLOGY_V1 = "METHODOLOGY_V1";

    /** No position: the product had no offer at the last scoring run, which keeps its score but not its rank. */
    static final String NOT_IN_LAST_RANKING = "NOT_IN_LAST_RANKING";

    /** Indexed attribute holding the energy label as the site shows it ({@code A+}, not EPREL's {@code AP}). */
    static final String ENERGY_CLASS_KEY = "CLASSE_ENERGY";

    /** Length of an EAN-13, the form of the GTIN in the product URLs. */
    static final int GTIN_LENGTH = 13;

    /** Fewest price records for a median: the site's price verdict uses the same floor. */
    static final int MIN_HISTORY_POINTS = 3;

    /**
     * The attribute that sizes a product of a category, with its unit and the band within which another product of
     * the category is comparable in use: a 3 place-settings dishwasher and a 14 place-settings one are not the same
     * purchase, yet the ImpactScore ranks them in one list, where some consumptions count as they are (water per
     * cycle) and others relative to the capacity (energy efficiency index). Read from the indexed attributes, which
     * product cards, the product sheet and the site-wide search all carry.
     *
     * <p>Bands, read on beta on 2026-11-29: place settings and kilograms are whole numbers, 1 apart (a 13 place
     * settings dishwasher compares with 12 to 14, an 8 kg washing machine with 7 to 9); refrigerator and oven volumes
     * are spread litre by litre, so their band is relative (262 L: 222.7 to 301.3 L; 70 L: 59.5 to 80.5 L); TV
     * diagonals come in steps of 3 to 10 inches (55 inches: 49.5 to 60.5, so 50, 55 and 58).</p>
     *
     * <p>Smartphone storage (in GB on beta: 64, 128, 256, 512, 1024) is sold in steps, so its band has no tolerance:
     * only the same storage compares.</p>
     *
     * <p>The typical maximum of a category bounds the plausible sizes: above ten times it, a value is a data error
     * (a width read as a volume) and the size counts as unknown.</p>
     */
    static final Map<String, Capacity> CAPACITIES = Map.of(
            "dishwasher", new Capacity("PLACE_SETTINGS", "couverts", 1, false, 16),
            "washing-machine", new Capacity("WASHING_CAPACITY", "kg", 1, false, 13),
            "refrigerator", new Capacity("TOTAL_VOLUME", "L", 0.15, true, 900),
            "oven", new Capacity("OVEN_CAPACITY", "L", 0.15, true, 125),
            "tv", new Capacity("DIAGONALE_POUCES", "pouces", 0.10, true, 115),
            "smartphones", new Capacity("STORAGE_CAPACITY", "Go", 0, false, 1024));

    /** Sizes above this many times the typical maximum of their category are data errors. */
    static final int IMPLAUSIBLE_FACTOR = 10;

    /**
     * Order of offers: cheapest first, then by merchant name, then new before used. front-api returns offers of equal
     * price in no stable order, so without the tie-break the best offer changed merchant from one call to the next.
     */
    static final Comparator<Price> OFFER_ORDER = Comparator
            .comparing(Price::price, Comparator.nullsLast(Comparator.<Double>naturalOrder()))
            .thenComparing(price -> price.datasourceName() == null ? "" : price.datasourceName().toLowerCase(Locale.ROOT))
            .thenComparing(price -> isUsed(price.condition()) ? 1 : 0);

    private static final Set<String> NOT_CRITERIA = Set.of(IMPACT_SCORE_KEY, "DATA_QUALITY");

    /** Name of a brand criterion of {@code explain_impact_score} (GOU-4438): it has no attribute configuration. */
    static final Map<String, String> BRAND_CRITERION_NAMES = Map.of("BRAND_RELIABILITY", "Fiabilité de la marque");
    /** Name of the source of a brand criterion, by front-api's {@code source} id. */
    static final Map<String, String> BRAND_SOURCES = Map.of("FNAC_DARTY_SERVICE_BAROMETER",
            "Baromètre SAV Fnac Darty (note de fiabilité de la marque, 0 à 200)");
    /** Scope of a brand criterion: out of the coverage (rule R1, decision of 2026-12-07). */
    static final String BRAND_CRITERION_NOTE = "Donnée de marque, hors couverture : la même valeur pour tous les "
            + "produits de la marque et de la famille du baromètre ; elle ne rend jamais un produit noté, et sans "
            + "valeur son poids est réparti sur les critères du produit.";
    /**
     * The same datum in methodology 3: without value the criterion is left out of the score, which is the sum of the
     * points of the criteria that count.
     */
    static final String BRAND_CRITERION_NOTE_V3 = "Donnée de marque, hors couverture : la même valeur pour tous les "
            + "produits de la marque et de la famille du baromètre ; elle ne rend jamais un produit noté, et sans "
            + "valeur le critère ne compte pas dans la note.";
    /** First methodology version whose scores front-api explains itself, on the frozen scale of the category. */
    static final int FROZEN_SCALE_VERSION = 3;
    /** {@code status} of a criterion that does not apply to the product (front-api, methodology 3). */
    static final String NOT_APPLICABLE = "notApplicable";
    /** front-api's {@code level} of the products among the best of their category. */
    static final String TOP_LEVEL = "excellent";
    private static final Pattern EPREL_PLUS_CLASS = Pattern.compile("([A-G])(P{1,3})");
    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");

    private final LinkService linkService;
    private final boolean usualPriceMerchantOnly;

    /**
     * @param linkService public link builder
     * @param properties  server settings ({@code mcp.usual-price-merchant-only})
     */
    public ProductViewMapper(LinkService linkService, McpServerProperties properties) {
        this.linkService = linkService;
        this.usualPriceMerchantOnly = properties.isUsualPriceMerchantOnly();
    }

    /**
     * @param product         front-api product
     * @param categoryCovered whether the product category is an enabled Nudger category
     * @param condition       {@link #NEW}, {@link #OCCASION} or {@code null} (best offer of any condition)
     * @param channel         MCP client channel for the offer link
     * @return the product line
     */
    public ProductSummary summary(Product product, boolean categoryCovered, String condition, String channel) {
        return summary(product, categoryCovered, condition, channel, true);
    }

    /**
     * @param product         front-api product
     * @param categoryCovered whether the product category is an enabled Nudger category
     * @param condition       {@link #NEW}, {@link #OCCASION} or {@code null} (best offer of any condition)
     * @param channel         MCP client channel for the offer link
     * @param includeLinks    false to leave the {@code /contrib/} link out of the best offer (price only)
     * @return the product line
     */
    public ProductSummary summary(Product product, boolean categoryCovered, String condition, String channel,
            boolean includeLinks) {
        Offers offers = product.offers();
        return new ProductSummary(
                gtin(product.gtin()),
                name(product),
                product.identity() == null ? null : product.identity().brand(),
                product.identity() == null ? null : product.identity().model(),
                vertical(product),
                categoryCovered,
                capacity(product),
                impactScore(product, categoryCovered),
                offers == null ? null : offers.offersCount(),
                hasUsedOffers(offers),
                bestOffer(offers, condition, channel, includeLinks),
                linkService.productUrl(product.fullSlug()),
                null);
    }

    /**
     * Technical attributes of a product: its indexed (typed) attributes, named and ordered as configured for
     * its category, with their unit. Without category configuration, only the attributes front-api could name.
     *
     * @param product front-api product
     * @param details configuration of the product category, when known
     * @return the attributes, possibly empty
     */
    public List<AttributeView> attributes(Product product, Optional<CategoryDetails> details) {
        Map<String, IndexedAttribute> indexed = indexed(product);
        if (indexed.isEmpty()) {
            return List.of();
        }
        Map<String, AttributeConfig> configs = attributeConfigs(details);
        List<AttributeView> attributes = new ArrayList<>();
        if (!configs.isEmpty()) {
            for (AttributeConfig config : configs.values()) {
                IndexedAttribute attribute = indexed.get(config.key());
                if (attribute == null || !StringUtils.hasText(attribute.value()) || NOT_CRITERIA.contains(config.key())) {
                    continue;
                }
                String name = StringUtils.hasText(config.name()) ? config.name() : attribute.name();
                attributes.add(new AttributeView(config.key(), name, attribute.value().trim(), unit(config)));
            }
            return attributes;
        }
        indexed.entrySet().stream()
                .filter(entry -> entry.getValue() != null && StringUtils.hasText(entry.getValue().value()))
                .filter(entry -> !NOT_CRITERIA.contains(entry.getKey()))
                .filter(entry -> StringUtils.hasText(entry.getValue().name()) && !entry.getKey().equals(entry.getValue().name()))
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> attributes.add(new AttributeView(entry.getKey(), entry.getValue().name(),
                        entry.getValue().value().trim(), null)));
        return attributes;
    }

    /**
     * @param product         front-api product
     * @param categoryCovered whether the product category is an enabled Nudger category
     * @return the ImpactScore view, never {@code null}
     */
    public ImpactScoreView impactScore(Product product, boolean categoryCovered) {
        if (!categoryCovered) {
            return new ImpactScoreView(false, null, null, null, null, null,
                    vertical(product) == null ? UNCLASSIFIED : CATEGORY_NOT_COVERED, null, null);
        }
        ImpactScoreStatus status = product.scores() == null ? null : product.scores().impactScore();
        Double value = impactScoreValue(product);
        Integer category = status == null ? null : status.currentMethodologyVersion();
        if (status != null && "NOT_RATED".equals(status.status())) {
            return new ImpactScoreView(false, null, null, null, null, null,
                    status.notRatedReason() == null ? "NOT_SCORED" : status.notRatedReason(), null, category);
        }
        if (value == null) {
            return new ImpactScoreView(false, null, null, null, null, null, "NOT_SCORED", null, category);
        }
        // The version of the score, not of the category: between the deployment of a version and its batch, front-api
        // still shows the score of the version before.
        Integer methodology = status == null || status.methodologyVersion() == null ? category
                : status.methodologyVersion();
        if (status == null || methodology == null) {
            return new ImpactScoreView(true, round(value), null, null, null, null, null, null, methodology);
        }
        if (methodology < 2) {
            return new ImpactScoreView(true, round(value), null, null, null, null, null, METHODOLOGY_V1, methodology);
        }
        boolean v3 = methodology >= FROZEN_SCALE_VERSION;
        Integer known = v3 ? status.realCriteriaCount() : null;
        Integer total = v3 ? status.totalCriteriaCount() : null;
        Double possibleMin = v3 ? round(status.possibleMin()) : null;
        Double possibleMax = v3 ? round(status.possibleMax()) : null;
        Integer position = status.position();
        // A product without offer is rated and not ranked (GOU-5825): front-api then gives no position, and a
        // position or a count of 0 would be the same answer, never "0 out of 0".
        if (position == null || position < 1 || status.ratedCount() == null || status.ratedCount() < 1) {
            return new ImpactScoreView(true, round(value), null, null, null, null, null, NOT_IN_LAST_RANKING,
                    methodology, known, total, possibleMin, possibleMax);
        }
        // From version 3 the position is told by betterThanPercent alone: no level word.
        return new ImpactScoreView(true, round(value), position, status.ratedCount(), status.betterThanPercent(),
                v3 ? null : status.level(), null, null, methodology, known, total, possibleMin, possibleMax);
    }

    /**
     * @param product front-api product
     * @return whether a score of methodology 3 is in the best level of its category for front-api ({@code level}):
     *         the view no longer carries the key of the level, the tools say it in a sentence
     */
    public static boolean amongTheBestInVersionThree(Product product) {
        ImpactScoreStatus status = product.scores() == null ? null : product.scores().impactScore();
        return status != null && status.methodologyVersion() != null
                && status.methodologyVersion() >= FROZEN_SCALE_VERSION && status.position() != null
                && TOP_LEVEL.equals(status.level());
    }

    /**
     * Criteria of the ImpactScore matrix of the product's category, joined to the product's scores, the scores of
     * the filled criteria first, heaviest first. Each methodology weights them as the api does
     * ({@code EcoScoreAggregationService}):
     * <ul>
     * <li>methodology 2 ({@code generateV2EcoScore}): only the measured criteria count, their weights spread over
     * them, so the ImpactScore is {@code Σ weightPercent × scoreOn20 / 100}; an imputed (virtual) or missing
     * criterion has neither score nor weight;</li>
     * <li>methodology 1 ({@code generateEcoScore}): an imputed score counts, flagged {@code imputed}, and no weight is
     * given. The api weights every criterion in the whole matrix and gives a missing one the fallback of its
     * missing-value policy, which front-api does not expose: the matrix weights did not reproduce the score (12.5 shown,
     * 11.67 or 12.71 from the weights on beta), so an agent would explain a figure that does not add up.</li>
     * <li>methodology 3 (GOU-5825): nothing is weighted here. The criteria are those front-api gives with the score
     * ({@code impactScore.criteria}, {@link #detailedCriteria}), with their status and their points. A category in
     * version 3 without that detail (a score of the version before, still shown until the batch, or a score
     * front-api does not explain) gives no criteria: the weights of the matrix did not make that score.</li>
     * </ul>
     * <p>A brand criterion ({@code impactScoreConfig.brandCriteria}) is a brand datum, out of the coverage: an entry
     * of type {@code brand} with its source, as in {@link #criteriaWeights}, when the product has its value; without
     * value, it is not listed, as its weight is spread over the product's criteria (rule R1).</p>
     * <p>A criterion whose relative score front-api does not give is listed without score: the api relativises its
     * absolute value then, with the cohort's normalisation, which front-api does not expose either.</p>
     *
     * @param product front-api product
     * @param details configuration of the product category (matrix, methodology and attribute names)
     * @return the criteria, empty without matrix, when the product has no score of it, or in methodology 3 without
     *         front-api's detail
     */
    public List<CriterionView> criteria(Product product, Optional<CategoryDetails> details) {
        Map<String, Score> scores = product.scores() == null || product.scores().scores() == null ? Map.of()
                : product.scores().scores();
        ImpactScoreStatus status = product.scores() == null ? null : product.scores().impactScore();
        if (status != null && status.criteria() != null) {
            return detailedCriteria(status.criteria(), scores, details);
        }
        int version = methodologyVersion(product, details);
        if (version >= FROZEN_SCALE_VERSION) {
            // No detail from front-api: the score of the version before, or one the engine does not explain.
            return List.of();
        }
        Map<String, Double> weights = matrix(details);
        if (weights.isEmpty()) {
            return List.of();
        }
        boolean v2 = version >= 2;
        Map<String, Double> scored = new LinkedHashMap<>();
        weights.forEach((key, weight) -> {
            Double scoreOn20 = relativeOn20(scores.get(key), !v2);
            if (scoreOn20 != null) {
                scored.put(key, scoreOn20);
            }
        });
        if (scored.isEmpty()) {
            return List.of();
        }
        double weightBase = scored.keySet().stream().mapToDouble(weights::get).sum();
        Map<String, AttributeConfig> configs = attributeConfigs(details);
        Map<String, BrandCriterionSource> brandCriteria = brandCriteria(details);
        List<CriterionView> criteria = new ArrayList<>();
        List<CriterionView> missing = new ArrayList<>();
        weights.forEach((key, weight) -> {
            Score score = scores.get(key);
            Double scoreOn20 = scored.get(key);
            BrandCriterionSource brand = brandCriteria.get(key);
            if (brand != null) {
                // A brand datum, never a product measure: without value, its weight is spread (rule R1).
                if (scoreOn20 != null) {
                    criteria.add(new CriterionView(key, BRAND_CRITERION_NAMES.getOrDefault(key, key), round2(scoreOn20),
                            v2 ? round2(weight / weightBase * 100) : null,
                            Boolean.TRUE.equals(score.virtual()) ? Boolean.TRUE : null, ToolResults.BRAND_CRITERION,
                            BRAND_SOURCES.getOrDefault(brand.source(), brand.source()), brand.edition(), brand.url(),
                            BRAND_CRITERION_NOTE));
                }
                return;
            }
            String name = criterionName(key, configs, score);
            if (scoreOn20 != null) {
                criteria.add(new CriterionView(key, name, round2(scoreOn20), v2 ? round2(weight / weightBase * 100) : null,
                        Boolean.TRUE.equals(score.virtual()) ? Boolean.TRUE : null));
            }
            else {
                missing.add(new CriterionView(key, name, null, null, null));
            }
        });
        criteria.addAll(missing);
        return criteria;
    }

    /**
     * Criteria of a score of methodology 3, as front-api explains it ({@code impactScore.criteria}): nothing is
     * computed here. The criteria that count come first, in front-api's order (heaviest first), then those that do
     * not apply to the product. {@code scoreOn20} is the score counted, the low value of the category for an
     * unknown criterion; {@code weightPercent} is the weight applied, over the criteria that count.
     */
    private static List<CriterionView> detailedCriteria(List<CriterionDetail> detail, Map<String, Score> scores,
            Optional<CategoryDetails> details) {
        Map<String, AttributeConfig> configs = attributeConfigs(details);
        Map<String, BrandCriterionSource> brandCriteria = brandCriteria(details);
        List<CriterionView> counted = new ArrayList<>();
        List<CriterionView> notApplicable = new ArrayList<>();
        for (CriterionDetail line : detail) {
            if (line == null || line.criterion() == null) {
                continue;
            }
            String key = line.criterion();
            boolean counts = !NOT_APPLICABLE.equals(line.status());
            Double scoreOn20 = counts && line.relativeValue() != null ? round2(line.relativeValue() * 4) : null;
            Double weightPercent = counts && line.maxPoints() != null ? round2(line.maxPoints() * 5) : null;
            Double points = counts ? round2(line.points()) : null;
            Double maxPoints = counts ? round2(line.maxPoints()) : null;
            BrandCriterionSource brand = brandCriteria.get(key);
            CriterionView view = brand == null && !ToolResults.BRAND_CRITERION.equals(line.type())
                    ? new CriterionView(key, criterionName(key, configs, scores.get(key)), scoreOn20, weightPercent,
                            null, null, null, null, null, null, line.status(), points, maxPoints,
                            StringUtils.hasText(line.valueLabel()) ? line.valueLabel().trim() : null)
                    : new CriterionView(key, BRAND_CRITERION_NAMES.getOrDefault(key, key), scoreOn20, weightPercent,
                            null, ToolResults.BRAND_CRITERION,
                            brand == null ? null : BRAND_SOURCES.getOrDefault(brand.source(), brand.source()),
                            brand == null ? null : brand.edition(), brand == null ? null : brand.url(),
                            BRAND_CRITERION_NOTE_V3, line.status(), points, maxPoints);
            (counts ? counted : notApplicable).add(view);
        }
        counted.addAll(notApplicable);
        return counted;
    }

    /**
     * @return the methodology version of the category: the one of its matrix, else the one front-api gives with the
     *         product ({@code currentMethodologyVersion}), else 1 (the api's default). Before version 3 a score shown
     *         is always of that version; from version 3, {@link #criteria} reads front-api's detail instead
     */
    private static int methodologyVersion(Product product, Optional<CategoryDetails> details) {
        Integer category = details.map(CategoryDetails::impactScoreConfig).map(ImpactScoreConfig::methodologyVersion)
                .orElse(null);
        if (category != null) {
            return category;
        }
        ImpactScoreStatus status = product.scores() == null ? null : product.scores().impactScore();
        return status == null || status.currentMethodologyVersion() == null ? 1 : status.currentMethodologyVersion();
    }

    /**
     * @param details configuration of a category
     * @return the criteria of its ImpactScore matrix, heaviest first, with their weight in percent from methodology 2
     *         (see {@link #criteria}) and, in methodology 3, the reason of the weight and the frozen scale front-api
     *         gives ({@code impactScoreConfig.criteria})
     */
    public List<CriterionWeightView> criteriaWeights(Optional<CategoryDetails> details) {
        Map<String, Double> weights = matrix(details);
        double total = weights.values().stream().mapToDouble(Double::doubleValue).sum();
        boolean v2 = details.map(CategoryDetails::impactScoreConfig).map(ImpactScoreConfig::methodologyVersion)
                .orElse(1) >= 2;
        Map<String, AttributeConfig> configs = attributeConfigs(details);
        Map<String, BrandCriterionSource> brandCriteria = brandCriteria(details);
        Map<String, CriterionScale> scales = scales(details);
        return weights.entrySet().stream()
                .map(entry -> {
                    Double weight = v2 ? round(entry.getValue() / total * 100) : null;
                    BrandCriterionSource brand = brandCriteria.get(entry.getKey());
                    CriterionScale scale = scales.get(entry.getKey());
                    AttributeConfig config = configs.get(entry.getKey());
                    CriterionWeightView view = brand == null
                            ? new CriterionWeightView(entry.getKey(), criterionName(entry.getKey(), configs, null),
                                    weight, null, null, null, null, null)
                            : new CriterionWeightView(entry.getKey(), BRAND_CRITERION_NAMES.getOrDefault(entry.getKey(),
                                    entry.getKey()), weight, ToolResults.BRAND_CRITERION,
                                    BRAND_SOURCES.getOrDefault(brand.source(), brand.source()), brand.edition(),
                                    brand.url(), scale == null ? BRAND_CRITERION_NOTE : BRAND_CRITERION_NOTE_V3);
                    return scale == null ? view : withScale(view, scale, config == null ? null : unit(config));
                })
                .toList();
    }

    /**
     * @param details configuration of a category
     * @return the criteria of its frozen scale by key ({@code impactScoreConfig.criteria}, methodology 3); empty before
     */
    private static Map<String, CriterionScale> scales(Optional<CategoryDetails> details) {
        Map<String, CriterionScale> scales = new LinkedHashMap<>();
        details.map(CategoryDetails::impactScoreConfig).map(ImpactScoreConfig::criteria)
                .ifPresent(criteria -> criteria.stream()
                        .filter(criterion -> criterion != null && criterion.criterion() != null)
                        .forEach(criterion -> scales.putIfAbsent(criterion.criterion(), criterion)));
        return scales;
    }

    /**
     * @return the criterion with the reason of its weight and its frozen scale, the scores out of 20 as everywhere in
     *         the tools (front-api gives them out of 5)
     */
    private static CriterionWeightView withScale(CriterionWeightView view, CriterionScale scale, String unit) {
        List<SourceView> sources = scale.sources() == null ? List.of() : scale.sources().stream()
                .filter(source -> source != null && StringUtils.hasText(source.url()))
                .map(source -> new SourceView(StringUtils.hasText(source.title()) ? source.title() : source.url(),
                        source.url()))
                .toList();
        List<GradeView> grades = scale.grades() == null ? List.of() : scale.grades().stream()
                .filter(grade -> grade != null && grade.grade() != null && grade.relativeValue() != null)
                .map(grade -> new GradeView(grade.grade(), round2(grade.relativeValue() * 4)))
                .toList();
        boolean bounds = scale.worstValue() != null && scale.bestValue() != null;
        return new CriterionWeightView(view.id(), view.name(), view.weightPercent(), view.type(), view.source(),
                view.edition(), view.sourceUrl(), view.note(),
                StringUtils.hasText(scale.reason()) ? scale.reason().trim() : null, sources.isEmpty() ? null : sources,
                bounds ? unit : null, scale.scaleType(), scale.worstValue(), scale.bestValue(),
                grades.isEmpty() ? null : grades, scale.lowValue() == null ? null : round2(scale.lowValue() * 4));
    }

    /**
     * @param details configuration of a category
     * @return its active brand criteria ({@code impactScoreConfig.brandCriteria}, GOU-4438) by criterion key
     */
    private static Map<String, BrandCriterionSource> brandCriteria(Optional<CategoryDetails> details) {
        Map<String, BrandCriterionSource> brandCriteria = new LinkedHashMap<>();
        details.map(CategoryDetails::impactScoreConfig).map(ImpactScoreConfig::brandCriteria)
                .ifPresent(sources -> sources.stream()
                        .filter(source -> source != null && source.criterion() != null)
                        .forEach(source -> brandCriteria.putIfAbsent(source.criterion(), source)));
        return brandCriteria;
    }

    /**
     * @param product front-api product
     * @return the size of the product with its unit ({@link #CAPACITIES}), {@code null} when its category has none
     *         or the product does not fill it in
     */
    public String capacity(Product product) {
        Capacity capacity = capacityOf(vertical(product));
        if (capacity == null) {
            return null;
        }
        IndexedAttribute attribute = indexed(product).get(capacity.key());
        if (attribute == null) {
            return null;
        }
        String value = attribute.numericValue() != null && Double.isFinite(attribute.numericValue())
                ? BigDecimal.valueOf(attribute.numericValue()).stripTrailingZeros().toPlainString()
                : attribute.value() == null ? null : attribute.value().trim();
        return StringUtils.hasText(value) ? value + " " + capacity.unit() : null;
    }

    /**
     * @param categoryId category identifier, possibly {@code null}
     * @return the sizing attribute of the category ({@link #CAPACITIES}), {@code null} when it has none
     */
    static Capacity capacityOf(String categoryId) {
        return categoryId == null ? null : CAPACITIES.get(categoryId);
    }

    /**
     * @param product front-api product
     * @return the size of the product as a number, in the unit of {@link #CAPACITIES}: the indexed numeric value,
     *         else its text when it is a plain number; {@code null} when its category has no size, the product does
     *         not fill it in, or the value is not plausible (0 or less, above {@value #IMPLAUSIBLE_FACTOR} times the
     *         typical maximum of the category)
     */
    static Double capacityValue(Product product) {
        Capacity capacity = capacityOf(vertical(product));
        IndexedAttribute attribute = capacity == null ? null : indexed(product).get(capacity.key());
        if (attribute == null) {
            return null;
        }
        Double value = attribute.numericValue() != null ? attribute.numericValue()
                : CategoryCatalogService.number(attribute.value());
        return value != null && Double.isFinite(value) && value > 0
                && value <= (double) capacity.typicalMax() * IMPLAUSIBLE_FACTOR ? value : null;
    }

    /**
     * The energy label as the site shows it: the indexed {@code CLASSE_ENERGY} attribute, else the raw EPREL class
     * with its plus signs restored (EPREL writes {@code A+} as {@code AP}).
     *
     * @param product front-api product
     * @return the energy class, {@code null} when unknown
     */
    public static String energyClass(Product product) {
        IndexedAttribute attribute = indexed(product).get(ENERGY_CLASS_KEY);
        if (attribute != null && StringUtils.hasText(attribute.value())) {
            return attribute.value().trim();
        }
        String eprel = product.eprel() == null ? null : product.eprel().energyClass();
        if (!StringUtils.hasText(eprel)) {
            return null;
        }
        String code = eprel.trim().toUpperCase(Locale.ROOT);
        Matcher matcher = EPREL_PLUS_CLASS.matcher(code);
        return matcher.matches() ? matcher.group(1) + "+".repeat(matcher.group(2).length()) : code;
    }

    /**
     * @param product   front-api product
     * @param condition {@link #NEW} or {@link #OCCASION}
     * @param limit     maximum offers
     * @param channel   MCP client channel
     * @return the cheapest offers of that condition with a tracked link, in {@link #OFFER_ORDER}
     */
    public List<OfferView> offers(Product product, String condition, int limit, String channel) {
        return conditionOffers(product.offers(), condition).stream()
                .sorted(OFFER_ORDER)
                .map(price -> offer(price, channel, true))
                .filter(Objects::nonNull)
                .limit(limit)
                .toList();
    }

    /**
     * @param offers    offers facet of the product, possibly {@code null}
     * @param condition {@link #NEW} or {@link #OCCASION}
     * @return the price facts of that condition, its usual price read from the merchant of its shown offer;
     *         {@code null} when front-api has none
     */
    public PriceTrendView prices(Offers offers, String condition) {
        if (offers == null) {
            return null;
        }
        boolean used = isUsed(condition);
        Price shown = shownPrice(offers, condition);
        return prices(used ? offers.occasionTrend() : offers.newTrend(),
                used ? offers.occasionHistory() : offers.newHistory(),
                used ? offers.occasionMerchantHistory() : offers.newMerchantHistory(),
                shown == null ? null : shown.datasourceName());
    }

    /**
     * @param trend           trend of one condition
     * @param history         best price history of the same condition
     * @param merchantHistory history of each merchant of the same condition (GOU-3211), possibly {@code null}
     * @param merchant        merchant of the shown offer of that condition, {@code null} when none
     * @return the price facts, {@code null} when front-api has none
     */
    PriceTrendView prices(PriceTrend trend, PriceHistory history, List<PriceHistoryEntry> merchantHistory,
            String merchant) {
        if (trend == null && history == null) {
            return null;
        }
        Double lowest = trend != null && trend.historicalLowestPrice() != null ? trend.historicalLowestPrice()
                : history != null && history.lowest() != null ? history.lowest().price() : null;
        LocalDate lowestDate = history != null && history.lowest() != null ? date(history.lowest().timestamp()) : null;
        List<PriceHistoryEntry> entries = finite(history == null ? null : history.entries());
        LocalDate since = entries.stream()
                .map(PriceHistoryEntry::timestamp)
                .filter(Objects::nonNull)
                .min(Long::compare)
                .map(ProductViewMapper::date)
                .orElse(null);
        UsualPrice usual = usualPrice(finite(merchantHistory), entries, merchant, usualPriceMerchantOnly);
        return new PriceTrendView(
                trend == null ? null : round2(trend.actualPrice()),
                trend == null ? null : trendLabel(trend.trend()),
                trend == null ? null : round2(trend.variation()),
                trend == null ? null : trend.lastPriceDatasourceName(),
                round2(lowest),
                lowestDate,
                round2(usual.price()),
                usual.merchant(),
                history == null || history.highest() == null ? null : round2(history.highest().price()),
                since);
    }

    /**
     * The usual price of a history and the merchant it comes from (GOU-3000).
     *
     * @param price    the usual price, {@code null} when the history gives none
     * @param merchant the merchant whose median it is, {@code null} for the median of all records
     */
    record UsualPrice(Double price, String merchant) {
    }

    /**
     * @param entries history entries, possibly {@code null}
     * @return the entries with a finite price, possibly empty
     */
    private static List<PriceHistoryEntry> finite(List<PriceHistoryEntry> entries) {
        return entries == null ? List.of()
                : entries.stream()
                        .filter(Objects::nonNull)
                        .filter(entry -> entry.price() != null && Double.isFinite(entry.price()))
                        .toList();
    }

    /**
     * The usual price of the shown offer's merchant (GOU-3215): the median of its own records in the merchant
     * history, when it has at least {@link #MIN_HISTORY_POINTS} there, whether it holds the best price or not.
     * Otherwise the rule on the best price history, {@link #bestPriceUsualPrice}: while the merchant history is still
     * short (it starts with GOU-3211), and for a product without vertical, which has none.
     *
     * <p>Not capped: the merchant history records every price of every merchant with an offer, so the median of all
     * its records is a mix of merchants, and the reasons of the cap on the best price history no longer hold. The
     * merchant's records are its own prices, not only the days it held the best price: its median is its regular
     * price, never another merchant's promotion nor a marketplace placeholder.
     *
     * <p>The site's price verdict applies the same rule ({@code calculateUsualPrice} in
     * {@code frontend/app/utils/_product-verdict.ts}); both are tested on the cases of
     * {@code frontend/app/utils/_usual-price-cases.json}. Change both together.
     *
     * @param merchantEntries merchant history records with a finite price
     * @param entries         best price history records with a finite price
     * @param merchant        merchant of the shown offer, {@code null} when none
     * @param merchantOnly    {@code mcp.usual-price-merchant-only}, for the best price history rule
     * @return the usual price, never {@code null} itself
     */
    static UsualPrice usualPrice(List<PriceHistoryEntry> merchantEntries, List<PriceHistoryEntry> entries,
            String merchant, boolean merchantOnly) {
        if (merchant != null) {
            Double own = median(merchantEntries.stream()
                    .filter(entry -> merchant.equals(entry.datasourceName()))
                    .map(PriceHistoryEntry::price)
                    .toList());
            if (own != null) {
                return new UsualPrice(own, merchant);
            }
        }
        return bestPriceUsualPrice(entries, merchant, merchantOnly);
    }

    /**
     * The usual price read in the best price history, when the merchant history lacks 3 records of the shown
     * merchant: the median of the shown offer's merchant, when it has at least {@link #MIN_HISTORY_POINTS} records,
     * capped by the median of all records. Without those records, none (GOU-3205); with {@code merchantOnly} off, the
     * median of all records, the rule before GOU-3205.
     *
     * <p>The history records the best price of each day, whatever its merchant. On a day without the cheap merchant,
     * a marketplace seller's placeholder price enters it (rueducommerce.fr at 1,031 EUR, fnac.com at 1,000 EUR), and
     * each such day pulls the median of all records up: 902 EUR for a washing machine sold 340 to 430 EUR by
     * e.leclerc. The shown merchant's own median ignores those prices.
     *
     * <p>It is capped by the median of all records, for two reasons. A merchant that is always expensive (fnac.com
     * at 1,000 EUR) must not make its own price usual: the cap keeps the price flagged high. And a merchant only
     * records a price when it holds the best one, so another merchant's records may all be promotions: taking the
     * lowest median of any merchant would make a promotional price usual and flag the regular prices high. The shown
     * merchant's median is never another merchant's promotion.
     *
     * <p>Without 3 records of the shown merchant, there is no usual price (GOU-3205). The history records a price
     * only when the best price changes, with its merchant, and the records that predate GOU-3000 have no merchant:
     * most merchants never reach 3 records, and the median of all records they would fall back on is the polluted
     * one above (339.99 EUR at e.leclerc called 62 % below a usual 902.45 EUR). No figure beats a wrong one.
     *
     * @param entries      history records with a finite price
     * @param merchant     merchant of the shown offer, {@code null} when none
     * @param merchantOnly {@code mcp.usual-price-merchant-only}: no usual price without 3 records of the merchant
     * @return the usual price, never {@code null} itself
     */
    static UsualPrice bestPriceUsualPrice(List<PriceHistoryEntry> entries, String merchant, boolean merchantOnly) {
        Double all = median(entries.stream().map(PriceHistoryEntry::price).toList());
        UsualPrice fallback = new UsualPrice(merchantOnly ? null : all, null);
        if (all == null || merchant == null) {
            return fallback;
        }
        Double own = median(entries.stream()
                .filter(entry -> merchant.equals(entry.datasourceName()))
                .map(PriceHistoryEntry::price)
                .toList());
        if (own == null) {
            return fallback;
        }
        return own <= all ? new UsualPrice(own, merchant) : new UsualPrice(all, null);
    }

    /**
     * The GTIN as the site writes it in the product URL: a string of digits, padded to 13 with leading zeros as the
     * api sanitises barcodes ({@code BarcodeValidationService.sanitize}); a JSON number would drop the zero of
     * {@code 0684910432559}. A GTIN-14 keeps its 14 digits.
     *
     * @param code product id of front-api, possibly {@code null}
     * @return the GTIN, {@code null} without code
     */
    public static String gtin(Long code) {
        if (code == null) {
            return null;
        }
        String digits = Long.toString(code);
        return digits.length() >= GTIN_LENGTH ? digits : "0".repeat(GTIN_LENGTH - digits.length()) + digits;
    }

    /**
     * @param product front-api product
     * @return the display name used on the site
     */
    public String name(Product product) {
        if (product.names() != null && product.names().displayName() != null) {
            return product.names().displayName();
        }
        if (product.identity() != null && product.identity().bestName() != null) {
            return product.identity().bestName();
        }
        return product.base() == null ? null : product.base().bestName();
    }

    /**
     * @param product front-api product
     * @return the ImpactScore out of 20, clamped as on the site, or {@code null}
     */
    public static Double impactScoreValue(Product product) {
        if (product.scores() == null || product.scores().scores() == null) {
            return null;
        }
        Score score = product.scores().scores().get(IMPACT_SCORE_KEY);
        if (score == null || score.value() == null || !Double.isFinite(score.value())) {
            return null;
        }
        return Math.max(0, Math.min(score.value(), 20));
    }

    /**
     * @param prices prices, possibly empty
     * @return their median, {@code null} below {@link #MIN_HISTORY_POINTS} prices
     */
    static Double median(List<Double> prices) {
        if (prices.size() < MIN_HISTORY_POINTS) {
            return null;
        }
        List<Double> sorted = prices.stream().sorted().toList();
        int middle = sorted.size() / 2;
        return sorted.size() % 2 == 1 ? sorted.get(middle) : (sorted.get(middle - 1) + sorted.get(middle)) / 2;
    }

    /**
     * The best offer of a condition, chosen here in {@link #OFFER_ORDER} among the offers that have a tracked link,
     * so that it is the same with or without links and from one call to the next. front-api's own best offer is the
     * fallback when it lists no offer per condition.
     */
    private OfferView bestOffer(Offers offers, String condition, String channel, boolean includeLinks) {
        return offer(shownPrice(offers, condition), channel, includeLinks);
    }

    /**
     * @param offers    offers facet, possibly {@code null}
     * @param condition {@link #NEW}, {@link #OCCASION} or {@code null} for every condition
     * @return the offer {@link #bestOffer} shows for that condition, {@code null} when none
     */
    private Price shownPrice(Offers offers, String condition) {
        if (offers == null) {
            return null;
        }
        List<Price> candidates = conditionOffers(offers, condition);
        if (candidates.isEmpty()) {
            Price best = switch (condition == null ? "" : condition) {
                case NEW -> offers.bestNewOffer();
                case OCCASION -> offers.bestOccasionOffer();
                default -> offers.bestPrice();
            };
            candidates = best == null ? List.of() : List.of(best);
        }
        return candidates.stream()
                .sorted(OFFER_ORDER)
                .filter(price -> offer(price, "", false) != null)
                .findFirst()
                .orElse(null);
    }

    /**
     * @param offers    offers facet, possibly {@code null}
     * @param condition {@link #NEW}, {@link #OCCASION} or {@code null} for every condition
     * @return the priced offers of that condition, possibly empty
     */
    private static List<Price> conditionOffers(Offers offers, String condition) {
        if (offers == null || offers.offersByCondition() == null) {
            return List.of();
        }
        return offers.offersByCondition().entrySet().stream()
                .filter(entry -> condition == null || (entry.getKey() != null && isUsed(condition) == isUsed(entry.getKey())))
                .map(Map.Entry::getValue)
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .filter(Objects::nonNull)
                .filter(price -> price.price() != null)
                .toList();
    }

    private static boolean hasUsedOffers(Offers offers) {
        // A product card has no hasOccasions flag: its used offers tell.
        return offers != null && (Boolean.TRUE.equals(offers.hasOccasions()) || offers.bestOccasionOffer() != null
                || !conditionOffers(offers, OCCASION).isEmpty());
    }

    /**
     * An offer is only shown when it has a tracked link, so that the best offer is the same with or without links.
     */
    private OfferView offer(Price price, String channel, boolean includeLink) {
        if (price == null) {
            return null;
        }
        String link = linkService.offerLink(price.affiliationToken(), price.url(), channel);
        if (link == null) {
            return null;
        }
        return new OfferView(price.datasourceName(), conditionLabel(price.condition()), round2(price.price()),
                includeLink ? link : null);
    }

    /**
     * @return the positive weights of the category's ImpactScore matrix, heaviest first (then by key)
     */
    private static Map<String, Double> matrix(Optional<CategoryDetails> details) {
        Map<String, Double> weights = new LinkedHashMap<>();
        details.map(CategoryDetails::impactScoreConfig)
                .map(ImpactScoreConfig::criteriasPonderation)
                .ifPresent(ponderation -> ponderation.entrySet().stream()
                        .filter(entry -> entry.getKey() != null && entry.getValue() != null)
                        .filter(entry -> Double.isFinite(entry.getValue()) && entry.getValue() > 0)
                        .sorted(Map.Entry.<String, Double>comparingByValue().reversed()
                                .thenComparing(Map.Entry.comparingByKey()))
                        .forEach(entry -> weights.put(entry.getKey(), entry.getValue())));
        return weights;
    }

    /**
     * @param score   score of a criterion, possibly {@code null}
     * @param imputed whether an imputed (virtual) score counts, as in methodology 1
     * @return its relative score out of 20, {@code null} when the criterion is missing, not relativised, or virtual
     *         and not counted
     */
    private static Double relativeOn20(Score score, boolean imputed) {
        if (score == null || (!imputed && Boolean.TRUE.equals(score.virtual())) || score.relativ() == null
                || score.relativ().value() == null || !Double.isFinite(score.relativ().value())) {
            return null;
        }
        return Math.max(0, Math.min(20, score.relativ().value() * 4));
    }

    /**
     * The label front-api gives a score: the attribute's score title, else its name, else the key.
     */
    private static String criterionName(String key, Map<String, AttributeConfig> configs, Score score) {
        AttributeConfig config = configs.get(key);
        if (config != null && StringUtils.hasText(config.scoreTitle())) {
            return config.scoreTitle().trim();
        }
        if (config != null && StringUtils.hasText(config.name())) {
            return config.name().trim();
        }
        return score != null && StringUtils.hasText(score.name()) ? score.name().trim() : key;
    }

    private static Map<String, AttributeConfig> attributeConfigs(Optional<CategoryDetails> details) {
        Map<String, AttributeConfig> configs = new LinkedHashMap<>();
        details.map(CategoryDetails::attributesConfig)
                .filter(config -> config.configs() != null)
                .ifPresent(config -> config.configs().stream()
                        .filter(Objects::nonNull)
                        .filter(attribute -> attribute.key() != null)
                        .forEach(attribute -> configs.putIfAbsent(attribute.key(), attribute)));
        return configs;
    }

    private static Map<String, IndexedAttribute> indexed(Product product) {
        return product.attributes() == null || product.attributes().indexedAttributes() == null ? Map.of()
                : product.attributes().indexedAttributes();
    }

    private static String vertical(Product product) {
        return product.base() == null ? null : product.base().vertical();
    }

    private static LocalDate date(Long timestamp) {
        return timestamp == null ? null : Instant.ofEpochMilli(timestamp).atZone(PARIS).toLocalDate();
    }

    private static String unit(AttributeConfig config) {
        if (StringUtils.hasText(config.unit())) {
            return config.unit().trim();
        }
        return StringUtils.hasText(config.suffix()) ? config.suffix().trim() : null;
    }

    private static String conditionLabel(String condition) {
        return isUsed(condition) ? "occasion" : "neuf";
    }

    /**
     * @param condition a front-api offer condition, possibly {@code null}
     * @return {@code true} when it names second-hand stock: {@link #OCCASION} or {@link #REFURBISHED}, and any value
     *         other than {@link #NEW} a newer front-api may send
     */
    static boolean isUsed(String condition) {
        return condition != null && !NEW.equals(condition);
    }

    private static String trendLabel(String trend) {
        if (trend == null) {
            return null;
        }
        return switch (trend) {
            case "PRICE_DECREASE" -> "baisse";
            case "PRICE_INCREASE" -> "hausse";
            case "PRICE_STABLE" -> "stable";
            default -> null;
        };
    }

    static Double round(Double value) {
        return value == null ? null : Math.round(value * 10) / 10.0;
    }

    /** Prices keep their cents: a price rounded to one decimal once put the lowest price above the current one. */
    static Double round2(Double value) {
        return value == null ? null : Math.round(value * 100) / 100.0;
    }

    /**
     * Attribute that sizes the products of a category, and the band of comparable sizes around a value.
     *
     * @param key       indexed attribute key
     * @param unit      unit shown after the value
     * @param tolerance  half-width of the comparison band: in the unit, or a fraction of the value when relative
     * @param relative   whether {@code tolerance} is a fraction of the value
     * @param typicalMax largest size usually sold in the category, in the unit
     */
    record Capacity(String key, String unit, double tolerance, boolean relative, int typicalMax) {

        /** Index path of the attribute, filtered as a range: a fixed field of the code, never an agent's key. */
        String field() {
            return "attributes.indexed." + key + ".numericValue";
        }

        /**
         * @param value size of the reference product
         * @return the lowest comparable size, rounded to one decimal
         */
        double min(double value) {
            return round(value - halfWidth(value));
        }

        /**
         * @param value size of the reference product
         * @return the highest comparable size, rounded to one decimal
         */
        double max(double value) {
            return round(value + halfWidth(value));
        }

        private double halfWidth(double value) {
            return relative ? Math.abs(value) * tolerance : tolerance;
        }
    }
}
