package org.open4goods.mcpserver.tool;

import java.util.List;
import java.util.function.Function;

import org.open4goods.mcpserver.dto.ToolInputs.ProductFilter;
import org.open4goods.mcpserver.dto.ToolInputs.SearchQuery;
import org.open4goods.mcpserver.dto.ToolResults.BetterAlternativesResult;
import org.open4goods.mcpserver.dto.ToolResults.CategoriesResult;
import org.open4goods.mcpserver.dto.ToolResults.CategoryFiltersResult;
import org.open4goods.mcpserver.dto.ToolResults.CategoryStatsResult;
import org.open4goods.mcpserver.dto.ToolResults.ComparisonResult;
import org.open4goods.mcpserver.dto.ToolResults.MethodologyResult;
import org.open4goods.mcpserver.dto.ToolResults.PriceAdviceResult;
import org.open4goods.mcpserver.dto.ToolResults.ProductSheet;
import org.open4goods.mcpserver.dto.ToolResults.SearchResult;
import org.open4goods.mcpserver.dto.ToolResults.UsedAlternativesResult;
import org.open4goods.mcpserver.edition.Edition;
import org.open4goods.mcpserver.edition.Editions;
import org.open4goods.mcpserver.exception.AgentFacingException;
import org.open4goods.mcpserver.exception.UnavailableException;
import org.open4goods.mcpserver.service.BetterAlternativesService;
import org.open4goods.mcpserver.service.CategoryFilterService;
import org.open4goods.mcpserver.service.CategoryStatsService;
import org.open4goods.mcpserver.service.ClientChannelResolver;
import org.open4goods.mcpserver.service.EcoProductService;
import org.open4goods.mcpserver.service.ToolOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.spec.McpError;

/**
 * MCP tools of the Nudger server: the agent-facing equivalent of a controller.
 *
 * <p>Every tool is read-only and works on Nudger data only ({@code openWorldHint = false}). Tool
 * names are stable identifiers in English; titles are in French, the language of the content. The
 * descriptions of the tools and of their arguments are in French, then in English on a new line (ADR 0022, amendment
 * of 2026-12-29): facts only, and never "the best price" without "among tracked merchants".</p>
 *
 * <p>A tool fails with an {@link AgentFacingException}, whose French message says what to do next (fix the input,
 * use another identifier, retry later); any other failure becomes a generic internal error.</p>
 *
 * <p>Every tool takes the optional {@code edition}, read before anything else ({@link Editions}): it is a free string of
 * the schema, not an {@code enum}, so that opening an edition changes no tool (ADR 0022, amendment of 2026-12-30).</p>
 */
@Component
public class NudgerTools {

    private static final Logger LOGGER = LoggerFactory.getLogger(NudgerTools.class);

    /** Description of the {@code edition} argument, the same on every tool: it never lists the open editions. */
    static final String EDITION = "Pays dont tu veux les prix, les marchands et les liens, sous la forme langue-pays "
            + "(fr-BE pour la Belgique). Par défaut fr-FR : prix et marchands de France. list_categories donne les "
            + "éditions ouvertes (openEditions), une autre est refusée.\n"
            + "Country whose prices, merchants and links you want, as language-country (fr-BE for Belgium). Default "
            + "fr-FR: prices and merchants of France. list_categories gives the open editions (openEditions), any "
            + "other is refused.";

    private final EcoProductService service;
    private final CategoryStatsService statsService;
    private final CategoryFilterService filterService;
    private final BetterAlternativesService alternativesService;
    private final Editions editions;

    /**
     * @param service             tool logic
     * @param statsService        category figures (cached)
     * @param filterService       category filters (cached)
     * @param alternativesService better rated alternatives of a product
     * @param editions            open editions
     */
    public NudgerTools(EcoProductService service, CategoryStatsService statsService,
            CategoryFilterService filterService, BetterAlternativesService alternativesService,
            Editions editions) {
        this.service = service;
        this.statsService = statsService;
        this.filterService = filterService;
        this.alternativesService = alternativesService;
        this.editions = editions;
    }

    /**
     * @param edition edition tag, France by default
     * @return the covered categories
     */
    @McpTool(generateOutputSchema = true, name = "list_categories", title = "Catégories notées par Nudger",
            description = "Liste les catégories de produits que Nudger note avec l'ImpactScore (id, nom, page) "
                    + "et leurs sous-catégories (pages par usage ou format, id à passer en subcategoryId). "
                    + "Hors de ces catégories, les produits n'ont pas d'ImpactScore ; get_product donne "
                    + "leurs offres neuves, d'occasion et reconditionnées. openEditions : pays couverts, pour "
                    + "l'argument edition des outils.\n"
                    + "Lists the product categories Nudger rates with the ImpactScore (id, name, page) and "
                    + "their sub-categories (pages by use or format, id for subcategoryId). Outside these "
                    + "categories, products have no ImpactScore; get_product gives their new, used and "
                    + "refurbished offers. openEditions: countries covered, for the edition argument of the "
                    + "tools.",
            annotations = @McpTool.McpAnnotations(title = "Catégories notées par Nudger", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CategoriesResult listCategories(
            @McpToolParam(description = EDITION, required = false) String edition) {
        return guard("list_categories", edition, service::listCategories);
    }

    /**
     * @param context          transport context holding the client channel
     * @param query            free text
     * @param categoryId       category identifier
     * @param maxPrice         maximum price
     * @param condition        new or used
     * @param sortBy           impact or price
     * @param limit            number of products
     * @param subcategoryId    sub-category identifier
     * @param filters          technical filters
     * @param minImpactScore   minimum ImpactScore
     * @param activeOffersOnly only products with an active offer
     * @param includeLinks     whether offers carry their link
     * @param edition edition tag, France by default
     * @return the products
     */
    @McpTool(generateOutputSchema = true, name = "search_products", title = "Chercher des produits",
            description = "Cherche des produits neufs, d'occasion ou reconditionnés. La recherche attend des "
                    + "mots français. Avec categoryId : ses produits, par ImpactScore décroissant (notés "
                    + "seulement) ou par prix. Sans categoryId : tout le site, par pertinence ; produits "
                    + "sans catégorie dans notCovered (prix et marchand, ni ImpactScore ni lien). Donne "
                    + "ImpactScore sur 20, rang, capacité (couverts, kg, litres, pouces, Go) et meilleure "
                    + "offre (meilleur prix parmi les marchands suivis, lien affilié), une ligne par modèle "
                    + "(autres GTIN dans variantGtins).\n"
                    + "Searches new, used or refurbished products. The search expects French words. With "
                    + "categoryId: its products, by descending ImpactScore (rated only) or by price. "
                    + "Without it: whole site, by relevance; products without a category in notCovered "
                    + "(price and merchant, no ImpactScore nor link). Gives ImpactScore out of 20, rank, "
                    + "capacity (place settings, kg, litres, inches, GB) and best offer (best price among "
                    + "tracked merchants, affiliate link), one line per model (other GTINs in "
                    + "variantGtins).",
            annotations = @McpTool.McpAnnotations(title = "Chercher des produits", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public SearchResult searchProducts(McpTransportContext context,
            @McpToolParam(description = "Texte libre en français : marque, modèle, type de produit ou GTIN. "
                    + "Obligatoire sans categoryId. Les offres sont nommées surtout en français : "
                    + "« lave-linge silencieux 8 kg », pas « quiet washing machine 8 kg ».\n"
                    + "Free text in French: brand, model, product type or GTIN. Required without "
                    + "categoryId. Offers are mostly named in French: 'lave-linge silencieux 8 kg', not "
                    + "'quiet washing machine 8 kg'.",
                    required = false) String query,
            @McpToolParam(description = "Identifiant de catégorie renvoyé par list_categories, par exemple "
                    + "washing-machine.\n"
                    + "Category id from list_categories, for example washing-machine.",
                    required = false) String categoryId,
            @McpToolParam(description = "Prix maximum en euros.\n"
                    + "Maximum price in euros.", required = false) Double maxPrice,
            @McpToolParam(description = "État : neuf ou occasion (occasion inclut le reconditionné).\n"
                    + "State: new or used (used includes refurbished).",
                    required = false) String condition,
            @McpToolParam(description = "Tri dans une catégorie : impact (défaut) ou prix.\n"
                    + "Order inside a category: impact (default) or price.", required = false) String sortBy,
            @McpToolParam(description = "Nombre de produits, 5 par défaut, 20 au maximum.\n"
                    + "Number of products, 5 by default, 20 at most.", required = false) Integer limit,
            @McpToolParam(description = "Sous-catégorie de categoryId (voir list_categories) : applique les "
                    + "filtres de sa page, sans changer l'ordre.\n"
                    + "Sub-category of categoryId (see list_categories): applies the filters of its page, "
                    + "without changing the order.", required = false) String subcategoryId,
            @McpToolParam(description = "Filtres techniques de la catégorie, clés de "
                    + "list_category_filters : min et/ou max pour un filtre numeric, values pour un filtre "
                    + "keyword. Une autre clé est refusée. L'ordre ne change pas.\n"
                    + "Technical filters of the category, keys from list_category_filters: min and/or max "
                    + "for a numeric filter, values for a keyword filter. Any other key is refused. The "
                    + "order does not change.",
                    required = false) List<ProductFilter> filters,
            @McpToolParam(description = "ImpactScore minimum sur 20 (écarte les produits non notés).\n"
                    + "Minimum ImpactScore out of 20 (leaves out unrated products).",
                    required = false) Double minImpactScore,
            @McpToolParam(description = "true par défaut : seuls les produits ayant au moins une offre "
                    + "active. false n'ajoute pas de produits sans offre : Nudger ne liste que des produits "
                    + "en vente.\n"
                    + "true by default: only products with at least one active offer. false adds no product "
                    + "without offer: Nudger only lists products for sale.",
                    required = false) Boolean activeOffersOnly,
            @McpToolParam(description = "true par défaut. false : aucun lien marchand, les offres gardent "
                    + "marchand et prix ; gtin et productUrl identifient les produits.\n"
                    + "true by default. false: no merchant link, offers keep merchant and price; gtin and "
                    + "productUrl identify the products.", required = false) Boolean includeLinks,
            @McpToolParam(description = EDITION, required = false) String edition) {
        return guard("search_products", edition, open -> service.search(open, new SearchQuery(query, categoryId,
                subcategoryId, maxPrice, condition, sortBy, limit, minImpactScore, filters, activeOffersOnly, includeLinks),
                channel(context)));
    }

    /**
     * @param categoryId    category identifier
     * @param subcategoryId sub-category identifier
     * @param edition edition tag, France by default
     * @return the figures of the category
     */
    @McpTool(generateOutputSchema = true, name = "get_category_stats", title = "Chiffres d'une catégorie",
            description = "Chiffres d'une catégorie ou d'une sous-catégorie, à la date asOf : nombre de "
                    + "produits référencés (catégorie seulement), nombre de produits avec une offre active, "
                    + "nombre de produits notés ; prix neuf (min, p25, médiane, p75, max) ; répartition de "
                    + "l'ImpactScore (médiane, 10 tranches de 2 points sur 20). Prix neuf : meilleure offre "
                    + "neuve active, une valeur par produit dont l'offre la moins chère est neuve ; les "
                    + "offres d'occasion et reconditionnées n'y comptent pas. approximate=true : "
                    + "percentiles estimés.\n"
                    + "Figures of a category or sub-category, at the asOf date: number of products listed "
                    + "(category only), number of products with an active offer, number of rated products; "
                    + "new price (min, p25, median, p75, max); ImpactScore distribution (median, 10 bands "
                    + "of 2 points out of 20). New price: best active new offer, one value per product "
                    + "whose cheapest offer is new; used and refurbished offers do not count. "
                    + "approximate=true: estimated percentiles.",
            annotations = @McpTool.McpAnnotations(title = "Chiffres d'une catégorie", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CategoryStatsResult getCategoryStats(
            @McpToolParam(description = "Identifiant de catégorie renvoyé par list_categories, par exemple "
                    + "dishwasher.\n"
                    + "Category id from list_categories, for example dishwasher.")
            String categoryId,
            @McpToolParam(description = "Sous-catégorie de la catégorie (voir list_categories).\n"
                    + "Sub-category of the category (see list_categories).", required = false)
            String subcategoryId,
            @McpToolParam(description = EDITION, required = false) String edition) {
        return guard("get_category_stats", edition, open -> statsService.stats(open, categoryId, subcategoryId));
    }

    /**
     * @param categoryId category identifier
     * @param edition edition tag, France by default
     * @return the filters of the category
     */
    @McpTool(generateOutputSchema = true, name = "list_category_filters", title = "Filtres d'une catégorie",
            description = "Filtres techniques d'une catégorie utilisables dans search_products.filters "
                    + "(dimensions, capacité, classe énergie, marque...) : clé, nom, type (numeric avec min "
                    + "et max observés, keyword avec les valeurs les plus fréquentes) et unité. L'état "
                    + "(neuf, occasion, reconditionné) se filtre avec search_products.condition.\n"
                    + "Technical filters of a category for search_products.filters (dimensions, capacity, "
                    + "energy class, brand...): key, name, type (numeric with observed min and max, keyword "
                    + "with the most frequent values) and unit. The state (new, used, refurbished) is "
                    + "filtered with search_products.condition.",
            annotations = @McpTool.McpAnnotations(title = "Filtres d'une catégorie", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CategoryFiltersResult listCategoryFilters(
            @McpToolParam(description = "Identifiant de catégorie renvoyé par list_categories.\n"
                    + "Category id from list_categories.") String categoryId,
            @McpToolParam(description = EDITION, required = false) String edition) {
        return guard("list_category_filters", edition, open -> filterService.describe(open, categoryId));
    }

    /**
     * @param context transport context holding the client channel
     * @param gtin    product GTIN
     * @param edition edition tag, France by default
     * @return the product sheet
     */
    @McpTool(generateOutputSchema = true, name = "get_product", title = "Fiche produit",
            description = "Fiche d'un produit par GTIN, noté ou non : ImpactScore sur 20 et rang, critères avec "
                    + "leur note sur 20 et, en méthodologie 2 seulement, leur poids appliqué (l'ImpactScore "
                    + "est alors la somme des notes pondérées), classe énergie, caractéristiques "
                    + "techniques, meilleures offres neuves et d'occasion, reconditionné compris (meilleurs "
                    + "prix parmi les marchands suivis, liens affiliés), historique du prix neuf.\n"
                    + "Sheet of a product by GTIN, rated or not: ImpactScore out of 20 and rank, criteria "
                    + "with their score out of 20 and, in methodology 2 only, their applied weight (the "
                    + "ImpactScore is then the sum of the weighted scores), energy class, technical "
                    + "attributes, best new and used offers, refurbished included (best prices among "
                    + "tracked merchants, affiliate links), new price history.",
            annotations = @McpTool.McpAnnotations(title = "Fiche produit", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public ProductSheet getProduct(McpTransportContext context,
            @McpToolParam(description = "GTIN (code-barres EAN) du produit, 8 à 14 chiffres.\n"
                    + "GTIN (EAN barcode) of the product, 8 to 14 digits.") String gtin,
            @McpToolParam(description = EDITION, required = false) String edition) {
        return guard("get_product", edition, open -> service.productSheet(open, gtin, channel(context)));
    }

    /**
     * @param context transport context holding the client channel
     * @param gtins   GTINs to compare
     * @param edition edition tag, France by default
     * @return the comparison
     */
    @McpTool(generateOutputSchema = true, name = "compare_products", title = "Comparer des produits",
            description = "Compare 2 ou 3 produits côte à côte : ImpactScore, capacité, critères (avec leur "
                    + "poids en méthodologie 2 seulement), classe énergie, meilleure offre neuve, "
                    + "d'occasion ou reconditionnée (meilleur prix parmi les marchands suivis). Indique le "
                    + "mieux noté à l'ImpactScore quand ils sont de la même catégorie.\n"
                    + "Compares 2 or 3 products side by side: ImpactScore, capacity, criteria (with their "
                    + "weight in methodology 2 only), energy class, best new, used or refurbished offer "
                    + "(best price among tracked merchants). Gives the one with the highest ImpactScore "
                    + "when they are in the same category.",
            annotations = @McpTool.McpAnnotations(title = "Comparer des produits", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public ComparisonResult compareProducts(McpTransportContext context,
            @McpToolParam(description = "Liste de 2 ou 3 GTIN.\n"
                    + "List of 2 or 3 GTINs.") List<String> gtins,
            @McpToolParam(description = EDITION, required = false) String edition) {
        return guard("compare_products", edition, open -> service.compare(open, gtins, channel(context)));
    }

    /**
     * @param context transport context holding the client channel
     * @param gtin    product GTIN
     * @param edition edition tag, France by default
     * @return the used offers
     */
    @McpTool(generateOutputSchema = true, name = "find_used_alternatives", title = "Occasion et reconditionné",
            description = "Offres d'occasion et reconditionnées d'un produit chez les marchands suivis, "
                    + "économie par rapport au neuf et tendance du prix d'occasion.\n"
                    + "Used and refurbished offers of a product at the tracked merchants, saving against "
                    + "new and trend of the used price.",
            annotations = @McpTool.McpAnnotations(title = "Occasion et reconditionné", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public UsedAlternativesResult findUsedAlternatives(McpTransportContext context,
            @McpToolParam(description = "GTIN (code-barres EAN) du produit, 8 à 14 chiffres.\n"
                    + "GTIN (EAN barcode) of the product, 8 to 14 digits.") String gtin,
            @McpToolParam(description = EDITION, required = false) String edition) {
        return guard("find_used_alternatives", edition, open -> service.usedAlternatives(open, gtin, channel(context)));
    }

    /**
     * @param context      transport context holding the client channel
     * @param gtin         reference product GTIN
     * @param maxPrice     price ceiling of the best new offer
     * @param limit        number of alternatives
     * @param includeLinks whether offers carry their link
     * @param edition edition tag, France by default
     * @return the better rated alternatives
     */
    @McpTool(generateOutputSchema = true, name = "find_better_alternatives", title = "Alternatives mieux notées",
            description = "Pour un produit (GTIN) noté, liste les produits de sa catégorie dont l'ImpactScore "
                    + "est strictement plus élevé, de capacité voisine (couverts, kg, litres, pouces) ou de "
                    + "même stockage pour un smartphone (Go) quand elle est connue, avec une offre neuve à "
                    + "120 % au plus de celle du produit quand il en a une, ou à maxPrice au plus. "
                    + "ImpactScore décroissant, une ligne par modèle (autres GTIN dans variantGtins), avec "
                    + "gain en points, capacité et meilleure offre neuve. find_used_alternatives donne "
                    + "l'occasion et le reconditionné.\n"
                    + "For a rated product (GTIN), lists the products of its category with a strictly "
                    + "higher ImpactScore, of similar capacity (place settings, kg, litres, inches) or same "
                    + "smartphone storage (GB) when known, with a new offer at most 120 % of the product's "
                    + "when it has one, or at most maxPrice. Highest ImpactScore first, one line per model "
                    + "(other GTINs in variantGtins), with gain in points, capacity and best new offer. "
                    + "find_used_alternatives gives used and refurbished.",
            annotations = @McpTool.McpAnnotations(title = "Alternatives mieux notées", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public BetterAlternativesResult findBetterAlternatives(McpTransportContext context,
            @McpToolParam(description = "GTIN (code-barres EAN) du produit de référence, 8 à 14 chiffres.\n"
                    + "GTIN (EAN barcode) of the reference product, 8 to 14 digits.") String gtin,
            @McpToolParam(description = "Prix maximum en euros de la meilleure offre neuve, à la place du "
                    + "plafond par défaut (120 % de celle du produit).\n"
                    + "Maximum price in euros of the best new offer, instead of the default ceiling (120 % "
                    + "of the product's).", required = false) Double maxPrice,
            @McpToolParam(description = "Nombre d'alternatives, 5 par défaut, 20 au maximum.\n"
                    + "Number of alternatives, 5 by default, 20 at most.", required = false)
            Integer limit,
            @McpToolParam(description = "true par défaut. false : aucun lien marchand, les offres gardent "
                    + "marchand et prix.\n"
                    + "true by default. false: no merchant link, offers keep merchant and price.",
                    required = false) Boolean includeLinks,
            @McpToolParam(description = EDITION, required = false) String edition) {
        return guard("find_better_alternatives", edition, open -> alternativesService.find(open, gtin, maxPrice,
                limit, includeLinks, channel(context)));
    }

    /**
     * @param context transport context holding the client channel
     * @param gtin    product GTIN
     * @param edition edition tag, France by default
     * @return the price advice
     */
    @McpTool(generateOutputSchema = true, name = "price_advice", title = "Bon moment pour acheter ?",
            description = "Situe le prix actuel d'un produit, neuf et occasion (reconditionné compris), par "
                    + "rapport à son historique chez les marchands suivis : plus bas, médiane, tendance, "
                    + "date du premier relevé.\n"
                    + "Places the current price of a product, new and used (refurbished included), against "
                    + "its history at the tracked merchants: lowest, median, trend, date of the first "
                    + "record.",
            annotations = @McpTool.McpAnnotations(title = "Bon moment pour acheter ?", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public PriceAdviceResult priceAdvice(McpTransportContext context,
            @McpToolParam(description = "GTIN (code-barres EAN) du produit, 8 à 14 chiffres.\n"
                    + "GTIN (EAN barcode) of the product, 8 to 14 digits.") String gtin,
            @McpToolParam(description = EDITION, required = false) String edition) {
        return guard("price_advice", edition, open -> service.priceAdvice(open, gtin, channel(context)));
    }

    /**
     * @param categoryId category identifier
     * @param edition edition tag, France by default
     * @return the methodology
     */
    @McpTool(generateOutputSchema = true, name = "explain_impact_score", title = "Méthode de l'ImpactScore",
            description = "Explique l'ImpactScore : principes et, pour une catégorie, critères (mêmes id que "
                    + "dans get_product) avec leur poids en méthodologie 2 seulement, et niveaux de "
                    + "position. L'ImpactScore note le produit, pas l'offre : il est le même en neuf, en "
                    + "occasion et en reconditionné.\n"
                    + "Explains the ImpactScore: principles and, for a category, criteria (same ids as in "
                    + "get_product) with their weight in methodology 2 only, and position levels. The "
                    + "ImpactScore rates the product, not the offer: it is the same new, used or "
                    + "refurbished.",
            annotations = @McpTool.McpAnnotations(title = "Méthode de l'ImpactScore", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public MethodologyResult explainImpactScore(
            @McpToolParam(description = "Identifiant de catégorie (voir list_categories). Sans catégorie : "
                    + "principes généraux.\n"
                    + "Category id (see list_categories). Without category: general principles.",
                    required = false) String categoryId,
            @McpToolParam(description = EDITION, required = false) String edition) {
        return guard("explain_impact_score", edition, open -> service.methodology(open, categoryId));
    }

    /**
     * Runs a tool for an open edition, any other being refused first, and keeps its failures agent-facing: an
     * {@link AgentFacingException} (French, said once) and an MCP protocol error pass as they are; any other failure is
     * logged at ERROR, by class and stack only, and reaches the agent as a generic internal error, so no Java message or
     * class name leaks to it. The failure class, or the return of the tool, is recorded for the usage metrics
     * ({@link ToolOutcome}).
     */
    private <T> T guard(String tool, String edition, Function<Edition, T> call) {
        try {
            T result = call.apply(editions.require(edition));
            // A failed call after this point is the SDK rejecting the result against the outputSchema.
            ToolOutcome.recordReturn();
            return result;
        }
        catch (AgentFacingException | McpError exception) {
            ToolOutcome.recordFailure(exception);
            throw exception;
        }
        catch (RuntimeException exception) {
            LOGGER.error("MCP tool {} failed", tool, redacted(exception));
            ToolOutcome.recordFailure(exception);
            throw new UnavailableException(UnavailableException.INTERNAL);
        }
    }

    /**
     * @param exception unexpected failure
     * @return a copy with the class name and stack trace of the failure but none of its messages, which may hold the
     *         agent's text
     */
    static RuntimeException redacted(Throwable exception) {
        RuntimeException copy = new RuntimeException(exception.getClass().getName());
        copy.setStackTrace(exception.getStackTrace());
        return copy;
    }

    private static String channel(McpTransportContext context) {
        Object channel = context == null ? null : context.get(ClientChannelResolver.CONTEXT_KEY);
        return channel instanceof String value ? value : ClientChannelResolver.UNKNOWN_CLIENT;
    }
}
