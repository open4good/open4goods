package org.open4goods.mcpserver.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import org.open4goods.mcpserver.client.FrontApiClient;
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
            + "de 5 % du plus bas historique. PRIX_ELEVE : au moins 10 % au-dessus du prix médian de l'historique "
            + "(medianPrice, chaque changement de prix compte une fois, au moins 3 relevés). PRIX_HABITUEL : entre les "
            + "deux. DONNEES_INSUFFISANTES : pas assez d'historique.";
    /** Not rated: the product's score comes from another methodology version and was not computed again yet. */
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
    /** Index path of the cheapest offer of any condition, the only price front-api filters on. */
    static final String PRICE_FIELD = "price.minPrice.price";
    private static final String CONDITION_FIELD = "price.conditions";
    private static final String OFFERS_COUNT_FIELD = "offersCount";
    private static final int SHEET_OFFERS = 3;
    private static final int USED_OFFERS = 5;
    private static final String PRINCIPLES = "L'ImpactScore note sur 20 l'impact environnemental d'un produit par "
            + "rapport aux autres produits de sa catégorie. Il combine plusieurs critères pondérés (consommation "
            + "d'énergie, réparabilité, durabilité, etc., selon la catégorie), à partir de données ouvertes (EPREL, "
            + "fabricants, indices officiels). La méthodologie est publique et ne dépend d'aucun partenariat "
            + "commercial. Un produit sans assez de données réelles n'est pas noté. En méthodologie 2, l'ImpactScore "
            + "est la moyenne des notes sur 20 des critères que le produit renseigne, pondérée par leurs poids : le "
            + "poids d'un critère absent est réparti sur les autres (voir criteria de get_product). Les consommations "
            + "sont comptées par cycle ou par an, sans rapport à la capacité : compare des produits de taille voisine "
            + "(capacity).";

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
     * the list; they never change its order. front-api only lists products with an active offer: the
     * {@code activeOffersOnly} filter states it, and turning it off cannot list products without offer.</p>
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
            return withLimitNote(searchInCategory(search, filters, normalizedCondition, normalizedSort, size,
                    includeLinks, activeOffersOnly, channel), search.limit(), size);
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
        return withLimitNote(globalSearch(query.trim(), filterRequest(filters), normalizedCondition, size, includeLinks,
                activeOffersOnly, channel), search.limit(), size);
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
                offers == null ? null : mapper.prices(offers.newTrend(), offers.newHistory()),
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
            case OUTDATED_METHOD -> "La note de ce produit date d'une autre version de la méthode et n'a pas encore "
                    + "été recalculée : pas d'ImpactScore à jour, ne le présente pas comme un choix écologique.";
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
        return new UsedAlternativesResult(summary, bestNew, used, saving, offers == null ? null : mapper.prices(offers.occasionTrend(), offers.occasionHistory()),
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
        PriceTrendView newPrices = offers == null ? null : mapper.prices(offers.newTrend(), offers.newHistory());
        PriceTrendView usedPrices = offers == null ? null : mapper.prices(offers.occasionTrend(), offers.occasionHistory());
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
            return new MethodologyResult(null, null, null, null, null, null, PRINCIPLES, null, linkService.methodologyUrl());
        }
        Category category = catalog.requireCovered(categoryId);
        LOGGER.info("MCP tool explain_impact_score category {}", category.id());
        Optional<CategoryDetails> details = frontApiClient.category(category.id());
        ImpactScoreConfig config = details.map(CategoryDetails::impactScoreConfig).orElse(null);
        List<CriterionWeightView> criteria = mapper.criteriaWeights(details);
        return new MethodologyResult(category.id(), category.verticalHomeTitle(),
                config == null ? null : config.methodologyVersion(),
                config == null ? null : config.methodologyRevision(),
                criteria.isEmpty() ? null : criteria,
                config == null || config.positionLabels() == null ? null : config.positionLabels().stream()
                        .filter(Objects::nonNull)
                        .map(label -> new PositionLevelView(label.level(),
                                label.minBetterThan() == null ? null : ProductViewMapper.round(label.minBetterThan() * 100)))
                        .toList(),
                PRINCIPLES,
                linkService.categoryUrl(category.verticalHomeUrl()),
                linkService.methodologyUrl());
    }

    private SearchResult searchInCategory(SearchQuery search, List<Filter> baseFilters, String condition, String sort,
            int size, boolean includeLinks, boolean activeOffersOnly, String channel) {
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
        filters.addAll(filterService.toFilters(categoryId, search.filters()));
        if (search.minImpactScore() != null) {
            filters.add(new Filter(IMPACT_SORT_FIELD, "range", null, search.minImpactScore(), null));
        }
        LOGGER.info("MCP tool search_products in category {} subcategory {}", categoryId,
                subcategory == null ? "-" : subcategory.id());
        SortOption sortOption = SORT_PRICE.equals(sort) ? new SortOption(PRICE_FIELD, "asc")
                : new SortOption(IMPACT_SORT_FIELD, "desc");
        // Twice the page when ranking by impact: unrated products are removed afterwards.
        int pageSize = SORT_IMPACT.equals(sort) ? Math.min(size * 2, properties.getMaxResults() * 2) : size;
        List<Product> products = frontApiClient.searchInCategory(categoryId, search.query(),
                new ProductSearchRequest(new SortRequest(List.of(sortOption)), filterRequest(filters)), pageSize);
        List<ProductSummary> summaries = products.stream()
                .map(product -> mapper.summary(product, true, condition, channel, includeLinks))
                .toList();
        String note = null;
        if (SORT_IMPACT.equals(sort)) {
            List<ProductSummary> rated = summaries.stream().filter(summary -> summary.impactScore().rated()).toList();
            if (rated.size() < summaries.size()) {
                note = (summaries.size() - rated.size()) + " produit(s) sans ImpactScore écarté(s) du classement.";
            }
            summaries = rated;
        }
        if (summaries.isEmpty()) {
            note = "Aucun produit ne correspond à ces critères dans cette catégorie.";
            if (StringUtils.hasText(search.query())) {
                note += " query cherche dans les noms des offres, en français : essaie sans query, ou avec la marque "
                        + "ou le modèle seulement, et restreins plutôt avec filters (voir list_category_filters).";
            }
        }
        return new SearchResult(categoryId, subcategory == null ? null : subcategory.id(),
                SORT_PRICE.equals(sort) ? "prix croissant" : "ImpactScore décroissant (" + linkService.methodologyUrl() + ")",
                summaries.stream().limit(size).toList(), null, withOffersNote(note, activeOffersOnly),
                summaries.isEmpty() || !includeLinks ? null : DISCLOSURE);
    }

    private SearchResult globalSearch(String query, FilterRequest filters, String condition, int size,
            boolean includeLinks, boolean activeOffersOnly, String channel) {
        GlobalSearchResponse response = frontApiClient.globalSearch(new GlobalSearchRequest(query, filters, null, 0, size));
        List<ProductSummary> products = response == null || response.verticalGroups() == null ? List.of()
                : response.verticalGroups().stream()
                        .filter(Objects::nonNull)
                        .filter(group -> group.results() != null)
                        .flatMap(group -> group.results().stream().map(result -> covered(group, result)))
                        .filter(Objects::nonNull)
                        .map(entry -> mapper.summary(entry.product(), entry.covered(), condition, channel, includeLinks))
                        .limit(size)
                        .toList();
        List<NotCoveredProduct> notCovered = response == null ? List.of()
                : Stream.concat(stream(response.missingVerticalResults()), stream(response.accessoryResults()))
                        .map(GlobalSearchResult::product)
                        .filter(Objects::nonNull)
                        .map(product -> new NotCoveredProduct(ProductViewMapper.gtin(product.gtin()), mapper.name(product)))
                        .limit(size)
                        .toList();
        String note;
        if (products.isEmpty() && notCovered.isEmpty()) {
            note = NO_RESULT_NOTE;
        }
        else {
            note = "Résultats par pertinence. Pour classer par ImpactScore, relance avec categoryId (voir list_categories).";
        }
        if (!notCovered.isEmpty()) {
            // front-api sets apart the hits without category (not classified yet, or accessories): their category may
            // well be rated.
            note += " Les produits de notCovered ne sont classés dans aucune catégorie notée (pas encore classés, ou "
                    + "accessoires) : pas d'ImpactScore, ne les présente pas comme des choix écologiques.";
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
     * Price signal of {@link #SIGNAL_RULE}. The high mark is the median of the history, not front-api's average: that
     * average is the plain mean of the price changes, which a short-lived expensive offer pulls far above the usual
     * price (760 EUR for a 340 EUR product).
     */
    static String signal(Double current, PriceTrendView prices) {
        if (current == null || prices == null || (prices.lowestPrice() == null && prices.medianPrice() == null)) {
            return "DONNEES_INSUFFISANTES";
        }
        if (prices.lowestPrice() != null && current <= prices.lowestPrice() * 1.05) {
            return "PRIX_BAS";
        }
        if (prices.medianPrice() != null && current >= prices.medianPrice() * 1.10) {
            return "PRIX_ELEVE";
        }
        return "PRIX_HABITUEL";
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
            filters.add(new Filter(CONDITION_FIELD, "term", List.of(condition), null, null));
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

    private record CoveredProduct(Product product, boolean covered) {
    }
}
