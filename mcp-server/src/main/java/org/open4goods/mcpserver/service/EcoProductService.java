package org.open4goods.mcpserver.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.open4goods.mcpserver.client.FrontApiClient;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Agg;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.AggregationBucket;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.AggregationRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.AggregationResult;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Category;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.CategoryDetails;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Filter;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.FilterRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.GlobalSearchRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.GlobalSearchResponse;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.GlobalSearchResult;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ImpactScoreConfig;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Offers;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Product;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ProductSearchRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ProductSearchResponse;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ReservedPlaces;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.SortOption;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.SortRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.VerticalGroup;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.SubCategory;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.dto.ToolInputs.SearchQuery;
import org.open4goods.mcpserver.dto.ToolResults.AttributeView;
import org.open4goods.mcpserver.dto.ToolResults.CategoriesResult;
import org.open4goods.mcpserver.dto.ToolResults.ComparedProduct;
import org.open4goods.mcpserver.dto.ToolResults.ComparisonResult;
import org.open4goods.mcpserver.dto.ToolResults.CriterionView;
import org.open4goods.mcpserver.dto.ToolResults.CriterionWeightView;
import org.open4goods.mcpserver.dto.ToolResults.MethodologyResult;
import org.open4goods.mcpserver.dto.ToolResults.NotCoveredProduct;
import org.open4goods.mcpserver.dto.ToolResults.OfferView;
import org.open4goods.mcpserver.dto.ToolResults.PositionLevelView;
import org.open4goods.mcpserver.dto.ToolResults.PriceAdviceResult;
import org.open4goods.mcpserver.dto.ToolResults.PriceTrendView;
import org.open4goods.mcpserver.dto.ToolResults.ProductSheet;
import org.open4goods.mcpserver.dto.ToolResults.ProductSummary;
import org.open4goods.mcpserver.dto.ToolResults.SearchResult;
import org.open4goods.mcpserver.dto.ToolResults.UsedAlternativesResult;
import org.open4goods.mcpserver.exception.InvalidInputException;
import org.open4goods.mcpserver.exception.NotFoundException;
import org.open4goods.mcpserver.service.ModelVariants.Line;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Logic of the Nudger MCP tools.
 *
 * <p>Rules shared by every tool:</p>
 * <ul>
 * <li>the ranking is the ImpactScore or the price, never anything tied to the commission;</li>
 * <li>a product without ImpactScore is never recommended as an eco choice;</li>
 * <li>outside the covered categories, the answer says so instead of scoring;</li>
 * <li>logs carry the tool and the GTIN or category, never the text typed by the user.</li>
 * </ul>
 *
 * <p>A search checks {@code maxPrice}, {@code condition} and the active offer on the offer the agent sees, never on
 * the index alone (see {@link OfferCriteria}).</p>
 */
@Service
public class EcoProductService {

    /**
     * Affiliation disclosure attached to every result holding merchant links: a fact, with no instruction to the
     * assistant (owner decision of 2026-11-29, directory policies).
     */
    public static final String DISCLOSURE = "Les liens marchands sont des liens affiliés : Nudger peut percevoir une "
            + "commission, sans effet sur le classement.";

    static final String SORT_IMPACT = "impact";
    static final String SORT_PRICE = "prix";

    /**
     * Values of {@code sortBy} published in the {@code inputSchema}, which the SDK enforces before the tool runs: the
     * French ones and the English {@code price} agents send.
     */
    public static final List<String> SORT_VALUES = List.of(SORT_IMPACT, SORT_PRICE, "price");

    /**
     * Values of {@code condition} published in the {@code inputSchema}: the French ones, the refurbished the
     * description mentions, and their English spellings.
     */
    public static final List<String> CONDITION_VALUES = List.of("neuf", "occasion", "reconditionné", "new", "used",
            "refurbished");

    /** A GTIN as {@link #parseGtin(String)} accepts it: 8 to 14 digits, surrounding spaces allowed. */
    public static final String GTIN_PATTERN = "^\\s*\\d{8,14}\\s*$";

    static final String SIGNAL_RULE = "Historique suivi par Nudger depuis historySince. PRIX_BAS : prix actuel à moins "
            + "de 5 % du plus bas historique, tous marchands confondus. PRIX_ELEVE : au moins 10 % au-dessus du prix "
            + "habituel (medianPrice : médiane des prix de medianMerchant, le marchand de la meilleure offre, quand il "
            + "a au moins 3 relevés, plafonnée par la médiane de tous les relevés ; chaque changement de prix compte une "
            + "fois). PRIX_HABITUEL : entre les deux. DONNEES_INSUFFISANTES : pas de prix habituel (marchand de la "
            + "meilleure offre sans 3 relevés) et prix actuel loin du plus bas historique.";
    /**
     * Not rated: the product's score comes from another methodology version, or for a product without offers from
     * another revision of the matrix (GOU-4734), and was not computed again yet.
     */
    static final String OUTDATED_METHOD = "OUTDATED_METHOD";
    static final String UNCLASSIFIED_NOTE = "Nudger n'a pas encore classé ce produit dans une catégorie : il n'a pas "
            + "d'ImpactScore pour l'instant, ce qui ne veut pas dire que Nudger ne note pas ce type de produit. Ne le "
            + "présente pas comme un choix écologique. Pour un modèle noté équivalent, cherche dans la catégorie "
            + "(search_products avec categoryId, voir list_categories).";
    static final String NO_RESULT_NOTE = "Aucun produit trouvé. L'index de Nudger est en français : reformule la "
            + "requête en français (type de produit, marque, modèle). Pour un code-barres, appelle get_product avec le "
            + "GTIN. Pour parcourir une catégorie notée, passe categoryId (voir list_categories), sans query.";

    private static final Logger LOGGER = LoggerFactory.getLogger(EcoProductService.class);
    /** Index path of the ImpactScore out of 20, sorted and filtered on. */
    static final String IMPACT_SORT_FIELD = "scores.ECOSCORE.value";
    /**
     * Index path of the cheapest offer of any condition, the only price front-api filters and sorts on. It is the
     * minimum over every offer of the product when it was last aggregated, older than two days ones included, while
     * front-api shows the offers of the last two days only ({@code OfferFreshnessService}): a shown offer is never
     * cheaper than this price.
     */
    static final String PRICE_FIELD = "price.minPrice.price";
    private static final String CONDITION_FIELD = "price.conditions";
    private static final String OFFERS_COUNT_FIELD = "offersCount";

    /** Most pages of products read for one category search, as {@code find_better_alternatives}. */
    static final int MAX_PAGES = 3;

    /**
     * Buckets of the histogram that bounds the indexed price of the products not read (see
     * {@link #certifiedPriceBound}).
     */
    static final int PRICE_BOUND_BUCKETS = 100;
    private static final String PRICE_BOUND_AGG = "indexedPrice";

    /**
     * Order of a price ranking: the price of the offer shown ({@link ProductSummary#bestOffer()}), then the GTIN, so
     * that equal prices keep the same order from one call to the next.
     */
    static final Comparator<ProductSummary> PRICE_ORDER = Comparator
            .comparing(EcoProductService::shownPrice, Comparator.nullsLast(Comparator.<Double>naturalOrder()))
            .thenComparing(ProductSummary::gtin, Comparator.nullsLast(Comparator.<String>naturalOrder()));
    /**
     * Rule of methodology 3 (GOU-5825), which takes the place of the rule of methodology 2 in the principles of a
     * category in version 3 ({@link #principles}): the score is a sum of points over every criterion that applies, and
     * an unknown value counts at the low value of the category.
     */
    static final String VERSION_THREE_RULE = "En méthodologie 3, celle de cette catégorie, l'ImpactScore est la somme "
            + "des points des critères (points dans criteria de get_product). Chaque critère qui s'applique au produit "
            + "compte avec son poids : une valeur inconnue (status unknown) compte à la valeur basse de la catégorie "
            + "(lowScoreOn20), et un critère sans objet pour le produit (status notApplicable) ne compte pas. La note "
            + "de chaque critère vient d'une échelle figée, la même pour tous les produits de la catégorie (worstValue "
            + "et bestValue, ou grades). possibleMin et possibleMax donnent l'ImpactScore qu'aurait le produit si ses "
            + "critères inconnus avaient la pire ou la meilleure valeur. La position se lit dans betterThanPercent : "
            + "mieux classé que X % des produits notés de la catégorie. Une note pas encore recalculée garde sa "
            + "version (impactScore.methodologyVersion) et n'a pas de détail par critère.";
    /** First and last words of the rule of methodology 2 in the principles, replaced for a category in version 3. */
    private static final String VERSION_TWO_RULE_START = "En méthodologie 2,";
    private static final String VERSION_TWO_RULE_END = "(voir criteria de get_product).";
    /** French sentence of each rule that gives the low value of a criterion (front-api {@code lowValueRule}). */
    private static final Map<String, String> LOW_VALUE_RULES = Map.of(
            "P25", "Valeur basse d'un critère : le premier quartile des notes des produits notés de la catégorie.",
            "WORST_QUARTER_MEAN", "Valeur basse d'un critère : la moyenne du quart le plus bas des notes des produits "
                    + "notés de la catégorie.",
            "P25_ELSE_MEAN", "Valeur basse d'un critère : le premier quartile des notes des produits notés de la "
                    + "catégorie, ou la moyenne de leur quart le plus bas quand ce quartile est la meilleure note.");
    private static final int SHEET_OFFERS = 3;
    private static final int USED_OFFERS = 5;
    /**
     * Principles of {@code explain_impact_score}, given as they are without category and for every category before
     * methodology 3: a sentence holds whatever the matrix of a category, and names no criterion that only some
     * categories weigh. For a category in version 3, {@link #principles} puts the rule of that version in place of the
     * rule of methodology 2.
     */
    private static final String PRINCIPLES = "L'ImpactScore note sur 20 l'impact environnemental d'un produit par "
            + "rapport aux autres produits de sa catégorie. Il combine plusieurs critères pondérés (consommation "
            + "d'énergie, réparabilité, durabilité, etc., selon la catégorie), à partir de données ouvertes (EPREL, "
            + "fabricants, indices officiels). La méthodologie est publique et ne dépend d'aucun partenariat "
            + "commercial. Un produit sans assez de données réelles n'est pas noté. En méthodologie 2, l'ImpactScore "
            + "est la moyenne des notes sur 20 des critères que le produit renseigne, pondérée par leurs poids : le "
            + "poids d'un critère absent est réparti sur les autres (voir criteria de get_product). Selon la catégorie "
            + "et le critère, une consommation est comptée telle quelle ou rapportée à la capacité ou à la taille de "
            + "l'appareil : explain_impact_score donne les critères d'une catégorie. La note et la position d'un "
            + "produit valent pour toute sa catégorie, toutes capacités confondues ; capacity donne la capacité d'un "
            + "produit, dans les catégories qui en ont une.";

    private final FrontApiClient frontApiClient;
    private final CategoryCatalogService catalog;
    private final CategoryFilterService filterService;
    private final ProductViewMapper mapper;
    private final LinkService linkService;
    private final McpServerProperties properties;

    /**
     * @param frontApiClient front-api client
     * @param catalog        covered categories
     * @param filterService  technical filters of the categories
     * @param mapper         product view mapper
     * @param linkService    public link builder
     * @param properties     server settings (result limits)
     */
    public EcoProductService(FrontApiClient frontApiClient, CategoryCatalogService catalog,
            CategoryFilterService filterService, ProductViewMapper mapper, LinkService linkService,
            McpServerProperties properties) {
        this.frontApiClient = frontApiClient;
        this.catalog = catalog;
        this.filterService = filterService;
        this.mapper = mapper;
        this.linkService = linkService;
        this.properties = properties;
    }

    /**
     * @return the covered categories
     */
    public CategoriesResult listCategories() {
        LOGGER.info("MCP tool list_categories");
        return new CategoriesResult(catalog.coveredCategories(),
                "Seules ces catégories ont un ImpactScore : Nudger ne note pas les autres types de produits.");
    }

    /**
     * Searches products, in one category (ranked by ImpactScore or price) or on the whole site.
     *
     * <p>Inside a category, the sub-category filters, the technical filters and the minimum ImpactScore narrow
     * the list; they never change its order. {@code maxPrice}, {@code condition} and the active offer are sent to
     * front-api as a first cut on the index, then checked on the offer shown ({@link OfferCriteria}), whatever
     * {@code activeOffersOnly}: turning it off cannot list products without offer.</p>
     *
     * @param search  criteria; {@code query} is mandatory without category
     * @param channel MCP client channel
     * @return the products
     */
    public SearchResult search(SearchQuery search, String channel) {
        // Sizes first: nothing the agent wrote reaches front-api before these checks.
        InputLimits.checkQuery(search.query());
        InputLimits.checkId("categoryId", search.categoryId());
        InputLimits.checkId("subcategoryId", search.subcategoryId());
        CategoryFilterService.checkBounds(search.filters());
        String normalizedCondition = normalizeCondition(search.condition());
        String normalizedSort = normalizeSort(search.sortBy());
        int size = clampLimit(search.limit());
        boolean activeOffersOnly = !Boolean.FALSE.equals(search.activeOffersOnly());
        boolean includeLinks = !Boolean.FALSE.equals(search.includeLinks());
        Double minImpactScore = search.minImpactScore();
        if (minImpactScore != null && (!Double.isFinite(minImpactScore) || minImpactScore < 0 || minImpactScore > 20)) {
            throw new InvalidInputException("minImpactScore doit être compris entre 0 et 20.");
        }
        List<Filter> filters = filters(search.maxPrice(), normalizedCondition, activeOffersOnly);
        String query = search.query();
        if (StringUtils.hasText(search.categoryId())) {
            OfferCriteria criteria = new OfferCriteria(search.maxPrice(), normalizedCondition,
                    SORT_PRICE.equals(normalizedSort));
            return withLimitNote(searchInCategory(search, filters, criteria, normalizedSort, size, includeLinks,
                    activeOffersOnly, channel), search.limit(), size);
        }
        if (StringUtils.hasText(search.subcategoryId()) || (search.filters() != null && !search.filters().isEmpty())
                || minImpactScore != null) {
            throw new InvalidInputException(
                    "subcategoryId, filters et minImpactScore demandent une catégorie (categoryId, voir list_categories).");
        }
        if (!StringUtils.hasText(query)) {
            throw new InvalidInputException("Donne une requête (query) ou une catégorie (categoryId, voir list_categories).");
        }
        LOGGER.info("MCP tool search_products site-wide");
        return withLimitNote(globalSearch(query.trim(), filterRequest(filters),
                new OfferCriteria(search.maxPrice(), normalizedCondition, false), size, includeLinks, activeOffersOnly,
                channel), search.limit(), size);
    }

    /**
     * Says the number of products applied when the agent asked for another: {@code limit} has no maximum in the
     * {@code inputSchema}, the server brings it within 1 and {@code mcp.max-results}.
     */
    private static SearchResult withLimitNote(SearchResult result, Integer requested, int applied) {
        String limit = limitNote(requested, applied);
        if (limit == null) {
            return result;
        }
        return new SearchResult(result.categoryId(), result.subcategoryId(), result.rankedBy(), result.products(),
                result.notCovered(), result.note() == null ? limit : result.note() + " " + limit, result.disclosure());
    }

    /**
     * @param gtin    product GTIN
     * @param channel MCP client channel
     * @return the product sheet
     */
    public ProductSheet productSheet(String gtin, String channel) {
        long code = parseGtin(gtin);
        LOGGER.info("MCP tool get_product gtin {}", code);
        Product product = requireProduct(code);
        boolean covered = catalog.isCovered(vertical(product));
        ProductSummary summary = mapper.summary(product, covered, null, channel);
        Offers offers = product.offers();
        Optional<CategoryDetails> details = covered ? frontApiClient.category(vertical(product)) : Optional.empty();
        List<AttributeView> attributes = mapper.attributes(product, details);
        return new ProductSheet(summary,
                ProductViewMapper.energyClass(product),
                covered ? mapper.criteria(product, details) : List.of(),
                attributes.isEmpty() ? null : attributes,
                others(product, ProductViewMapper.NEW, SHEET_OFFERS, channel, summary.bestOffer()),
                others(product, ProductViewMapper.OCCASION, SHEET_OFFERS, channel, summary.bestOffer()),
                offers == null ? null : mapper.prices(offers, ProductViewMapper.NEW),
                notRatedNote(summary),
                DISCLOSURE);
    }

    /**
     * @param best best offer of the product, already given by its line
     * @return the cheapest offers of a condition after the best one, which the agent already has: at most
     *         {@code limit}
     */
    private List<OfferView> others(Product product, String condition, int limit, String channel, OfferView best) {
        return mapper.offers(product, condition, limit + 1, channel).stream()
                .filter(offer -> !offer.equals(best))
                .limit(limit)
                .toList();
    }

    /**
     * @param summary product line
     * @return what the agent must say about a product that is not rated, {@code null} when it is rated
     */
    static String notRatedNote(ProductSummary summary) {
        if (summary.impactScore().rated()) {
            return null;
        }
        return switch (Objects.requireNonNullElse(summary.impactScore().notRatedReason(), "")) {
            case ProductViewMapper.UNCLASSIFIED -> UNCLASSIFIED_NOTE;
            case ProductViewMapper.CATEGORY_NOT_COVERED -> "Ce produit est dans une catégorie que Nudger ne note pas : "
                    + "pas d'ImpactScore, ne le présente pas comme un choix écologique.";
            case OUTDATED_METHOD -> "La note de ce produit date d'une autre version de la méthode ou de sa matrice "
                    + "et n'a pas encore été recalculée : pas d'ImpactScore à jour, ne le présente pas comme un choix "
                    + "écologique.";
            default -> "Nudger n'a pas assez de données fiables pour noter ce produit : ne le présente pas comme un "
                    + "choix écologique.";
        };
    }

    /**
     * @param gtins   two or three product GTINs
     * @param channel MCP client channel
     * @return the side by side comparison
     */
    public ComparisonResult compare(List<String> gtins, String channel) {
        if (gtins == null || gtins.size() > InputLimits.MAX_GTIN_LIST_SIZE) {
            throw new InvalidInputException("Donne entre 2 et " + properties.getMaxComparedProducts() + " GTIN.");
        }
        List<Long> codes = new ArrayList<>(new LinkedHashSet<>(gtins.stream().map(EcoProductService::parseGtin).toList()));
        if (codes.size() < 2 || codes.size() > properties.getMaxComparedProducts()) {
            throw new InvalidInputException("Donne entre 2 et " + properties.getMaxComparedProducts() + " GTIN différents.");
        }
        LOGGER.info("MCP tool compare_products gtins {}", codes);
        List<ComparedProduct> compared = new ArrayList<>();
        List<String> notFound = new ArrayList<>();
        for (Long code : codes) {
            Optional<Product> product = frontApiClient.product(code);
            if (product.isEmpty()) {
                notFound.add(ProductViewMapper.gtin(code));
                continue;
            }
            Product found = product.get();
            boolean covered = catalog.isCovered(vertical(found));
            List<CriterionView> criteria = covered ? mapper.criteria(found, frontApiClient.category(vertical(found)))
                    : List.of();
            compared.add(new ComparedProduct(mapper.summary(found, covered, null, channel),
                    ProductViewMapper.energyClass(found), criteria.isEmpty() ? null : criteria));
        }
        String best = compared.stream()
                .map(ComparedProduct::product)
                .filter(summary -> summary.impactScore().rated())
                .max(Comparator.comparing(summary -> summary.impactScore().scoreOn20()))
                .map(ProductSummary::gtin)
                .orElse(null);
        long categories = compared.stream().map(item -> item.product().categoryId()).filter(Objects::nonNull).distinct().count();
        String note = categories > 1
                ? "Produits de catégories différentes : leurs ImpactScore ne sont pas comparables entre eux."
                : "Seuls les produits notés (impactScore.rated) peuvent être départagés sur l'écologie.";
        return new ComparisonResult(compared, notFound.isEmpty() ? null : notFound, categories > 1 ? null : best, note,
                DISCLOSURE);
    }

    /**
     * @param gtin    product GTIN
     * @param channel MCP client channel
     * @return the used and refurbished offers of the product
     */
    public UsedAlternativesResult usedAlternatives(String gtin, String channel) {
        long code = parseGtin(gtin);
        LOGGER.info("MCP tool find_used_alternatives gtin {}", code);
        Product product = requireProduct(code);
        boolean covered = catalog.isCovered(vertical(product));
        ProductSummary summary = mapper.summary(product, covered, ProductViewMapper.OCCASION, channel);
        OfferView bestUsed = summary.bestOffer();
        List<OfferView> used = others(product, ProductViewMapper.OCCASION, USED_OFFERS, channel, bestUsed);
        Offers offers = product.offers();
        Double bestNew = offers == null || offers.bestNewOffer() == null ? null
                : ProductViewMapper.round2(offers.bestNewOffer().price());
        Double saving = null;
        if (bestNew != null && bestNew > 0 && bestUsed != null && bestUsed.price() != null) {
            saving = ProductViewMapper.round((bestNew - bestUsed.price()) / bestNew * 100);
        }
        String note = bestUsed == null
                ? "Aucune offre d'occasion ou reconditionnée n'est suivie pour ce produit en ce moment. Pour chercher "
                        + "de l'occasion dans sa catégorie, appelle search_products avec condition=occasion."
                : "Acheter d'occasion ou reconditionné évite l'impact de fabrication d'un produit neuf. "
                        + "Vérifie la garantie proposée par le vendeur.";
        return new UsedAlternativesResult(summary, bestNew, used, saving, offers == null ? null : mapper.prices(offers, ProductViewMapper.OCCASION),
                note, DISCLOSURE);
    }

    /**
     * @param gtin    product GTIN
     * @param channel MCP client channel
     * @return the price facts
     */
    public PriceAdviceResult priceAdvice(String gtin, String channel) {
        long code = parseGtin(gtin);
        LOGGER.info("MCP tool price_advice gtin {}", code);
        Product product = requireProduct(code);
        boolean covered = catalog.isCovered(vertical(product));
        Offers offers = product.offers();
        PriceTrendView newPrices = offers == null ? null : mapper.prices(offers, ProductViewMapper.NEW);
        PriceTrendView usedPrices = offers == null ? null : mapper.prices(offers, ProductViewMapper.OCCASION);
        Double current = newPrices != null && newPrices.currentPrice() != null ? newPrices.currentPrice()
                : offers == null || offers.bestNewOffer() == null ? null : offers.bestNewOffer().price();
        return new PriceAdviceResult(mapper.summary(product, covered, ProductViewMapper.NEW, channel), newPrices,
                usedPrices, signal(current, newPrices), SIGNAL_RULE,
                "Le signal décrit le prix actuel par rapport à l'historique suivi par Nudger, ce n'est pas une prévision.",
                DISCLOSURE);
    }

    /**
     * @param categoryId covered category identifier
     * @return the public ImpactScore methodology of the category
     */
    public MethodologyResult methodology(String categoryId) {
        if (!StringUtils.hasText(categoryId)) {
            return new MethodologyResult(null, null, null, null, null, null, PRINCIPLES, null,
                    linkService.methodologyUrl(), null, null, null);
        }
        Category category = catalog.requireCovered(categoryId);
        LOGGER.info("MCP tool explain_impact_score category {}", category.id());
        Optional<CategoryDetails> details = frontApiClient.category(category.id());
        ImpactScoreConfig config = details.map(CategoryDetails::impactScoreConfig).orElse(null);
        List<CriterionWeightView> criteria = mapper.criteriaWeights(details);
        boolean v3 = config != null && config.methodologyVersion() != null
                && config.methodologyVersion() >= ProductViewMapper.FROZEN_SCALE_VERSION;
        String principles = principles(v3);
        return new MethodologyResult(category.id(), category.verticalHomeTitle(),
                config == null ? null : config.methodologyVersion(),
                config == null ? null : config.methodologyRevision(),
                criteria.isEmpty() ? null : criteria,
                // Methodology 3 has no level word: betterThanPercent tells the position.
                v3 || config == null || config.positionLabels() == null ? null : config.positionLabels().stream()
                        .filter(Objects::nonNull)
                        .map(label -> new PositionLevelView(label.level(),
                                label.minBetterThan() == null ? null : ProductViewMapper.round(label.minBetterThan() * 100)))
                        .toList(),
                category.reservedPlaces() == null ? principles
                        : principles + " Un classement par ImpactScore donne d'abord "
                                + reservedPlacesText(category.reservedPlaces()) + ".",
                linkService.categoryUrl(category.verticalHomeUrl()),
                linkService.methodologyUrl(),
                v3 ? config.scaleRevision() : null,
                v3 ? config.scaleDate() : null,
                v3 && config.lowValueRule() != null
                        ? LOW_VALUE_RULES.getOrDefault(config.lowValueRule(), config.lowValueRule()) : null);
    }

    /**
     * @param v3 whether the category is in methodology 3
     * @return the principles; for a category in version 3, with the rule of that version in place of the rule of
     *         methodology 2
     */
    static String principles(boolean v3) {
        int start = PRINCIPLES.indexOf(VERSION_TWO_RULE_START);
        int end = PRINCIPLES.indexOf(VERSION_TWO_RULE_END, Math.max(start, 0));
        if (!v3) {
            return PRINCIPLES;
        }
        if (start < 0 || end < 0) {
            return PRINCIPLES + " " + VERSION_THREE_RULE;
        }
        return PRINCIPLES.substring(0, start) + VERSION_THREE_RULE
                + PRINCIPLES.substring(end + VERSION_TWO_RULE_END.length());
    }

    /**
     * Category search. front-api filters and sorts on the index: {@code maxPrice} on the cheapest offer of any
     * condition, the condition on the conditions of every offer, the active offer on the indexed offer count, the price
     * order on the cheapest offer, older than two days ones included. Every product read is checked again on the offer
     * shown ({@link OfferCriteria}), so a page may yield fewer products than it holds: up to {@value #MAX_PAGES} pages
     * are read until the limit is met or a page comes back short.
     *
     * <ul>
     * <li>ImpactScore order: front-api's, unrated products and products whose shown offer misses the criteria
     * removed; nothing is reordered.</li>
     * <li>Price order: the products kept are sorted on the price of their shown offer, and given only up to a price
     * that no product left unread can undercut ({@link #certifiedPriceBound}).</li>
     * </ul>
     * <p>Once ordered, the variants of a model are one line ({@link ModelVariants}): the first in the order stands for
     * them, and the limit counts models. When the pages run out full before the limit is met, the note says the list is
     * partial.</p>
     */
    private SearchResult searchInCategory(SearchQuery search, List<Filter> baseFilters, OfferCriteria criteria,
            String sort, int size, boolean includeLinks, boolean activeOffersOnly, String channel) {
        String categoryId = search.categoryId().trim();
        if (!catalog.isCovered(categoryId)) {
            // The raw value comes from the agent: only a validated category id is logged or returned as a field.
            LOGGER.info("MCP tool search_products in an uncovered category");
            return new SearchResult(null, null, null, List.of(), null, catalog.notCoveredMessage(categoryId), null);
        }
        Category category = catalog.requireCovered(categoryId);
        SubCategory subcategory = StringUtils.hasText(search.subcategoryId())
                ? catalog.requireSubcategory(category, search.subcategoryId())
                : null;
        List<Filter> filters = new ArrayList<>(baseFilters);
        if (subcategory != null) {
            filters.addAll(CategoryCatalogService.activatedFilters(subcategory));
        }
        if (search.filters() != null && !search.filters().isEmpty()) {
            // The keys list_category_filters gives (cached one hour), and no other.
            filters.addAll(filterService.toFilters(filterService.describe(categoryId), search.filters()));
        }
        if (search.minImpactScore() != null) {
            filters.add(new Filter(IMPACT_SORT_FIELD, "range", null, search.minImpactScore(), null));
        }
        LOGGER.info("MCP tool search_products in category {} subcategory {}", categoryId,
                subcategory == null ? "-" : subcategory.id());
        boolean byPrice = SORT_PRICE.equals(sort);
        SortOption sortOption = byPrice ? new SortOption(PRICE_FIELD, "asc") : new SortOption(IMPACT_SORT_FIELD, "desc");
        ProductSearchRequest request = new ProductSearchRequest(new SortRequest(List.of(sortOption)),
                filterRequest(filters));
        // Twice the page: unrated products and offers that miss the criteria are removed afterwards.
        int pageSize = Math.min(size * 2, properties.getMaxResults() * 2);
        Window window = readPages(categoryId, search.query(), request, pageSize, size, !byPrice, criteria,
                includeLinks, channel);

        List<ProductSummary> products;
        Double priceBound = null;
        if (byPrice) {
            // Grouped once sorted: the cheapest variant of a model stands for it.
            List<ProductSummary> sorted = ModelVariants.group(window.kept().stream()
                    .sorted(Comparator.comparing(Line::summary, PRICE_ORDER))
                    .toList());
            if (!window.exhausted() && !sorted.isEmpty()) {
                double ceiling = shownPrice(sorted.get(Math.min(size, sorted.size()) - 1));
                double bound = certifiedPriceBound(categoryId, search.query(), filters, ceiling, window.read());
                priceBound = bound;
                sorted = sorted.stream().filter(summary -> shownPrice(summary) <= bound).toList();
            }
            products = sorted.stream().limit(size).toList();
        }
        else {
            products = ModelVariants.group(window.kept()).stream().limit(size).toList();
        }
        boolean partial = !window.exhausted() && products.size() < size;

        List<String> notes = new ArrayList<>();
        if (window.unrated() > 0) {
            notes.add(window.unrated() + " produit(s) sans ImpactScore écarté(s) du classement.");
        }
        if (window.offerMismatches() > 0) {
            notes.add(window.offerMismatches() + " produit(s) écarté(s) : " + criteria.rejectionReason() + ".");
        }
        if (partial) {
            notes.add(partialNote(products.isEmpty(), window.read(), priceBound));
        }
        else if (products.isEmpty()) {
            String empty = "Aucun produit ne correspond à ces critères dans cette catégorie.";
            if (StringUtils.hasText(search.query())) {
                empty += " query cherche dans les noms des offres, en français : essaie sans query, ou avec la marque "
                        + "ou le modèle seulement, et restreins plutôt avec filters (voir list_category_filters).";
            }
            notes.add(empty);
        }
        String note = notes.isEmpty() ? null : String.join(" ", notes);
        return new SearchResult(categoryId, subcategory == null ? null : subcategory.id(),
                byPrice ? "prix croissant" : impactOrder(category.reservedPlaces(), linkService),
                products, null, withOffersNote(note, activeOffersOnly),
                products.isEmpty() || !includeLinks ? null : DISCLOSURE);
    }

    /** Label of front-api's ImpactScore order: the places the category reserves, if any (GOU-5744), then the scores. */
    static String impactOrder(ReservedPlaces reserved, LinkService linkService) {
        String order = "ImpactScore décroissant (" + linkService.methodologyUrl() + ")";
        return reserved == null ? order
                : order + ", après " + reservedPlacesText(reserved);
    }

    private static String reservedPlacesText(ReservedPlaces reserved) {
        return "les " + reserved.places() + " premières places de la catégorie, réservées aux produits dont au moins "
                + (int) Math.floor((reserved.minRealWeightCoverage() + 1e-9) * 100)
                + " % du poids des critères est renseigné : un produit mieux noté peut suivre";
    }

    /**
     * Reads up to {@value #MAX_PAGES} pages of front-api's order, keeping the products whose shown offer meets the
     * criteria (and rated ones only when {@code ratedOnly}), until {@code size} distinct models are kept
     * ({@link ModelVariants}) or a page comes back short.
     */
    private Window readPages(String categoryId, String query, ProductSearchRequest request, int pageSize, int size,
            boolean ratedOnly, OfferCriteria criteria, boolean includeLinks, String channel) {
        List<Line> kept = new ArrayList<>();
        ModelVariants.Counter models = new ModelVariants.Counter();
        Set<String> seen = new HashSet<>();
        int read = 0;
        int unrated = 0;
        int mismatches = 0;
        boolean exhausted = false;
        for (int page = 0; page < MAX_PAGES && models.models() < size; page++) {
            List<Product> products = frontApiClient.searchInCategory(categoryId, query, request, page, pageSize);
            read += products.size();
            for (Product product : products) {
                ProductSummary summary = mapper.summary(product, true, criteria.condition(), channel, includeLinks);
                if (summary.gtin() == null || !seen.add(summary.gtin())) {
                    continue;
                }
                if (ratedOnly && !summary.impactScore().rated()) {
                    unrated++;
                }
                else if (!criteria.accepts(summary)) {
                    mismatches++;
                }
                else {
                    Line line = ModelVariants.line(product, summary);
                    models.add(line);
                    kept.add(line);
                }
            }
            if (products.size() < pageSize) {
                exhausted = true;
                break;
            }
        }
        return new Window(kept, read, unrated, mismatches, exhausted);
    }

    /**
     * The highest price up to which a price ranking of the products read is final: no product left unread shows an
     * offer below it.
     *
     * <p>front-api sorts on the indexed price ({@link #PRICE_FIELD}) ascending, then the GTIN, and the {@code read}
     * products are the first ones of that order. The indexed price is the cheapest of every offer, the shown offer one
     * of them: a product shows no offer below its indexed price. So when at most {@code read} products have an indexed
     * price below a value, all of them were read, and every product left unread shows offers at that value or above.
     * One {@code POST /products} with the same query and filters, restricted to an indexed price below
     * {@code ceiling}, counts them, with a histogram of that price: when the count exceeds {@code read}, the bound is
     * the highest bucket start below which at most {@code read} products lie, down to the cent.</p>
     *
     * @param ceiling price of the last product the agent asked for, among the products kept
     * @param read    products read, from the first of front-api's order
     * @return the bound, {@code ceiling} at most
     */
    private double certifiedPriceBound(String categoryId, String query, List<Filter> filters, double ceiling,
            int read) {
        List<Filter> cheaper = new ArrayList<>(filters);
        cheaper.add(new Filter(PRICE_FIELD, "range", null, null, ceiling, null, Boolean.TRUE));
        Agg histogram = new Agg(PRICE_BOUND_AGG, PRICE_FIELD, "range", null, null, null,
                ceiling / PRICE_BOUND_BUCKETS);
        ProductSearchResponse response = frontApiClient.searchProducts(categoryId, query,
                new ProductSearchRequest(null, new AggregationRequest(List.of(histogram)), filterRequest(cheaper)),
                FrontApiClient.COUNT_INCLUDE, 0, 1);
        AggregationResult prices = response.aggregation(PRICE_BOUND_AGG);
        // The histogram counts too, should the total be missing.
        long below = Math.max(response.totalElements(), prices == null || prices.buckets() == null ? 0
                : prices.buckets().stream()
                        .filter(Objects::nonNull)
                        .filter(bucket -> bucket.count() != null)
                        .mapToLong(AggregationBucket::count)
                        .sum());
        if (below <= read) {
            return ceiling;
        }
        return Math.min(ceiling, histogramBound(prices, read));
    }

    /**
     * @param histogram histogram of the indexed price, buckets keyed by their start
     * @param read      products read
     * @return the highest bucket start below which at most {@code read} products lie, floored to the cent; 0 without
     *         histogram
     */
    static double histogramBound(AggregationResult histogram, int read) {
        if (histogram == null || histogram.buckets() == null) {
            return 0;
        }
        List<AggregationBucket> buckets = histogram.buckets().stream()
                .filter(Objects::nonNull)
                .filter(bucket -> !Boolean.TRUE.equals(bucket.missing()))
                .filter(bucket -> CategoryCatalogService.number(bucket.key()) != null && bucket.count() != null)
                .sorted(Comparator.comparingDouble(bucket -> CategoryCatalogService.number(bucket.key())))
                .toList();
        double bound = 0;
        long below = 0;
        for (AggregationBucket bucket : buckets) {
            if (below > read) {
                break;
            }
            bound = CategoryCatalogService.number(bucket.key());
            below += bucket.count();
        }
        // Down to the cent, from the decimal written: 215.6 * 100 is 21559.999... in binary.
        return Math.max(0, BigDecimal.valueOf(bound).setScale(2, RoundingMode.FLOOR).doubleValue());
    }

    /**
     * @param empty      whether no product is given
     * @param read       products read
     * @param priceBound price up to which a price ranking is final, {@code null} for the ImpactScore order
     * @return what the partial list means: never that nothing else exists
     */
    private static String partialNote(boolean empty, int read, Double priceBound) {
        if (priceBound != null) {
            String bound = "aucun produit non lu n'a d'offre sous " + priceNumber(priceBound) + " €";
            return empty
                    ? "Liste partielle : aucun produit conforme parmi les " + read + " premiers lus n'a un rang sûr "
                            + "par prix (" + bound + "), d'autres produits conformes peuvent suivre."
                    : "Liste partielle : " + read + " produits lus ; " + bound + ", d'autres produits conformes "
                            + "peuvent suivre au-delà.";
        }
        return empty
                ? "Liste partielle : aucun produit conforme parmi les " + read + " premiers lus, d'autres produits "
                        + "conformes peuvent suivre."
                : "Liste partielle : " + read + " produits lus, d'autres produits conformes peuvent suivre.";
    }

    /**
     * Site-wide search, by front-api's relevance: the products whose shown offer meets the criteria, variants of a model
     * as one line ({@link ModelVariants}), up to {@code size} models.
     */
    private SearchResult globalSearch(String query, FilterRequest filters, OfferCriteria criteria, int size,
            boolean includeLinks, boolean activeOffersOnly, String channel) {
        GlobalSearchResponse response = frontApiClient.globalSearch(new GlobalSearchRequest(query, filters, null, 0, size));
        // front-api pages the long tail only: the category groups come whole, so they are all checked here.
        List<Line> found = response == null || response.verticalGroups() == null ? List.of()
                : response.verticalGroups().stream()
                        .filter(Objects::nonNull)
                        .filter(group -> group.results() != null)
                        .flatMap(group -> group.results().stream().map(result -> covered(group, result)))
                        .filter(Objects::nonNull)
                        .map(entry -> ModelVariants.line(entry.product(), mapper.summary(entry.product(),
                                entry.covered(), criteria.condition(), channel, includeLinks)))
                        .toList();
        List<ProductSummary> products = ModelVariants.group(found.stream()
                .filter(line -> criteria.accepts(line.summary()))
                .toList()).stream().limit(size).toList();
        long mismatches = found.stream().filter(line -> !criteria.accepts(line.summary())).count();
        List<Product> uncovered = response == null ? List.of()
                : Stream.concat(stream(response.missingVerticalResults()), stream(response.accessoryResults()))
                        .map(GlobalSearchResult::product)
                        .filter(Objects::nonNull)
                        .toList();
        // The offers come with the hits of the same call: the line of get_product, without link whatever includeLinks.
        List<NotCoveredProduct> notCovered = uncovered.stream()
                .map(product -> mapper.summary(product, false, criteria.condition(), channel, false))
                .filter(criteria::accepts)
                .map(summary -> new NotCoveredProduct(summary.gtin(), summary.name(), summary.offersCount(),
                        shownPrice(summary) == null ? null : summary.bestOffer()))
                .limit(size)
                .toList();
        String note;
        if (products.isEmpty() && notCovered.isEmpty()) {
            note = mismatches > 0 ? "Aucun produit trouvé n'a une offre affichée qui respecte ces critères."
                    : NO_RESULT_NOTE;
        }
        else {
            note = "Résultats par pertinence. Pour classer par ImpactScore, relance avec categoryId (voir list_categories).";
        }
        if (mismatches > 0) {
            note += " " + mismatches + " produit(s) écarté(s) : " + criteria.rejectionReason() + ".";
        }
        if (!notCovered.isEmpty()) {
            // front-api sets apart the hits without category (not classified yet, or accessories): their category may
            // well be rated.
            note += " Les produits de notCovered ne sont classés dans aucune catégorie notée (pas encore classés, ou "
                    + "accessoires) : pas d'ImpactScore, ne les présente pas comme des choix écologiques. Leur bestOffer "
                    + "est le meilleur prix parmi les marchands suivis, pour l'état demandé si condition est donné ; "
                    + "get_product donne les liens de leurs offres.";
        }
        return new SearchResult(null, null, "pertinence", products, notCovered.isEmpty() ? null : notCovered,
                withOffersNote(note, activeOffersOnly), products.isEmpty() || !includeLinks ? null : DISCLOSURE);
    }

    private static String withOffersNote(String note, boolean activeOffersOnly) {
        if (activeOffersOnly) {
            return note;
        }
        String offers = "La recherche Nudger ne liste que des produits ayant une offre active, même avec activeOffersOnly=false.";
        return note == null ? offers : note + " " + offers;
    }

    private CoveredProduct covered(VerticalGroup group, GlobalSearchResult result) {
        if (result == null || result.product() == null) {
            return null;
        }
        String vertical = group.verticalId() != null ? group.verticalId() : vertical(result.product());
        return new CoveredProduct(result.product(), catalog.isCovered(vertical));
    }

    /**
     * Price signal of {@link #SIGNAL_RULE}. The high mark is the usual price of the history
     * ({@code ProductViewMapper.usualPrice}, GOU-3000), not front-api's average: that average is the plain mean of the
     * price changes, which a short-lived expensive offer pulls far above the usual price (760 EUR for a 340 EUR
     * product). Without usual price, a price that is not low is neither usual nor high (GOU-3205).
     */
    static String signal(Double current, PriceTrendView prices) {
        if (current == null || prices == null) {
            return "DONNEES_INSUFFISANTES";
        }
        if (prices.lowestPrice() != null && current <= prices.lowestPrice() * 1.05) {
            return "PRIX_BAS";
        }
        if (prices.medianPrice() == null) {
            return "DONNEES_INSUFFISANTES";
        }
        return current >= prices.medianPrice() * 1.10 ? "PRIX_ELEVE" : "PRIX_HABITUEL";
    }

    static List<Filter> filters(Double maxPrice, String condition, boolean activeOffersOnly) {
        List<Filter> filters = new ArrayList<>();
        if (maxPrice != null) {
            if (!Double.isFinite(maxPrice) || maxPrice <= 0) {
                throw new InvalidInputException("maxPrice doit être positif.");
            }
            filters.add(new Filter(PRICE_FIELD, "range", null, null, maxPrice));
        }
        if (condition != null) {
            // second-hand also covers refurbished stock (GOU-4578)
            filters.add(new Filter(CONDITION_FIELD, "term", ProductViewMapper.OCCASION.equals(condition)
                    ? List.of(ProductViewMapper.OCCASION, ProductViewMapper.REFURBISHED) : List.of(condition), null, null));
        }
        if (activeOffersOnly) {
            // front-api already lists products with an active offer only; the filter states it explicitly.
            filters.add(new Filter(OFFERS_COUNT_FIELD, "range", null, 1.0, null));
        }
        return filters;
    }

    static FilterRequest filterRequest(List<Filter> filters) {
        return filters.isEmpty() ? null : new FilterRequest(filters);
    }

    private int clampLimit(Integer limit) {
        return clampLimit(limit, properties);
    }

    /**
     * @param limit      number of products asked by the agent, possibly {@code null}
     * @param properties server settings ({@code mcp.default-results}, {@code mcp.max-results})
     * @return the number of products applied, within 1 and {@code mcp.max-results}
     */
    static int clampLimit(Integer limit, McpServerProperties properties) {
        if (limit == null) {
            return properties.getDefaultResults();
        }
        return Math.max(1, Math.min(limit, properties.getMaxResults()));
    }

    /**
     * Says the number of products applied when the agent asked for another.
     *
     * @param requested limit asked by the agent, possibly {@code null}
     * @param applied   limit applied
     * @return the sentence, {@code null} when the limit was applied as asked
     */
    static String limitNote(Integer requested, int applied) {
        if (requested == null || requested == applied) {
            return null;
        }
        return "limit ramené à " + applied + " produit(s) (" + (requested > applied ? "maximum" : "minimum") + ").";
    }

    private Product requireProduct(long gtin) {
        return requireProduct(frontApiClient, gtin);
    }

    /**
     * @param frontApiClient front-api client
     * @param gtin           product GTIN
     * @return the product
     * @throws NotFoundException when front-api does not know it
     */
    static Product requireProduct(FrontApiClient frontApiClient, long gtin) {
        return frontApiClient.product(gtin).orElseThrow(() -> new NotFoundException(
                "Produit introuvable chez Nudger pour le GTIN " + gtin + "."));
    }

    static String vertical(Product product) {
        return product.base() == null ? null : product.base().vertical();
    }

    static String normalizeCondition(String condition) {
        if (!StringUtils.hasText(condition)) {
            return null;
        }
        return switch (condition.trim().toLowerCase(Locale.ROOT)) {
            case "neuf", "new" -> ProductViewMapper.NEW;
            case "occasion", "reconditionné", "used", "refurbished" -> ProductViewMapper.OCCASION;
            default -> throw new InvalidInputException("condition doit valoir neuf ou occasion.");
        };
    }

    static String normalizeSort(String sortBy) {
        if (!StringUtils.hasText(sortBy)) {
            return SORT_IMPACT;
        }
        return switch (sortBy.trim().toLowerCase(Locale.ROOT)) {
            case "impact" -> SORT_IMPACT;
            case "prix", "price" -> SORT_PRICE;
            default -> throw new InvalidInputException("sortBy doit valoir impact ou prix.");
        };
    }

    static long parseGtin(String gtin) {
        String digits = gtin == null ? "" : gtin.trim();
        if (!digits.matches("\\d{8,14}")) {
            throw new InvalidInputException("GTIN invalide : 8 à 14 chiffres attendus.");
        }
        return Long.parseLong(digits);
    }

    private static <T> Stream<T> stream(List<T> list) {
        return list == null ? Stream.empty() : list.stream();
    }

    /**
     * @return the price of the offer shown, {@code null} without one
     */
    static Double shownPrice(ProductSummary summary) {
        return summary.bestOffer() == null ? null : summary.bestOffer().price();
    }

    /**
     * @return the price without a trailing {@code .0}
     */
    private static String priceNumber(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
    }

    private record CoveredProduct(Product product, boolean covered) {
    }

    /**
     * Products read from front-api for one category search.
     *
     * @param kept            products kept, in front-api's order, variants not grouped yet
     * @param read            products read, from the first of front-api's order
     * @param unrated         products left out of an ImpactScore ranking for want of a score
     * @param offerMismatches products left out because their shown offer misses the criteria
     * @param exhausted       whether a page came back short: every matching product was read
     */
    private record Window(List<Line> kept, int read, int unrated, int offerMismatches, boolean exhausted) {
    }

    /**
     * What the agent asked of the offer it sees. The offer shown ({@link ProductSummary#bestOffer()}) is the cheapest
     * offer of {@code condition}, of any condition without one, among the offers front-api shows (seen in the last two
     * days) that have a tracked link ({@link ProductViewMapper#OFFER_ORDER}).
     *
     * <p>front-api filters on the index first: the cheapest offer of any condition under {@code maxPrice}, an offer of
     * {@code condition}, an indexed offer, older than two days ones included. That cut never drops a product that
     * meets the criteria: the shown offer is one of the indexed offers, so its price is at least the indexed cheapest
     * price. The criteria are checked again on the shown offer, so that a product whose offer under {@code maxPrice}
     * is of another condition, or no longer shown, is left out.</p>
     *
     * @param maxPrice  highest price of the shown offer, {@code null} for none
     * @param condition {@link ProductViewMapper#NEW}, {@link ProductViewMapper#OCCASION} or {@code null}
     * @param priced    whether the shown offer must have a price (a price ranking)
     */
    record OfferCriteria(Double maxPrice, String condition, boolean priced) {

        /**
         * @param summary product line, its best offer of {@code condition}
         * @return whether the product shows an active offer that meets the criteria
         */
        boolean accepts(ProductSummary summary) {
            // Whatever activeOffersOnly: front-api lists products for sale only (tool description).
            if (summary.offersCount() == null || summary.offersCount() <= 0) {
                return false;
            }
            OfferView offer = summary.bestOffer();
            if (condition != null && offer == null) {
                return false;
            }
            Double price = offer == null ? null : offer.price();
            if ((priced || maxPrice != null) && price == null) {
                return false;
            }
            return maxPrice == null || price <= maxPrice;
        }

        /**
         * @return why a product is left out, in the agent's terms
         */
        String rejectionReason() {
            List<String> reasons = new ArrayList<>();
            reasons.add("plus d'offre active");
            if (condition != null) {
                reasons.add("pas d'offre " + (ProductViewMapper.OCCASION.equals(condition) ? "d'occasion" : "neuve")
                        + " affichée");
            }
            else if (priced) {
                reasons.add("pas d'offre affichée");
            }
            if (maxPrice != null) {
                reasons.add("offre affichée au-dessus de maxPrice");
            }
            return String.join(", ", reasons.subList(0, reasons.size() - 1))
                    + (reasons.size() > 1 ? " ou " : "") + reasons.getLast();
        }
    }
}
