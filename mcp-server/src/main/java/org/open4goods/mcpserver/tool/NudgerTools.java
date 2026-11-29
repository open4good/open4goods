package org.open4goods.mcpserver.tool;

import java.util.List;
import java.util.function.Supplier;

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
import org.open4goods.mcpserver.service.BetterAlternativesService;
import org.open4goods.mcpserver.service.CategoryFilterService;
import org.open4goods.mcpserver.service.CategoryStatsService;
import org.open4goods.mcpserver.service.ClientChannelResolver;
import org.open4goods.mcpserver.exception.AgentFacingException;
import org.open4goods.mcpserver.exception.UnavailableException;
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
 * names are stable identifiers in English; titles and descriptions are in French, the language of
 * the content.</p>
 *
 * <p>A tool fails with an {@link AgentFacingException}, whose French message says what to do next (fix the input,
 * use another identifier, retry later); any other failure becomes a generic internal error.</p>
 */
@Component
public class NudgerTools {

    private static final Logger LOGGER = LoggerFactory.getLogger(NudgerTools.class);

    private final EcoProductService service;
    private final CategoryStatsService statsService;
    private final CategoryFilterService filterService;
    private final BetterAlternativesService alternativesService;

    /**
     * @param service             tool logic
     * @param statsService        category figures (cached)
     * @param filterService       category filters (cached)
     * @param alternativesService better rated alternatives of a product
     */
    public NudgerTools(EcoProductService service, CategoryStatsService statsService,
            CategoryFilterService filterService, BetterAlternativesService alternativesService) {
        this.service = service;
        this.statsService = statsService;
        this.filterService = filterService;
        this.alternativesService = alternativesService;
    }

    /**
     * @return the covered categories
     */
    @McpTool(generateOutputSchema = true, name = "list_categories", title = "Catégories notées par Nudger",
            description = "Liste les catégories de produits que Nudger note avec l'ImpactScore (id, nom, page) et "
                    + "leurs sous-catégories (pages par usage ou format : id à passer en subcategoryId, nom, page). "
                    + "Hors de ces catégories, les produits n'ont pas d'ImpactScore.",
            annotations = @McpTool.McpAnnotations(title = "Catégories notées par Nudger", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CategoriesResult listCategories() {
        return guard("list_categories", service::listCategories);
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
     * @return the products
     */
    @McpTool(generateOutputSchema = true, name = "search_products", title = "Chercher des produits",
            description = "Cherche des produits. Avec categoryId (voir list_categories), classe par ImpactScore "
                    + "décroissant (meilleur ImpactScore d'abord) ou par prix, et écarte les produits non notés. Sans "
                    + "categoryId, recherche texte sur tout le site, par pertinence (index en français). Renvoie "
                    + "l'ImpactScore sur 20, le rang dans la catégorie, la capacité (couverts, kg, litres, pouces, Go), "
                    + "la meilleure offre (lien affilié) et la page Nudger du produit, une ligne par modèle (les GTIN "
                    + "des autres variantes du modèle dans variantGtins). "
                    + "subcategoryId, filters et minImpactScore restreignent la liste d'une catégorie sans changer "
                    + "son ordre.",
            annotations = @McpTool.McpAnnotations(title = "Chercher des produits", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public SearchResult searchProducts(McpTransportContext context,
            @McpToolParam(description = "Texte libre : marque, modèle, type de produit ou GTIN. Obligatoire sans categoryId.",
                    required = false) String query,
            @McpToolParam(description = "Identifiant de catégorie renvoyé par list_categories, par exemple washing-machine.",
                    required = false) String categoryId,
            @McpToolParam(description = "Prix maximum en euros.", required = false) Double maxPrice,
            @McpToolParam(description = "État : neuf ou occasion (occasion inclut le reconditionné).",
                    required = false) String condition,
            @McpToolParam(description = "Tri dans une catégorie : impact (défaut) ou prix.", required = false) String sortBy,
            @McpToolParam(description = "Nombre de produits, 5 par défaut, 20 au maximum.", required = false) Integer limit,
            @McpToolParam(description = "Sous-catégorie de categoryId (voir list_categories) : applique les filtres "
                    + "de sa page.", required = false) String subcategoryId,
            @McpToolParam(description = "Filtres techniques de la catégorie, clés de list_category_filters : min et/ou "
                    + "max pour un filtre numeric, values pour un filtre keyword. Une autre clé est refusée.",
                    required = false) List<ProductFilter> filters,
            @McpToolParam(description = "ImpactScore minimum sur 20 (écarte les produits non notés).",
                    required = false) Double minImpactScore,
            @McpToolParam(description = "true par défaut : seuls les produits ayant au moins une offre active. "
                    + "false n'ajoute pas de produits sans offre : Nudger ne liste que des produits en vente.",
                    required = false) Boolean activeOffersOnly,
            @McpToolParam(description = "true par défaut. false : aucun lien marchand, les offres gardent marchand et "
                    + "prix ; identifie les produits par gtin et productUrl.", required = false) Boolean includeLinks) {
        return guard("search_products", () -> service.search(new SearchQuery(query, categoryId, subcategoryId,
                maxPrice, condition, sortBy, limit, minImpactScore, filters, activeOffersOnly, includeLinks),
                channel(context)));
    }

    /**
     * @param categoryId    category identifier
     * @param subcategoryId sub-category identifier
     * @return the figures of the category
     */
    @McpTool(generateOutputSchema = true, name = "get_category_stats", title = "Chiffres d'une catégorie",
            description = "Chiffres d'une catégorie ou d'une sous-catégorie, à la date asOf : produits référencés "
                    + "(productsCount, catégorie seulement), produits avec une offre active, produits notés, prix neuf "
                    + "(min, p25, médiane, p75, max) et répartition de l'ImpactScore des produits notés (médiane, 10 "
                    + "tranches de 2 points sur 20). Méthode : comptes exacts de Nudger ; prix neuf = meilleure offre "
                    + "neuve active, une valeur par produit, sur les produits dont l'offre la moins chère est neuve, "
                    + "percentiles au rang le plus proche (approximate=true s'ils sont estimés). Avec subcategoryId, "
                    + "mêmes chiffres sur les filtres de la sous-catégorie.",
            annotations = @McpTool.McpAnnotations(title = "Chiffres d'une catégorie", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CategoryStatsResult getCategoryStats(
            @McpToolParam(description = "Identifiant de catégorie renvoyé par list_categories, par exemple dishwasher.")
            String categoryId,
            @McpToolParam(description = "Sous-catégorie de la catégorie (voir list_categories).", required = false)
            String subcategoryId) {
        return guard("get_category_stats", () -> statsService.stats(categoryId, subcategoryId));
    }

    /**
     * @param categoryId category identifier
     * @return the filters of the category
     */
    @McpTool(generateOutputSchema = true, name = "list_category_filters", title = "Filtres d'une catégorie",
            description = "Filtres techniques d'une catégorie utilisables dans search_products.filters (dimensions, "
                    + "capacité, classe énergie, marque...) : clé, nom, type (numeric avec min et max observés, keyword "
                    + "avec les valeurs les plus fréquentes) et unité.",
            annotations = @McpTool.McpAnnotations(title = "Filtres d'une catégorie", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CategoryFiltersResult listCategoryFilters(
            @McpToolParam(description = "Identifiant de catégorie renvoyé par list_categories.") String categoryId) {
        return guard("list_category_filters", () -> filterService.describe(categoryId));
    }

    /**
     * @param context transport context holding the client channel
     * @param gtin    product GTIN
     * @return the product sheet
     */
    @McpTool(generateOutputSchema = true, name = "get_product", title = "Fiche produit",
            description = "Fiche d'un produit par GTIN : ImpactScore sur 20 et rang, critères de la méthode avec leur "
                    + "note sur 20 et, en méthodologie 2 seulement, le poids appliqué (l'ImpactScore est alors la somme "
                    + "des notes pondérées), classe "
                    + "énergie, caractéristiques techniques (dimensions, capacités...), meilleures offres neuves et "
                    + "d'occasion (liens affiliés), historique du prix.",
            annotations = @McpTool.McpAnnotations(title = "Fiche produit", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public ProductSheet getProduct(McpTransportContext context,
            @McpToolParam(description = "GTIN (code-barres EAN) du produit, 8 à 14 chiffres.") String gtin) {
        return guard("get_product", () -> service.productSheet(gtin, channel(context)));
    }

    /**
     * @param context transport context holding the client channel
     * @param gtins   GTINs to compare
     * @return the comparison
     */
    @McpTool(generateOutputSchema = true, name = "compare_products", title = "Comparer des produits",
            description = "Compare 2 ou 3 produits côte à côte : ImpactScore, capacité, critères (avec leur poids en "
                    + "méthodologie 2 seulement), classe énergie, meilleure offre. Indique le plus écologique quand ils "
                    + "sont de la même catégorie.",
            annotations = @McpTool.McpAnnotations(title = "Comparer des produits", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public ComparisonResult compareProducts(McpTransportContext context,
            @McpToolParam(description = "Liste de 2 ou 3 GTIN.") List<String> gtins) {
        return guard("compare_products", () -> service.compare(gtins, channel(context)));
    }

    /**
     * @param context transport context holding the client channel
     * @param gtin    product GTIN
     * @return the used offers
     */
    @McpTool(generateOutputSchema = true, name = "find_used_alternatives", title = "Occasion et reconditionné",
            description = "Offres d'occasion et reconditionnées suivies pour un produit, l'économie par rapport au "
                    + "neuf et la tendance du prix d'occasion.",
            annotations = @McpTool.McpAnnotations(title = "Occasion et reconditionné", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public UsedAlternativesResult findUsedAlternatives(McpTransportContext context,
            @McpToolParam(description = "GTIN (code-barres EAN) du produit, 8 à 14 chiffres.") String gtin) {
        return guard("find_used_alternatives", () -> service.usedAlternatives(gtin, channel(context)));
    }

    /**
     * @param context      transport context holding the client channel
     * @param gtin         reference product GTIN
     * @param maxPrice     price ceiling of the best new offer
     * @param limit        number of alternatives
     * @param includeLinks whether offers carry their link
     * @return the better rated alternatives
     */
    @McpTool(generateOutputSchema = true, name = "find_better_alternatives", title = "Alternatives mieux notées",
            description = "Pour un produit (GTIN) d'une catégorie notée, liste les produits de la même catégorie dont "
                    + "l'ImpactScore est strictement plus élevé et l'usage comparable : capacité voisine (couverts, kg, "
                    + "litres, pouces) ou même stockage pour un smartphone (Go), quand elle est connue, et meilleure "
                    + "offre neuve au plus 120 % de celle du produit quand il en a une, ou au plus maxPrice. "
                    + "Classés par ImpactScore décroissant, une ligne par modèle (les GTIN des autres variantes du "
                    + "modèle dans variantGtins), avec le gain en points, la capacité et la meilleure offre neuve. "
                    + "appliedFilters donne la comparaison appliquée. Un produit non noté n'a pas d'alternative.",
            annotations = @McpTool.McpAnnotations(title = "Alternatives mieux notées", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public BetterAlternativesResult findBetterAlternatives(McpTransportContext context,
            @McpToolParam(description = "GTIN (code-barres EAN) du produit de référence, 8 à 14 chiffres.") String gtin,
            @McpToolParam(description = "Prix maximum en euros de la meilleure offre neuve, à la place du plafond par "
                    + "défaut (120 % du meilleur prix neuf du produit).", required = false) Double maxPrice,
            @McpToolParam(description = "Nombre d'alternatives, 5 par défaut, 20 au maximum.", required = false)
            Integer limit,
            @McpToolParam(description = "true par défaut. false : aucun lien marchand, les offres gardent marchand et "
                    + "prix.", required = false) Boolean includeLinks) {
        return guard("find_better_alternatives", () -> alternativesService.find(gtin, maxPrice, limit, includeLinks,
                channel(context)));
    }

    /**
     * @param context transport context holding the client channel
     * @param gtin    product GTIN
     * @return the price advice
     */
    @McpTool(generateOutputSchema = true, name = "price_advice", title = "Bon moment pour acheter ?",
            description = "Situe le prix actuel d'un produit par rapport à son historique (plus bas, médiane, "
                    + "tendance, date du premier relevé), neuf et occasion.",
            annotations = @McpTool.McpAnnotations(title = "Bon moment pour acheter ?", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public PriceAdviceResult priceAdvice(McpTransportContext context,
            @McpToolParam(description = "GTIN (code-barres EAN) du produit, 8 à 14 chiffres.") String gtin) {
        return guard("price_advice", () -> service.priceAdvice(gtin, channel(context)));
    }

    /**
     * @param categoryId category identifier
     * @return the methodology
     */
    @McpTool(generateOutputSchema = true, name = "explain_impact_score", title = "Méthode de l'ImpactScore",
            description = "Explique l'ImpactScore : principes, et pour une catégorie les critères (mêmes id que les "
                    + "critères de get_product) avec leur poids en méthodologie 2 seulement, et les niveaux de position. "
                    + "Les critères et leurs poids expliquent l'écart de note entre deux produits d'une catégorie.",
            annotations = @McpTool.McpAnnotations(title = "Méthode de l'ImpactScore", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public MethodologyResult explainImpactScore(
            @McpToolParam(description = "Identifiant de catégorie (voir list_categories). Sans catégorie : principes généraux.",
                    required = false) String categoryId) {
        return guard("explain_impact_score", () -> service.methodology(categoryId));
    }

    /**
     * Runs a tool and keeps its failures agent-facing: an {@link AgentFacingException} (French, said once) and an
     * MCP protocol error pass as they are; any other failure is logged at ERROR, by class and stack only, and
     * reaches the agent as a generic internal error, so no Java message or class name leaks to it. The failure class,
     * or the return of the tool, is recorded for the usage metrics ({@link ToolOutcome}).
     */
    private static <T> T guard(String tool, Supplier<T> call) {
        try {
            T result = call.get();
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
