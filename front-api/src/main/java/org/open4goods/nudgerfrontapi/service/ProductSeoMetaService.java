package org.open4goods.nudgerfrontapi.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.open4goods.model.Localisable;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductIndexability;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.PrefixedAttrText;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Builds the SEO title and meta description of product pages.
 * <p>
 * front-api is the single source of truth for these two strings: the Nuxt
 * product page renders {@code names.metaTitle} and {@code names.metaDescription}
 * as-is and only falls back to its own i18n templates when the API returns
 * {@code null} (no usable product name). See
 * {@code frontend/docs/seo-metadata.md}.
 * </p>
 * <ul>
 * <li>Title (at most {@value #MAX_TITLE_LENGTH} characters, never cut by an
 * ellipsis): {@code <Brand> <Model> : <type> <key features> – avis, prix et impact}.
 * The manufacturer reference number that some sources append to the model
 * (e.g. {@code E62LB200S 911572124}) is removed, and a feature the label already
 * shows ({@code 128 Go}) is not repeated. When the title is too long, it drops in
 * this order: the colour of the label, the features from the last, the long suffix
 * for the short one ({@code – prix et impact}), the suffix (GOU-4775). Without
 * suffix, the colour comes back when it fits.</li>
 * <li>Description (at most {@value #MAX_DESCRIPTION_LENGTH} characters): impact
 * score out of 20 ({@code 13,8/20} in French), key features and the price range of
 * the offers of the JSON-LD {@code AggregateOffer}
 * ({@link OfferFreshnessService#priceRangeOffers}, GOU-4775).
 * Missing data is omitted, never invented. It closes on "compare offers" only
 * when the product has a fresh offer, otherwise on its price history and
 * ImpactScore.</li>
 * </ul>
 * <p>
 * The product type is the first alternative of the vertical URL prefix
 * ({@code "|| lave-vaisselle | lave-vaisselles ||"} gives {@code lave-vaisselle}),
 * key features come from the vertical {@code popularAttributes}, formatted with
 * the attribute unit/suffix.
 * </p>
 */
@Service
public class ProductSeoMetaService {

    /** Maximum SERP-safe title length. */
    public static final int MAX_TITLE_LENGTH = 60;

    /** Maximum SERP-safe meta description length. */
    public static final int MAX_DESCRIPTION_LENGTH = 160;

    /** Regulatory model numbers such as Apple {@code A3090}: not a commercial name. */
    private static final Pattern REGULATORY_MODEL = Pattern.compile("^A\\d{4}[A-Z]?$");
    private static final Pattern IPHONE_NAME = Pattern.compile(
            "\\biphone\\s+(SE|XS|XR|X|\\d{1,2}e?)(\\s+(?:Pro\\s+Max|Pro|Plus|Max|Mini))?(?![\\p{L}\\d])",
            Pattern.CASE_INSENSITIVE);
    /**
     * A trailing all-digit token of 6+ digits, separated by spaces or underscores: model (group 1), separator
     * (group 2), reference (group 3). See {@link #cleanModel} for the short codes it never cuts.
     */
    private static final Pattern TRAILING_REFERENCE = Pattern.compile("^(.*?[^\\s_])([\\s_]+)(\\d{6,})$");
    /**
     * Longest model left by an underscore cut that is a code shared by a whole range ({@code EU01} of Cecotec
     * {@code EU01_109604}), not a model: the number is then kept (GOU-4753).
     */
    private static final int MAX_SHORT_CODE_LENGTH = 4;

    /** A word written in capitals that is long enough to be prose rather than an acronym. */
    private static final Pattern SHOUTED_WORD = Pattern.compile("\\p{Lu}{5,}");

    /**
     * A whole word of capitals, hyphens allowed ({@code SMART}, {@code LAVE-VAISSELLE}), never part of a model code
     * ({@code QE55Q60D}). Emphasis from five letters on: shorter ones are acronyms ({@code OLED}).
     */
    private static final Pattern CAPITALS_WORD = Pattern.compile("(?<![\\p{L}\\d])\\p{Lu}[\\p{Lu}-]*\\p{Lu}(?![\\p{L}\\d])");
    private static final int MIN_EMPHASIS_LETTERS = 5;

    /** Short words kept lower case when a brand is title-cased (De Dietrich). */
    private static final Set<String> BRAND_PARTICLES = Set.of("DE", "DA", "DI", "DU", "LA", "LE", "VAN", "VON");

    /** Smallest storage capacity, in gigabytes, shown in a commercial label. */
    private static final int MIN_LABEL_STORAGE_GB = 16;

    /** A space between a number and its unit, non-breaking ones included (U+00A0, U+202F). */
    private static final String SPACES = "[\\s\\u00A0\\u202F]";

    /** A single colour value ({@code NOIR}, {@code BLEU NUIT}), not a list ({@code NOIR/BLANC}). */
    private static final Pattern SINGLE_COLOUR = Pattern.compile("\\p{L}+(?:[ -]\\p{L}+)*");

    private static final int MAX_TITLE_FEATURES = 2;
    /** Wide bound: the {@value #MAX_DESCRIPTION_LENGTH} characters drop the last features first (GOU-4672). */
    private static final int MAX_DESCRIPTION_FEATURES = 6;
    /** A bare value up to this length is a code ({@code G}, {@code E}) that needs its attribute name (GOU-4754). */
    private static final int MAX_BARE_CODE_LENGTH = 3;

    /** Raw values of a yes/no attribute, whatever the case (GOU-4672). */
    private static final Set<String> TRUE_VALUES = Set.of("yes", "oui", "true", "y", "1");
    private static final Set<String> FALSE_VALUES = Set.of("no", "non", "false", "n", "0");

    private final OfferFreshnessService offerFreshnessService;
    private final ProductCommercialNameService productCommercialNameService;
    private final ProductTitleCollisionService productTitleCollisionService;

    /**
     * Service without colour suffix on the page title and meta title.
     *
     * @param offerFreshnessService        filter keeping only the offers that can be served
     * @param productCommercialNameService commercial name deduced from the offers when the model is a reference
     */
    public ProductSeoMetaService(OfferFreshnessService offerFreshnessService,
            ProductCommercialNameService productCommercialNameService) {
        this(offerFreshnessService, productCommercialNameService, null);
    }

    /**
     * @param offerFreshnessService        filter keeping only the offers that can be served
     * @param productCommercialNameService commercial name deduced from the offers when the model is a reference
     * @param productTitleCollisionService products whose page title is shared by a colour variant (GOU-4033), may be
     *                                     {@code null} for no colour suffix
     */
    @Autowired
    public ProductSeoMetaService(OfferFreshnessService offerFreshnessService,
            ProductCommercialNameService productCommercialNameService,
            ProductTitleCollisionService productTitleCollisionService) {
        this.offerFreshnessService = offerFreshnessService;
        this.productCommercialNameService = productCommercialNameService;
        this.productTitleCollisionService = productTitleCollisionService;
    }

    /**
     * Build the SEO title of a product page.
     *
     * @param product        product being mapped
     * @param fallbackName   localised product name used when brand or model is missing
     * @param vConfig        vertical configuration, may be {@code null}
     * @param domainLanguage requested domain language
     * @return a title of at most {@value #MAX_TITLE_LENGTH} characters, or {@code null}
     *         when no product name is available
     */
    public String buildMetaTitle(Product product, String fallbackName, VerticalConfig vConfig,
            DomainLanguage domainLanguage) {
        String label = resolveProductLabel(product, fallbackName, vConfig, domainLanguage, true);
        if (!StringUtils.hasText(label)) {
            return null;
        }
        String coloured = withColorSuffix(product, vConfig, domainLanguage, label);
        boolean fr = isFrench(domainLanguage);
        String separator = fr ? " : " : ": ";
        String longSuffix = fr ? " – avis, prix et impact" : " – reviews, prices and impact";
        String shortSuffix = fr ? " – prix et impact" : " – prices and impact";

        String type = resolveProductType(vConfig, domainLanguage);
        // "Samsung Galaxy A57 128 Go : smartphone", never "… smartphone 128 Go" (GOU-4775)
        List<String> features = resolveFeatures(product, vConfig, domainLanguage, true, Integer.MAX_VALUE).stream()
                .filter(feature -> !containsTerm(coloured, feature))
                .limit(MAX_TITLE_FEATURES)
                .toList();

        // Whole title first, then dropped in this order: colour, features from the last, long suffix for the short
        // one, suffix (GOU-4775). Without suffix the colour comes back when it fits: dropping it gains nothing then,
        // and it tells apart the colour variants. The type is only left out when even "<label> : <type>" is too long.
        List<String> candidates = new ArrayList<>();
        if (StringUtils.hasText(type)) {
            addCandidate(candidates, withFeatures(coloured + separator + type, features), longSuffix);
            String typed = label + separator + type;
            for (int count = features.size(); count >= 0; count--) {
                addCandidate(candidates, withFeatures(typed, features.subList(0, count)), longSuffix);
            }
            addCandidate(candidates, typed, shortSuffix);
            addCandidate(candidates, coloured + separator + type, "");
            addCandidate(candidates, typed, "");
        } else {
            addCandidate(candidates, coloured, longSuffix);
        }
        addCandidate(candidates, label, longSuffix);
        addCandidate(candidates, label, shortSuffix);
        addCandidate(candidates, coloured, "");
        addCandidate(candidates, label, "");

        return candidates.stream()
                .filter(candidate -> candidate.length() <= MAX_TITLE_LENGTH)
                .findFirst()
                .orElseGet(() -> cutAtWordBoundary(label, MAX_TITLE_LENGTH));
    }

    /**
     * Build the meta description of a product page.
     *
     * @param product        product being mapped
     * @param fallbackName   localised product name used when brand or model is missing
     * @param vConfig        vertical configuration, may be {@code null}
     * @param domainLanguage requested domain language
     * @return a description of at most {@value #MAX_DESCRIPTION_LENGTH} characters, or
     *         {@code null} when no product name is available
     */
    public String buildMetaDescription(Product product, String fallbackName, VerticalConfig vConfig,
            DomainLanguage domainLanguage) {
        String label = resolveProductLabel(product, fallbackName, vConfig, domainLanguage);
        if (!StringUtils.hasText(label)) {
            return null;
        }
        boolean fr = isFrench(domainLanguage);
        String type = resolveProductType(vConfig, domainLanguage);
        String head = StringUtils.hasText(type) ? label + ", " + type : label;
        String separator = fr ? " : " : ": ";

        // Only an ImpactScore of the vertical's current methodology is shown (v2-design.md, 4.2)
        Score shownScore = ProductIndexability.shownImpactScore(product,
                ProductMappingService.methodologyVertical(product, vConfig));
        String score = Optional.ofNullable(shownScore)
                .map(Score::getValue)
                .map(value -> (fr ? "score impact " : "impact score ") + formatScore(value, fr) + "/20")
                .orElse(null);
        String closing = closing(offerFreshnessService.offersCount(product) > 0, score != null, fr);
        List<String> features = resolveFeatures(product, vConfig, domainLanguage, false, MAX_DESCRIPTION_FEATURES);
        String prices = formatPriceRange(product, fr);

        // Facts in priority order; the last ones are dropped first when too long.
        List<String> facts = new ArrayList<>();
        if (score != null) {
            facts.add(score);
        }
        if (prices != null) {
            facts.add(prices);
        }
        facts.addAll(features);

        for (int count = facts.size(); count >= 0; count--) {
            List<String> kept = orderFacts(facts.subList(0, count), score, prices);
            String body = kept.isEmpty()
                    ? head + separator + (fr ? "avis, prix et caractéristiques." : "reviews, prices and specifications.")
                    : head + separator + String.join(", ", kept) + ".";
            if ((body + closing).length() <= MAX_DESCRIPTION_LENGTH) {
                return body + closing;
            }
            if (body.length() <= MAX_DESCRIPTION_LENGTH) {
                return body;
            }
        }
        return cutAtWordBoundary(head, MAX_DESCRIPTION_LENGTH);
    }

    /**
     * Build a purely factual description, for the channels that refuse any commercial text (Google CSS, GOU-4536): the
     * product type and name, then the governed attributes of the vertical ({@code popularAttributes}, then
     * {@code technicalFilters} and {@code ecoFilters}) as {@code name : value}. No price, no ImpactScore, no call to
     * compare offers, never the name of the site.
     * <p>
     * Only measured values and values holding a label in the attribute catalogue are kept: a raw text comes from a
     * merchant or a data provider. The warranty is left out, it is a commitment of the seller.
     * </p>
     *
     * @param product        product to describe
     * @param name           product name, already shown to the reader
     * @param vConfig        vertical configuration, may be {@code null}
     * @param domainLanguage requested language
     * @return the description, or {@code null} without a name
     */
    public static String buildFactualDescription(Product product, String name, VerticalConfig vConfig,
            DomainLanguage domainLanguage) {
        if (product == null || !StringUtils.hasText(name)) {
            return null;
        }
        String type = resolveProductType(vConfig, domainLanguage);
        List<String> sentences = new ArrayList<>();
        sentences.add(type == null || containsWord(name, type) ? name : StringUtils.capitalize(type) + " " + name);
        String separator = isFrench(domainLanguage) ? " : " : ": ";
        governedAttributeFacts(product, vConfig, domainLanguage)
                .forEach(fact -> sentences.add(fact.name() + separator + fact.value()));
        return normalizeSpaces(String.join(". ", sentences) + ".");
    }

    /**
     * Governed attribute of a product, under its label: the facts of {@link #buildFactualDescription}, also sent as
     * the product details of Google CSS (GOU-4566).
     *
     * @param name  label of the attribute in the requested language, without the unit in brackets
     * @param value measured value with its unit, or label of the value in the attribute catalogue
     */
    public record AttributeFact(String name, String value) {
    }

    /**
     * Governed attributes of a product: the keys of the vertical ({@code popularAttributes}, then
     * {@code technicalFilters} and {@code ecoFilters}), each once, with a measured value or a value holding a label in
     * the attribute catalogue. Never the warranty, never a raw text from a merchant: no price, no promotion, no stock,
     * no URL.
     *
     * @param product        product to read
     * @param vConfig        vertical configuration, may be {@code null}
     * @param domainLanguage requested language
     * @return the facts in the order of the vertical, empty without vertical or attributes
     */
    public static List<AttributeFact> governedAttributeFacts(Product product, VerticalConfig vConfig,
            DomainLanguage domainLanguage) {
        if (product == null || vConfig == null || vConfig.getAttributesConfig() == null
                || product.getAttributes() == null || product.getAttributes().getIndexed() == null) {
            return List.of();
        }
        String type = resolveProductType(vConfig, domainLanguage);
        Set<String> keys = new LinkedHashSet<>();
        for (List<String> list : Arrays.asList(vConfig.getPopularAttributes(), vConfig.getTechnicalFilters(),
                vConfig.getEcoFilters())) {
            if (list != null) {
                keys.addAll(list);
            }
        }
        keys.removeIf(key -> key == null || ProductFactualSummaryService.WARRANTY_ATTRIBUTE.equals(key));
        List<AttributeFact> facts = new ArrayList<>();
        for (String key : keys) {
            AttributeFact fact = attributeFact(product.getAttributes().getIndexed().get(key),
                    vConfig.getAttributesConfig().getAttributeConfigByKey(key), type, domainLanguage);
            if (fact != null) {
                facts.add(fact);
            }
        }
        return facts;
    }

    /**
     * Title of a product for the channels that refuse capitals of emphasis (Google CSS, GOU-4566): the product type,
     * then the label of the page title ({@link #titleLabel}, display brand and model, colour when it tells apart two
     * pages), or the fallback name without its reference. A word of five letters or more written in capitals
     * ({@code SMART}, {@code LAVE-VAISSELLE}) loses its capitals but the first; acronyms and model codes keep their
     * case ({@code OLED}, {@code QE55Q60D}).
     *
     * @param product        product to name
     * @param fallbackName   name used when the product has no brand or model
     * @param vConfig        vertical configuration, may be {@code null}
     * @param domainLanguage requested language
     * @return the title, or {@code null} without brand, model or fallback name
     */
    public String channelTitle(Product product, String fallbackName, VerticalConfig vConfig,
            DomainLanguage domainLanguage) {
        String label = withColorSuffix(product, vConfig, domainLanguage,
                resolveProductLabel(product, fallbackName, vConfig, domainLanguage, true));
        if (!StringUtils.hasText(label)) {
            return null;
        }
        label = CAPITALS_WORD.matcher(label).replaceAll(m -> Matcher.quoteReplacement(
                m.group().replace("-", "").length() < MIN_EMPHASIS_LETTERS ? m.group()
                        : m.group().charAt(0) + m.group().substring(1).toLowerCase(Locale.ROOT)));
        String type = resolveProductType(vConfig, domainLanguage);
        return type == null || containsWord(label, type) ? label : StringUtils.capitalize(type) + " " + label;
    }

    /** Whether a name already holds the product type ("Thomson Smart TV 32HG2S15W"), whatever the case. */
    private static boolean containsWord(String name, String word) {
        return Pattern.compile("\\b" + Pattern.quote(word) + "\\b",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS).matcher(name).find();
    }

    /**
     * Name and value of a governed attribute, or {@code null} when its value is missing or not governed, or when
     * it only repeats the product type (a wine cooler has {@code Cave à vin : Oui}).
     */
    private static AttributeFact attributeFact(IndexedAttribute attribute, AttributeConfig config, String type,
            DomainLanguage domainLanguage) {
        if (attribute == null || config == null) {
            return null;
        }
        String lang = languageTag(domainLanguage);
        String name = attributeName(config, type, lang);
        if (name == null) {
            return null;
        }
        String value = config.valueLabel(attribute.getValue(), lang);
        Double numeric = attribute.getNumericValue();
        if (value == null && config.getFilteringType() == AttributeType.NUMERIC && numeric != null
                && Double.isFinite(numeric)) {
            String suffix = localised(config.getSuffix(), lang);
            // "Nombre de couverts : 14", not "14 couverts"
            boolean repeated = suffix != null && suffix.length() > 3
                    && name.toLowerCase(Locale.ROOT).contains(suffix.toLowerCase(Locale.ROOT));
            value = withUnits(formatNumber(numeric, isFrench(domainLanguage) ? Locale.FRANCE : Locale.UK),
                    localised(config.getUnit(), lang), repeated ? null : suffix);
        }
        return StringUtils.hasText(value) ? new AttributeFact(name, value.trim()) : null;
    }

    /**
     * Label of an attribute in the requested language, without the unit in brackets, or {@code null} when it is
     * missing or only repeats the product type.
     */
    private static String attributeName(AttributeConfig config, String type, String lang) {
        String name = config == null ? null : localised(config.getName(), lang);
        if (name == null || name.equalsIgnoreCase(type)) {
            return null;
        }
        // "Diagonale (en pouces)": the unit follows the value
        name = name.replaceAll("\\s*\\([^)]*\\)", "").trim();
        return name.isEmpty() ? null : name;
    }

    /**
     * Closing sentence of the meta description. Only a product with a fresh offer invites to compare offers; a
     * product without offer promises its price history and ImpactScore when it has one (GOU-2705), and nothing
     * otherwise, since such a page is {@code noindex}.
     *
     * @param hasOffer whether the product has a fresh offer
     * @param hasScore whether the product has a shown ImpactScore
     * @param fr       whether the description is in French
     * @return the closing sentence with its leading space, or an empty string
     */
    static String closing(boolean hasOffer, boolean hasScore, boolean fr) {
        if (hasOffer) {
            return fr ? " Comparez les offres sur Nudger." : " Compare offers on Nudger.";
        }
        if (hasScore) {
            return fr ? " Historique de prix et Impact Score sur Nudger." : " Price history and Impact Score on Nudger.";
        }
        return "";
    }

    /**
     * Remove the manufacturer reference number carried by the product model from a
     * product name (used for the page H1).
     *
     * @param name    product name, may be {@code null}
     * @param product product owning the name
     * @return the name without the reference, or the name unchanged when the model has
     *         no reference or the name does not contain it
     */
    public String stripManufacturerReference(String name, Product product) {
        if (!StringUtils.hasText(name) || product == null) {
            return name;
        }
        String reference = manufacturerReference(product.model());
        if (reference == null) {
            return name;
        }
        String stripped = name.replaceAll("[\\s_]+" + Pattern.quote(reference) + "(?=\\s|$)", "")
                .trim()
                .replaceAll("\\s+", " ");
        return StringUtils.hasText(stripped) ? stripped : name;
    }

    /**
     * Resolve the "Brand Model" label of the product, without manufacturer reference.
     *
     * @param product      product being mapped
     * @param fallbackName name used when brand or model is missing
     * @return product label or {@code null}
     */
    String resolveProductLabel(Product product, String fallbackName) {
        return resolveProductLabel(product, fallbackName, DomainLanguage.fr);
    }

    /**
     * Resolve the product label without vertical: the commercial name deduced from the offers is not used.
     *
     * @param product        product being mapped
     * @param fallbackName   name used when brand or model is missing
     * @param domainLanguage requested domain language, drives the capacity unit
     * @return product label or {@code null}
     */
    String resolveProductLabel(Product product, String fallbackName, DomainLanguage domainLanguage) {
        return resolveProductLabel(product, fallbackName, null, domainLanguage);
    }

    /**
     * Resolve the product label. For a model that is only a regulatory number
     * (Apple {@code A3090}), or a technical reference in a vertical where the commercial name is deduced from the
     * offers ({@code SAMSUNG SM-A175F/DSB}), the commercial name and the storage capacity are
     * used instead ({@code Apple iPhone 15 128 Go}), which also tells apart the
     * pages of a same model. See {@link #commercialLabel}.
     *
     * @param product        product being mapped
     * @param fallbackName   name used when brand or model is missing
     * @param vConfig        vertical configuration, may be {@code null}
     * @param domainLanguage requested domain language, drives the capacity unit
     * @return product label or {@code null}
     */
    String resolveProductLabel(Product product, String fallbackName, VerticalConfig vConfig,
            DomainLanguage domainLanguage) {
        return resolveProductLabel(product, fallbackName, vConfig, domainLanguage, false);
    }

    /**
     * Resolve the product label, with the reference kept after the commercial name when {@code withReference} is set
     * (page title and meta title, GOU-3792). See {@link #pageTitleLabel}.
     */
    private String resolveProductLabel(Product product, String fallbackName, VerticalConfig vConfig,
            DomainLanguage domainLanguage, boolean withReference) {
        if (product == null) {
            return null;
        }
        String commercialLabel = commercialLabel(product, fallbackName, vConfig, domainLanguage, withReference);
        if (commercialLabel != null) {
            return commercialLabel;
        }
        String brand = trimToNull(product.brand());
        String model = trimToNull(cleanModel(product.model()));
        if (brand != null && model != null) {
            String displayBrand = displayBrand(brand);
            if (model.toLowerCase(Locale.ROOT).startsWith(brand.toLowerCase(Locale.ROOT) + " ")) {
                model = model.substring(brand.length()).trim();
            }
            return normalizeSpaces(displayBrand + " " + model);
        }
        String fallback = trimToNull(stripManufacturerReference(fallbackName, product));
        if (fallback == null) {
            return null;
        }
        return brand == null ? normalizeSpaces(fallback) : normalizeSpaces(replaceBrand(fallback, brand));
    }

    /**
     * Commercial label replacing a model that does not name the product, used by the display name, card name, page
     * title (H1) and meta title.
     * <ol>
     * <li>A regulatory number (Apple {@code A3094}), in every vertical: {@link #regulatoryCommercialLabel}
     * (GOU-3003).</li>
     * <li>A technical reference ({@code SAMSUNG SM-A175F/DSB}), only in the verticals listed in
     * {@code front.commercial-name.enabled-verticals}: the name deduced by {@link ProductCommercialNameService},
     * with the display brand and the storage capacity ({@code Samsung Galaxy A17 128 Go}, GOU-3016).</li>
     * </ol>
     * This short form is the one of the display name and card name; the page title and meta title use
     * {@link #pageTitleLabel}.
     *
     * @param product        product being mapped
     * @param fallbackName   name searched first for an Apple commercial name
     * @param vConfig        vertical configuration, may be {@code null}
     * @param domainLanguage requested domain language, drives the capacity unit
     * @return the commercial label, or {@code null} to keep the current name
     */
    public String commercialLabel(Product product, String fallbackName, VerticalConfig vConfig,
            DomainLanguage domainLanguage) {
        return commercialLabel(product, fallbackName, vConfig, domainLanguage, false);
    }

    /**
     * Commercial label of the page title (H1) and meta title: the {@link #commercialLabel}, followed by the reference
     * when the name comes from the offer consensus and the brand is listed in
     * {@code front.commercial-name.reference-suffix-brands} ({@code Samsung Galaxy A57 128 Go SM-A576B/DS},
     * GOU-3792). Users search these products by reference. No reference is added to an alias table name, to an Apple
     * regulatory number label, when the model is empty or when the label already holds it. A colour variant sharing
     * its label ends with its colour ({@link #withColorSuffix}, GOU-4033).
     *
     * @param product        product being mapped
     * @param fallbackName   name searched first for an Apple commercial name
     * @param vConfig        vertical configuration, may be {@code null}
     * @param domainLanguage requested domain language, drives the capacity unit
     * @return the commercial label of the page title, or {@code null} to keep the current name
     */
    public String pageTitleLabel(Product product, String fallbackName, VerticalConfig vConfig,
            DomainLanguage domainLanguage) {
        return withColorSuffix(product, vConfig, domainLanguage,
                commercialLabel(product, fallbackName, vConfig, domainLanguage, true));
    }

    /**
     * Label of the meta title before its colour suffix: the {@link #pageTitleLabel}, or brand and model when there is
     * none. {@link ProductTitleCollisionService} compares it between the products of a vertical.
     *
     * @param product product read with the fields of {@link ProductTitleCollisionService}
     * @param vConfig its vertical configuration
     * @return the label, or {@code null} when the product has no brand or model
     */
    public String titleLabel(Product product, VerticalConfig vConfig) {
        return resolveProductLabel(product, null, vConfig, DomainLanguage.fr, true);
    }

    /**
     * Add the colour at the end of a page title label shared by another product of the vertical
     * ({@code Xiaomi Redmi Note 17 5G 128 Go} gives {@code Xiaomi Redmi Note 17 5G 128 Go Noir}, GOU-4033). The label
     * is unchanged when the product is not reported by {@link ProductTitleCollisionService#isSharedTitle}, when its
     * {@code COLOR} attribute is missing or holds several colours, or when the label already names the colour. The
     * colour is the label of its code in the requested language when the catalogue has one (ADR 0025, section 10),
     * else the indexed value.
     *
     * @param product        product being mapped
     * @param vConfig        its vertical configuration, may be {@code null}
     * @param domainLanguage requested language
     * @param label          page title label, may be {@code null}
     * @return the label, followed by the colour when it tells apart colour variants
     */
    public String withColorSuffix(Product product, VerticalConfig vConfig, DomainLanguage domainLanguage,
            String label) {
        if (!StringUtils.hasText(label) || productTitleCollisionService == null
                || !productTitleCollisionService.isSharedTitle(product, vConfig)) {
            return label;
        }
        String colour = colourLabel(product, vConfig, domainLanguage);
        if (colour == null || Pattern.compile("(?<![\\p{L}\\d])" + Pattern.quote(colour) + "(?![\\p{L}\\d])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(label).find()) {
            return label;
        }
        return label + " " + colour;
    }

    /**
     * Readable single colour of the {@code COLOR} attribute: the label of its code ({@code BLACK} gives
     * {@code Noir}), else the value ({@code NOIR} gives {@code Noir}), or {@code null}.
     */
    private static String colourLabel(Product product, VerticalConfig vConfig, DomainLanguage domainLanguage) {
        if (product.getAttributes() == null || product.getAttributes().getIndexed() == null) {
            return null;
        }
        IndexedAttribute attribute = product.getAttributes().getIndexed().get("COLOR");
        String value = attribute == null ? null : normalizeSpaces(trimToNull(attribute.getValue()));
        if (value == null) {
            return null;
        }
        AttributeConfig config = vConfig == null || vConfig.getAttributesConfig() == null ? null
                : vConfig.getAttributesConfig().getAttributeConfigByKey("COLOR");
        String valueLabel = config == null ? null
                : normalizeSpaces(config.valueLabel(value, languageTag(domainLanguage)));
        if (valueLabel != null) {
            return SINGLE_COLOUR.matcher(valueLabel).matches() ? valueLabel : null;
        }
        if (!SINGLE_COLOUR.matcher(value).matches()) {
            return null;
        }
        String lower = value.toLowerCase(Locale.FRENCH);
        return lower.substring(0, 1).toUpperCase(Locale.FRENCH) + lower.substring(1);
    }

    private String commercialLabel(Product product, String fallbackName, VerticalConfig vConfig,
            DomainLanguage domainLanguage, boolean withReference) {
        if (product == null) {
            return null;
        }
        String regulatoryLabel = regulatoryCommercialLabel(product, fallbackName, domainLanguage);
        if (regulatoryLabel != null) {
            return regulatoryLabel;
        }
        ProductCommercialNameService.CommercialName name = productCommercialNameService.resolve(product, vConfig);
        if (name == null) {
            return null;
        }
        String capacity = storageLabel(product, domainLanguage);
        String label = normalizeSpaces(displayBrand(product.brand()) + " " + name.name()
                + (capacity == null ? "" : " " + capacity));
        if (!withReference || !name.fromOffers() || !productCommercialNameService.keepsReference(product.brand())) {
            return label;
        }
        String reference = reference(product);
        if (reference == null || label.toLowerCase(Locale.ROOT).contains(reference.toLowerCase(Locale.ROOT))) {
            return label;
        }
        return label + " " + reference;
    }

    /**
     * Reference shown after the commercial name: the cleaned model without the leading brand
     * ({@code SAMSUNG SM-A576B/DS} gives {@code SM-A576B/DS}).
     */
    private static String reference(Product product) {
        String model = trimToNull(cleanModel(product.model()));
        String brand = trimToNull(product.brand());
        if (model == null || brand == null) {
            return model == null ? null : normalizeSpaces(model);
        }
        if (model.toLowerCase(Locale.ROOT).startsWith(brand.toLowerCase(Locale.ROOT) + " ")) {
            model = trimToNull(model.substring(brand.length()));
        }
        return model == null ? null : normalizeSpaces(model);
    }

    /**
     * Commercial label of a product whose model is only a regulatory number (Apple {@code A3094}): brand,
     * commercial name found in the fallback name or the offer names, and storage capacity
     * ({@code Apple iPhone 15 Plus 128 Go}). The page H1, the card name and the display name use it instead of
     * {@code APPLE A3094} (GOU-3003).
     *
     * @param product        product being mapped
     * @param fallbackName   name searched first for the commercial name
     * @param domainLanguage requested domain language, drives the capacity unit
     * @return the commercial label, or {@code null} when the product has no brand, its model is not a
     *         regulatory number or no commercial name is found
     */
    public String regulatoryCommercialLabel(Product product, String fallbackName, DomainLanguage domainLanguage) {
        if (product == null) {
            return null;
        }
        String brand = trimToNull(product.brand());
        String model = trimToNull(cleanModel(product.model()));
        if (brand == null || model == null || !REGULATORY_MODEL.matcher(model).matches()) {
            return null;
        }
        String commercial = commercialName(product, fallbackName);
        if (commercial == null) {
            return null;
        }
        String capacity = storageLabel(product, domainLanguage);
        return normalizeSpaces(displayBrand(brand) + " " + commercial + (capacity == null ? "" : " " + capacity));
    }

    /**
     * Find the commercial name ({@code iPhone 15 Pro}) in the fallback name or the offer names.
     */
    private static String commercialName(Product product, String fallbackName) {
        List<String> sources = new ArrayList<>();
        sources.add(fallbackName);
        if (product.getOfferNames() != null) {
            sources.addAll(product.getOfferNames().stream().sorted().toList());
        }
        for (String source : sources) {
            if (source == null) {
                continue;
            }
            Matcher matcher = IPHONE_NAME.matcher(source);
            if (matcher.find()) {
                String name = "iPhone " + matcher.group(1).toUpperCase(Locale.ROOT).replace("E", "e").replace("SE", "SE");
                String variant = matcher.group(2);
                if (variant != null) {
                    name += " " + Arrays.stream(variant.trim().split("\\s+"))
                            .map(word -> word.substring(0, 1).toUpperCase(Locale.ROOT)
                                    + word.substring(1).toLowerCase(Locale.ROOT))
                            .collect(Collectors.joining(" "));
                }
                return name;
            }
        }
        return null;
    }

    /**
     * Storage capacity label ({@code 128 Go}, {@code 1 To}) from the indexed attribute. A capacity under
     * {@value #MIN_LABEL_STORAGE_GB} Go is not shown: on phones it is a memory read in megabytes (Nokia 2660 Flip,
     * {@code 128 Mo} stored as 12).
     */
    private String storageLabel(Product product, DomainLanguage domainLanguage) {
        if (product.getAttributes() == null || product.getAttributes().getIndexed() == null) {
            return null;
        }
        IndexedAttribute attribute = product.getAttributes().getIndexed().get("STORAGE_CAPACITY");
        Double gigabytes = attribute == null ? null : attribute.getNumericValue();
        if (gigabytes == null || !Double.isFinite(gigabytes) || gigabytes < MIN_LABEL_STORAGE_GB) {
            return null;
        }
        boolean fr = isFrench(domainLanguage);
        if (gigabytes >= 1024 && gigabytes % 1024 == 0) {
            return (long) (gigabytes / 1024) + (fr ? " To" : " TB");
        }
        return Math.round(gigabytes) + (fr ? " Go" : " GB");
    }

    /**
     * Remove a trailing manufacturer reference from a model: a number of 6 digits or more after a space or an
     * underscore ({@code E62LB200S 911572124} gives {@code E62LB200S}, {@code EFMH65N1_8011281} gives
     * {@code EFMH65N1}).
     * <p>
     * The number is kept when only underscores separate it from a model of at most
     * {@value #MAX_SHORT_CODE_LENGTH} characters: that model is a code shared by a whole range, and the number names
     * the product (Cecotec {@code EU01_109604} stays {@code EU01_109604}, never {@code EU01}, GOU-4753). A space
     * separator is always cut, and so is an underscore after a longer model ({@code RBSFD 5221_994984251} gives
     * {@code RBSFD 5221}).
     * </p>
     *
     * @param model raw model, may be {@code null}
     * @return model without reference
     */
    public static String cleanModel(String model) {
        if (!StringUtils.hasText(model)) {
            return model;
        }
        Matcher matcher = trailingReference(model);
        return matcher != null ? matcher.group(1).trim() : model.trim();
    }

    /**
     * Extract the trailing manufacturer reference of a model, if any, with the rule of {@link #cleanModel}.
     *
     * @param model raw model
     * @return reference digits or {@code null}
     */
    private static String manufacturerReference(String model) {
        if (!StringUtils.hasText(model)) {
            return null;
        }
        Matcher matcher = trailingReference(model);
        return matcher != null ? matcher.group(3) : null;
    }

    /**
     * Match the trailing manufacturer reference of a model, or {@code null} when it has none or when the reference
     * names the product after a short range code ({@link #cleanModel}).
     */
    private static Matcher trailingReference(String model) {
        Matcher matcher = TRAILING_REFERENCE.matcher(model.trim());
        if (!matcher.matches()) {
            return null;
        }
        boolean underscoresOnly = matcher.group(2).chars().allMatch(c -> c == '_');
        return underscoresOnly && matcher.group(1).trim().length() <= MAX_SHORT_CODE_LENGTH ? null : matcher;
    }

    /**
     * Title-case a brand written in capitals ({@code ELECTROLUX} gives
     * {@code Electrolux}); short acronyms ({@code LG}, {@code AEG}) and mixed-case
     * brands are kept unchanged.
     *
     * @param brand raw brand
     * @return display brand
     */
    static String displayBrand(String brand) {
        String trimmed = brand.trim();
        if (!trimmed.equals(trimmed.toUpperCase(Locale.ROOT)) || trimmed.replaceAll("[^\\p{L}]", "").length() < 4) {
            return trimmed;
        }
        return Arrays.stream(trimmed.split(" "))
                .map(word -> Arrays.stream(word.split("-", -1))
                        .map(ProductSeoMetaService::titleCaseWord)
                        .collect(Collectors.joining("-")))
                .collect(Collectors.joining(" "));
    }

    private static String titleCaseWord(String word) {
        if (word.length() >= 4 || BRAND_PARTICLES.contains(word)) {
            return word.substring(0, 1) + word.substring(1).toLowerCase(Locale.ROOT);
        }
        return word;
    }

    private static String replaceBrand(String name, String brand) {
        return name.replaceAll("(?i)" + Pattern.quote(brand), Matcher.quoteReplacement(displayBrand(brand)));
    }

    /**
     * Resolve the singular product type from the vertical URL prefix.
     *
     * @param vConfig        vertical configuration
     * @param domainLanguage requested language
     * @return product type or {@code null}
     */
    static String resolveProductType(VerticalConfig vConfig, DomainLanguage domainLanguage) {
        if (vConfig == null) {
            return null;
        }
        ProductI18nElements i18n = vConfig.i18n(languageTag(domainLanguage));
        PrefixedAttrText url = i18n == null ? null : i18n.getUrl();
        if (url == null || !StringUtils.hasText(url.getPrefix())) {
            return null;
        }
        return Arrays.stream(url.getPrefix().split("\\|"))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .findFirst()
                .map(type -> type.length() <= 2 ? type.toUpperCase(Locale.ROOT) : type)
                .orElse(null);
    }

    /**
     * Format the key features of the product from the vertical popular attributes.
     *
     * @param product        product being mapped
     * @param vConfig        vertical configuration
     * @param domainLanguage requested language
     * @param measuredOnly   keep only numeric values carrying a unit or suffix
     *                       (self-explanatory in a title)
     * @param limit          maximum number of features
     * @return formatted features, measured ones first. A yes/no attribute is never a bare value: true, it is written
     *         {@code name : value} as in {@link #attributeFact} (left out when it repeats the product type); false,
     *         or without attribute configuration, it is left out (GOU-4672). A value of at most
     *         {@value #MAX_BARE_CODE_LENGTH} characters without unit nor suffix (an energy class {@code G}) is written
     *         {@code name : value} too, and left out without attribute name (GOU-4754)
     */
    List<String> resolveFeatures(Product product, VerticalConfig vConfig, DomainLanguage domainLanguage,
            boolean measuredOnly, int limit) {
        if (product == null || vConfig == null || vConfig.getPopularAttributes() == null
                || product.getAttributes() == null || product.getAttributes().getIndexed() == null) {
            return List.of();
        }
        String lang = languageTag(domainLanguage);
        Locale locale = isFrench(domainLanguage) ? Locale.FRANCE : Locale.UK;
        Map<String, IndexedAttribute> indexed = product.getAttributes().getIndexed();
        String type = resolveProductType(vConfig, domainLanguage);
        String separator = isFrench(domainLanguage) ? " : " : ": ";
        List<String> measured = new ArrayList<>();
        List<String> textual = new ArrayList<>();
        for (String key : new LinkedHashSet<>(vConfig.getPopularAttributes())) {
            IndexedAttribute attribute = key == null ? null : indexed.get(key);
            if (attribute == null) {
                continue;
            }
            AttributeConfig config = vConfig.getAttributesConfig() == null ? null
                    : vConfig.getAttributesConfig().getAttributeConfigByKey(key);
            if (config != null && config.getFilteringType() == AttributeType.BOOLEAN) {
                // "465 L, Oui" says nothing: "Éclairage LED : Oui", and nothing for "Non"
                // The label is read on the mapped code: an unmapped "TRUE" reads "Oui" as "YES" does
                AttributeFact fact = isTrue(attribute, config) ? attributeFact(
                        new IndexedAttribute(key, mappedValue(attribute.getValue(), config)), config, type,
                        domainLanguage) : null;
                if (fact != null && !measuredOnly) {
                    textual.add(fact.name() + separator + fact.value());
                }
                continue;
            }
            if (config == null && booleanValue(attribute.getValue()) != null) {
                continue;
            }
            String unit = config == null ? null : localised(config.getUnit(), lang);
            String suffix = config == null ? null : localised(config.getSuffix(), lang);
            Double numeric = attribute.getNumericValue();
            if (numeric != null && Double.isFinite(numeric) && (unit != null || suffix != null)) {
                measured.add(withUnits(formatNumber(numeric, locale), unit, suffix));
            } else if (!measuredOnly) {
                String text;
                if (numeric != null && Double.isFinite(numeric)) {
                    text = formatNumber(numeric, locale);
                } else {
                    // The label of a code is written as shown (ADR 0025, section 10); an indexed value may be shouted
                    String valueLabel = config == null ? null : config.valueLabel(attribute.getValue(), lang);
                    String value = trimToNull(mappedValue(attribute.getValue(), config));
                    text = valueLabel != null ? valueLabel.trim() : value == null ? null : quietCase(value);
                }
                if (StringUtils.hasText(text) && unit == null && suffix == null
                        && text.length() <= MAX_BARE_CODE_LENGTH) {
                    // "200 L, G" says nothing: "Classe énergétique : G", and nothing without a name (GOU-4754)
                    String name = attributeName(config, type, lang);
                    if (name != null) {
                        textual.add(name + separator + text);
                    }
                } else if (StringUtils.hasText(text)) {
                    textual.add(withUnits(text, unit, suffix));
                }
            }
        }
        List<String> features = new ArrayList<>(measured);
        features.addAll(textual);
        return features.stream().distinct().limit(limit).toList();
    }

    /**
     * Format the price range of the offers summarised by the {@code AggregateOffer} of the page JSON-LD
     * ({@link OfferFreshnessService#priceRangeOffers}): the fresh offers of the headline offer's condition bucket, so
     * the meta description and {@code lowPrice}/{@code highPrice} give the same range (GOU-4775).
     *
     * @param product product being mapped
     * @param fr      French copy when {@code true}
     * @return price fact, or {@code null} when the range holds no positive price
     */
    String formatPriceRange(Product product, boolean fr) {
        List<AggregatedPrice> offers = OfferFreshnessService
                .priceRangeOffers(offerFreshnessService.freshPrices(product)).stream()
                .filter(offer -> offer.getPrice() > 0 && Double.isFinite(offer.getPrice()))
                .toList();
        if (offers.isEmpty()) {
            return null;
        }
        Currency currency = offers.get(0).getCurrency();
        List<BigDecimal> amounts = offers.stream()
                .filter(offer -> Objects.equals(offer.getCurrency(), currency))
                .map(offer -> BigDecimal.valueOf(offer.getPrice()).setScale(2, RoundingMode.HALF_UP))
                .sorted()
                .toList();
        BigDecimal min = amounts.get(0);
        BigDecimal max = amounts.get(amounts.size() - 1);
        if (min.compareTo(max) == 0) {
            return (fr ? "prix : " : "price: ") + formatMoney(min, currency, fr);
        }
        return fr ? "prix de " + formatAmount(min, true) + " à " + formatMoney(max, currency, true)
                : "prices from " + formatMoney(min, currency, false) + " to " + formatMoney(max, currency, false);
    }

    /** Whether a yes/no attribute holds its true value, read on the raw value and on its mapped code. */
    private static boolean isTrue(IndexedAttribute attribute, AttributeConfig config) {
        Boolean value = booleanValue(mappedValue(attribute.getValue(), config));
        if (value == null) {
            value = booleanValue(attribute.getValue());
        }
        return Boolean.TRUE.equals(value);
    }

    /** {@code true} or {@code false} for a raw yes/no value ({@code OUI}, {@code false}), otherwise {@code null}. */
    private static Boolean booleanValue(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return TRUE_VALUES.contains(normalized) ? Boolean.TRUE
                : FALSE_VALUES.contains(normalized) ? Boolean.FALSE : null;
    }

    private static List<String> orderFacts(List<String> kept, String score, String prices) {
        // Keep the reading order "score, features, prices" whatever the drop order.
        List<String> ordered = new ArrayList<>();
        if (score != null && kept.contains(score)) {
            ordered.add(score);
        }
        kept.stream().filter(fact -> !fact.equals(score) && !fact.equals(prices)).forEach(ordered::add);
        if (prices != null && kept.contains(prices)) {
            ordered.add(prices);
        }
        return ordered;
    }

    private static String withFeatures(String base, List<String> features) {
        return features.isEmpty() ? base : base + " " + String.join(", ", features);
    }

    /**
     * Whether a label already shows a feature, whatever the case and the space between number and unit, non-breaking
     * ones included (U+00A0, U+202F): {@code 128 Go} is in {@code Samsung Galaxy A57 128 Go}, {@code 28 Go} is not,
     * nor {@code 5 kg} in {@code 7,5 kg} or {@code 8 Go} in {@code 0.8 Go}.
     */
    private static boolean containsTerm(String label, String feature) {
        String pattern = Arrays.stream(feature.trim().split(SPACES + "+"))
                .filter(StringUtils::hasText)
                .map(Pattern::quote)
                .collect(Collectors.joining(SPACES + "*"));
        return Pattern.compile("(?<![\\p{L}\\d])(?<!\\d[.,])" + pattern + "(?![\\p{L}\\d])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(label).find();
    }

    private static void addCandidate(List<String> candidates, String base, String suffix) {
        if (base != null) {
            candidates.add(normalizeSpaces(base + suffix));
        }
    }

    private static String withUnits(String value, String unit, String suffix) {
        StringBuilder sb = new StringBuilder(value);
        for (String part : new String[] { unit, suffix }) {
            if (part == null) {
                continue;
            }
            // Symbols such as the inch mark stick to the number: 55"
            sb.append(Character.isLetterOrDigit(part.codePointAt(0)) ? " " : "").append(part);
        }
        return sb.toString();
    }

    private static String mappedValue(String value, AttributeConfig config) {
        if (!StringUtils.hasText(value) || config == null || config.getMappings() == null) {
            return value;
        }
        String normalized = value.trim();
        return config.getMappings().entrySet().stream()
                .filter(entry -> entry.getKey() != null && entry.getKey().trim().equalsIgnoreCase(normalized))
                .map(Map.Entry::getValue)
                .filter(StringUtils::hasText)
                .findFirst()
                .orElse(value);
    }

    /**
     * Lower-case values written in capitals ({@code POSE LIBRE}) while keeping
     * acronyms ({@code OLED}, {@code A+++}).
     */
    private static String quietCase(String value) {
        return SHOUTED_WORD.matcher(value).find() ? value.toLowerCase(Locale.ROOT) : value;
    }

    private static String formatNumber(double value, Locale locale) {
        DecimalFormat format = new DecimalFormat("0.#", DecimalFormatSymbols.getInstance(locale));
        format.setGroupingUsed(false);
        format.setRoundingMode(RoundingMode.HALF_UP);
        return format.format(BigDecimal.valueOf(value));
    }

    /** "13,8" in French, "13.8" in English (GOU-4775). */
    private static String formatScore(double score, boolean fr) {
        return formatNumber(score, fr ? Locale.FRANCE : Locale.UK);
    }

    private static String formatMoney(BigDecimal amount, Currency currency, boolean fr) {
        String symbol = currencySymbol(currency);
        return fr ? formatAmount(amount, true) + " " + symbol : symbol + formatAmount(amount, false);
    }

    private static String formatAmount(BigDecimal amount, boolean fr) {
        BigDecimal value = amount.stripTrailingZeros().scale() <= 0 ? amount.setScale(0, RoundingMode.UNNECESSARY)
                : amount.setScale(2, RoundingMode.HALF_UP);
        String plain = value.toPlainString();
        return fr ? plain.replace('.', ',') : plain;
    }

    private static String currencySymbol(Currency currency) {
        if (currency == null) {
            return "€";
        }
        return switch (currency) {
            case EUR -> "€";
            case USD -> "$";
            default -> currency.name();
        };
    }

    private static String localised(Localisable<String, String> value, String lang) {
        if (value == null) {
            return null;
        }
        return trimToNull(value.i18n(lang));
    }

    private static boolean isFrench(DomainLanguage domainLanguage) {
        return domainLanguage == null || domainLanguage == DomainLanguage.fr;
    }

    private static String languageTag(DomainLanguage domainLanguage) {
        return domainLanguage == null ? DomainLanguage.fr.languageTag() : domainLanguage.languageTag();
    }

    private static String cutAtWordBoundary(String value, int maxLength) {
        String normalized = normalizeSpaces(value);
        if (normalized.length() <= maxLength) {
            return normalized;
        }
        String cut = normalized.substring(0, maxLength);
        int lastSpace = cut.lastIndexOf(' ');
        return (lastSpace > maxLength / 2 ? cut.substring(0, lastSpace) : cut).stripTrailing();
    }

    private static String normalizeSpaces(String value) {
        return value == null ? null : value.trim().replaceAll("\\s+", " ");
    }

    private static String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}
