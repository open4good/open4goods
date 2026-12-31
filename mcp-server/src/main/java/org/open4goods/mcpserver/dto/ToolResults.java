package org.open4goods.mcpserver.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

/**
 * JSON results returned by the MCP tools: the public contract seen by agents.
 *
 * <p>Each tool publishes the JSON Schema of its result ({@code outputSchema}) and returns it as
 * {@code structuredContent}, with the same JSON as text for clients that do not read it. The schema is generated
 * from these records: a component is required unless it is {@link Nullable}, and every record omits its null
 * components ({@code NON_NULL}). A component that can be null must therefore be {@link Nullable}, or the SDK
 * rejects the result against its own schema and the agent gets an error ({@code ToolContractTest} calls every tool
 * with null-heavy answers). A component's schema description is a {@link JsonPropertyDescription}: Spring AI makes a
 * component annotated with swagger's {@code @Schema} required unless its {@code requiredMode} is
 * {@code NOT_REQUIRED}.</p>
 *
 * <p>Prices are in euros, with their cents. GTINs are strings of digits, padded to 13 like the product page URL
 * ({@code 0684910432559}). Links always point at the public site: {@code productUrl} is the Nudger product page,
 * {@code link} of an offer is a tracked {@code /contrib/} affiliate link.</p>
 */
public final class ToolResults {

    /**
     * Schema description of {@code impactScore.positionLevel}: assistants read {@code excellent} as a grade of the
     * score, while a TV at 10.9/20 is {@code excellent} in its category.
     */
    static final String POSITION_LEVEL_DESCRIPTION = "Niveau de la position du produit dans sa catégorie (excellent, "
            + "good, fair, poor), déduit de betterThanPercent selon les seuils de explain_impact_score.positionLevels. "
            + "Ce n'est pas une appréciation de l'ImpactScore sur 20. Absent pour une note de méthodologie 3 : "
            + "betterThanPercent dit la position.";

    /**
     * Schema description of {@code impactScore.noPositionReason}: a rated product without offer has a score and no
     * position, which must read neither as "not rated" nor as "alone in its category".
     */
    static final String NO_POSITION_REASON_DESCRIPTION = "Pourquoi un produit noté n'a pas de position. "
            + "NOT_IN_LAST_RANKING : il n'avait pas d'offre au dernier calcul des notes, et seuls les produits avec "
            + "une offre sont classés ; son ImpactScore reste valable, sans rang ni effectif à citer. METHODOLOGY_V1 : "
            + "sa catégorie utilise encore la méthodologie 1, dont le serveur ne donne pas les rangs.";

    private ToolResults() {
    }

    /** Result of {@code list_categories}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CategoriesResult(List<CategoryView> categories, String note) {
    }

    /** One covered category, with its sub-categories when it has some. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CategoryView(String id, @Nullable String name, @Nullable String url,
            @Nullable List<SubcategoryView> subcategories) {
    }

    /** One sub-category (search-intent page) of a covered category: {@code id} is the {@code subcategoryId}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SubcategoryView(String id, String name, @Nullable String url) {
    }

    /**
     * ImpactScore of a product. {@code rated} is false when Nudger does not score the product: the
     * product must then not be presented as an eco recommendation.
     *
     * @param scoreOn20          ImpactScore out of 20, {@code null} when not rated
     * @param position           rank among the products of its category rated by the last scoring run (1 is best,
     *                           tied products share it), V2 methodology only
     * @param rankedAmong        products of the category rated by that last scoring run, the population of
     *                           {@code position}; not the current count of {@code get_category_stats.ratedCount}
     * @param betterThanPercent  whole percent of the other ranked products strictly worse, rounded down
     * @param positionLevel      level of the product's position in its category ({@code excellent}, {@code good},
     *                           {@code fair}, {@code poor}): {@code betterThanPercent} against the thresholds of
     *                           {@code explain_impact_score.positionLevels}, never a grade of the score out of 20
     * @param notRatedReason     why the product is not rated: {@code UNCLASSIFIED} (no category yet),
     *                           {@code CATEGORY_NOT_COVERED} (a category Nudger does not rate) or front-api's reason
     * @param noPositionReason   why a rated product has no position: {@code METHODOLOGY_V1} (its category still uses
     *                           methodology 1) or {@code NOT_IN_LAST_RANKING} (no offer at the last scoring run: only
     *                           the products with an offer are ranked)
     * @param methodologyVersion version of the methodology the score was computed with; for a product that is not
     *                           rated, the one of its category. Between the deployment of a version and its batch,
     *                           a score is still of the version before
     * @param knownCriteria      methodology 3: criteria of the category the product has a value for
     * @param totalCriteria      methodology 3: criteria of the category that apply to the product
     * @param possibleMin        methodology 3, {@code get_product} and {@code compare_products}: the score if every
     *                           unknown criterion had the worst value
     * @param possibleMax        the same with the best value
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ImpactScoreView(boolean rated, @Nullable Double scoreOn20, @Nullable Integer position,
            @Nullable Integer rankedAmong, @Nullable Integer betterThanPercent,
            @JsonPropertyDescription(POSITION_LEVEL_DESCRIPTION) @Nullable String positionLevel,
            @Nullable String notRatedReason,
            @JsonPropertyDescription(NO_POSITION_REASON_DESCRIPTION) @Nullable String noPositionReason,
            @JsonPropertyDescription("Version de la méthodologie de la note ; pour un produit non noté, celle de sa "
                    + "catégorie.") @Nullable Integer methodologyVersion,
            @JsonPropertyDescription("Méthodologie 3 : nombre de critères dont la valeur est connue pour ce produit, "
                    + "hors donnée de marque.") @Nullable Integer knownCriteria,
            @JsonPropertyDescription("Méthodologie 3 : nombre de critères de la catégorie qui s'appliquent à ce "
                    + "produit, hors donnée de marque. Un critère inconnu compte à la valeur basse de sa catégorie.")
            @Nullable Integer totalCriteria,
            @JsonPropertyDescription("Méthodologie 3, get_product et compare_products : ImpactScore sur 20 qu'aurait "
                    + "le produit si chaque critère inconnu avait la pire valeur. Égal à scoreOn20 sans critère "
                    + "inconnu ; absent quand le détail de la note n'est pas disponible.") @Nullable Double possibleMin,
            @JsonPropertyDescription("Méthodologie 3, get_product et compare_products : ImpactScore sur 20 qu'aurait "
                    + "le produit si chaque critère inconnu avait la meilleure valeur.") @Nullable Double possibleMax) {

        /** A score without the fields of methodology 3. */
        public ImpactScoreView(boolean rated, @Nullable Double scoreOn20, @Nullable Integer position,
                @Nullable Integer rankedAmong, @Nullable Integer betterThanPercent, @Nullable String positionLevel,
                @Nullable String notRatedReason, @Nullable String noPositionReason,
                @Nullable Integer methodologyVersion) {
            this(rated, scoreOn20, position, rankedAmong, betterThanPercent, positionLevel, notRatedReason,
                    noPositionReason, methodologyVersion, null, null, null, null);
        }
    }

    /** One merchant offer with its tracked affiliate link; no {@code link} when the agent asked for none. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record OfferView(@Nullable String merchant, String condition, @Nullable Double price, @Nullable String link) {
    }

    /**
     * Product line of a search or a comparison.
     *
     * @param capacity     size that frames the comparison, with its unit: place settings of a dishwasher, kg of a
     *                     washing machine, litres of a refrigerator or an oven, inches of a TV, GB of
     *                     a smartphone's storage
     * @param variantGtins in a list of {@code search_products} or {@code find_better_alternatives}, the GTINs of the
     *                     other products of the list that are the same model (same brand, model and capacity, another
     *                     colour for instance), shown once on this line; absent when there is none
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ProductSummary(String gtin, @Nullable String name, @Nullable String brand, @Nullable String model,
            @Nullable String categoryId, boolean categoryCovered, @Nullable String capacity,
            ImpactScoreView impactScore, @Nullable Integer offersCount, boolean hasUsedOffers,
            @Nullable OfferView bestOffer, @Nullable String productUrl,
            @JsonPropertyDescription("GTINs des autres produits de la liste qui sont le même modèle (même marque, même "
                    + "modèle et même capacité, par exemple une autre couleur), regroupés sur cette ligne ; get_product "
                    + "les ouvre. Absent sans variante.") @Nullable List<String> variantGtins) {

        /**
         * @param gtins GTINs of the other variants of the model, in list order
         * @return this line standing for the variants
         */
        public ProductSummary withVariantGtins(List<String> gtins) {
            return new ProductSummary(gtin, name, brand, model, categoryId, categoryCovered, capacity, impactScore,
                    offersCount, hasUsedOffers, bestOffer, productUrl, gtins.isEmpty() ? null : List.copyOf(gtins));
        }
    }

    /**
     * Product of a site-wide search without category: its price facts, but no score and no link (GOU-5513).
     *
     * @param offersCount current offers, of any condition even when one is asked for, as {@code get_product}
     * @param bestOffer   {@code product.bestOffer} of {@code get_product} without its {@code link}, or the best offer of
     *                    the {@code condition} asked for; absent when no offer has both a price and a tracked link
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NotCoveredProduct(String gtin, @Nullable String name,
            @JsonPropertyDescription("Nombre d'offres en cours, tous états confondus, même quand condition est donné.")
            @Nullable Integer offersCount,
            @JsonPropertyDescription("Meilleur prix parmi les marchands suivis, sans lien : marchand, état, prix en "
                    + "euros. Pour l'état demandé quand condition est donné. Absent sans offre à afficher.")
            @Nullable OfferView bestOffer) {
    }

    /** Result of {@code search_products}: {@code categoryId} is the searched category, none for a site-wide search. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SearchResult(@Nullable String categoryId, @Nullable String subcategoryId, @Nullable String rankedBy,
            List<ProductSummary> products, @Nullable List<NotCoveredProduct> notCovered, @Nullable String note,
            @Nullable String disclosure) {
    }

    /**
     * One criterion of the ImpactScore matrix of the product's category, id as in {@code explain_impact_score}.
     * In methodology 2, a criterion the product does not fill in has no score and no weight: its weight is spread
     * over the others, so the ImpactScore is the sum of {@code weightPercent × scoreOn20 / 100}. In methodology 1,
     * an imputed score counts and no weight is given: the api's fallback for a missing criterion is not exposed, so
     * the matrix weights do not reproduce the score. In methodology 3 (GOU-5825), every criterion that applies counts:
     * an unknown one at the low value of the category ({@code status} {@code unknown}), and the ImpactScore is the sum
     * of {@code points}; a criterion that does not apply has neither score, weight nor points.
     *
     * <p>A brand criterion (GOU-4451) has {@code type} {@value #BRAND_CRITERION}, its source, edition and note, as in
     * {@code explain_impact_score}: it is listed only when the product has its value, never as a missing criterion
     * (without value, its weight is spread over the product's criteria). The others have none of these fields.</p>
     *
     * @param scoreOn20     score of the product on this criterion against its category, out of 20
     * @param weightPercent weight applied to this criterion for this product, in percent (from methodology 2)
     * @param imputed       true when the score is imputed, not measured (methodology 1 only)
     * @param status        methodology 3: {@code known}, {@code unknown} or {@code notApplicable}
     * @param points        methodology 3: points given to the ImpactScore, out of 20
     * @param maxPoints     methodology 3: points of the best value
     * @param valueLabel    methodology 3, criterion read in a value table: the value read for the product
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CriterionView(String id, String name, @Nullable Double scoreOn20, @Nullable Double weightPercent,
            @Nullable Boolean imputed,
            @JsonPropertyDescription("brand pour une donnée de marque, hors couverture ; absent pour un critère du "
                    + "produit") @Nullable String type,
            @JsonPropertyDescription("Source de la donnée de marque") @Nullable String source,
            @JsonPropertyDescription("Édition de la source en vigueur pour la catégorie") @Nullable String edition,
            @JsonPropertyDescription("Lien vers l'édition de la source") @Nullable String sourceUrl,
            @JsonPropertyDescription("Portée d'une donnée de marque") @Nullable String note,
            @JsonPropertyDescription("Méthodologie 3. known : le produit a une valeur. unknown : il n'en a pas, et "
                    + "scoreOn20 est la valeur basse de la catégorie, comptée dans la note. notApplicable : le "
                    + "critère ne concerne pas ce produit et ne compte pas.") @Nullable String status,
            @JsonPropertyDescription("Méthodologie 3 : points que le critère donne à l'ImpactScore, sur 20. La somme "
                    + "des points des critères est l'ImpactScore, aux arrondis près.") @Nullable Double points,
            @JsonPropertyDescription("Méthodologie 3 : points que le critère donnerait avec la meilleure valeur.")
            @Nullable Double maxPoints,
            @JsonPropertyDescription("Méthodologie 3, critère dont la valeur est lue dans une table : la valeur lue "
                    + "pour ce produit (« R32 » pour le fluide d'un climatiseur, « OLED » pour la dalle d'un "
                    + "téléviseur), à citer pour dire ce que vaut le produit sur ce critère. Absent pour les autres "
                    + "critères et quand la valeur est inconnue.") @Nullable String valueLabel) {

        /** A criterion of methodology 3 that is not read in a value table. */
        public CriterionView(String id, String name, @Nullable Double scoreOn20, @Nullable Double weightPercent,
                @Nullable Boolean imputed, @Nullable String type, @Nullable String source, @Nullable String edition,
                @Nullable String sourceUrl, @Nullable String note, @Nullable String status, @Nullable Double points,
                @Nullable Double maxPoints) {
            this(id, name, scoreOn20, weightPercent, imputed, type, source, edition, sourceUrl, note, status, points,
                    maxPoints, null);
        }

        /** A criterion before methodology 3, with its brand fields. */
        public CriterionView(String id, String name, @Nullable Double scoreOn20, @Nullable Double weightPercent,
                @Nullable Boolean imputed, @Nullable String type, @Nullable String source, @Nullable String edition,
                @Nullable String sourceUrl, @Nullable String note) {
            this(id, name, scoreOn20, weightPercent, imputed, type, source, edition, sourceUrl, note, null, null, null);
        }

        /** A criterion of the product itself, without brand fields. */
        public CriterionView(String id, String name, @Nullable Double scoreOn20, @Nullable Double weightPercent,
                @Nullable Boolean imputed) {
            this(id, name, scoreOn20, weightPercent, imputed, null, null, null, null, null);
        }
    }

    /**
     * Price facts of one condition (new or used), in euros with their cents.
     *
     * @param lastVariation         current price minus {@code lastVariationMerchant}'s previous price (GOU-3000)
     * @param lastVariationMerchant merchant of the previous price: the merchant of the best offer when the history
     *                              has an earlier price of it, otherwise the merchant of the previous best price;
     *                              absent when unknown (prices recorded before GOU-3000)
     * @param lowestPrice           lowest best price of the history, whatever its merchant
     * @param medianPrice           usual price ({@code ProductViewMapper.usualPrice}): median of the prices of
     *                              {@code medianMerchant}, the merchant of the best offer, in the history of each
     *                              merchant when it has 3 records there (GOU-3215); else in the best price history,
     *                              when it has 3 records and that median does not exceed the median of all the best
     *                              prices recorded since {@code historySince}, else that median. Each change counts
     *                              once; absent when the merchant of the best offer has fewer than 3 records (GOU-3205)
     * @param medianMerchant        merchant whose prices give {@code medianPrice}; absent when it is the median of all
     *                              the records
     * @param historySince          date of the first price recorded by Nudger for this condition
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PriceTrendView(@Nullable Double currentPrice, @Nullable String trend,
            @JsonPropertyDescription(LAST_VARIATION_DESCRIPTION) @Nullable Double lastVariation,
            @JsonPropertyDescription(LAST_VARIATION_MERCHANT_DESCRIPTION) @Nullable String lastVariationMerchant,
            @Nullable Double lowestPrice, @Nullable LocalDate lowestPriceDate,
            @JsonPropertyDescription(MEDIAN_PRICE_DESCRIPTION) @Nullable Double medianPrice,
            @JsonPropertyDescription(MEDIAN_MERCHANT_DESCRIPTION) @Nullable String medianMerchant,
            @Nullable Double highestPrice, @Nullable LocalDate historySince) {
    }

    /** Schema description of {@link PriceTrendView#lastVariation()}. */
    static final String LAST_VARIATION_DESCRIPTION = "Prix actuel moins le prix précédent de lastVariationMerchant. Quand "
            + "lastVariationMerchant est le marchand de la meilleure offre, c'est la variation du prix de ce marchand ; "
            + "sinon, c'est un changement de meilleure offre entre deux marchands, pas une hausse ni une baisse d'un "
            + "marchand.";

    /** Schema description of {@link PriceTrendView#lastVariationMerchant()}. */
    static final String LAST_VARIATION_MERCHANT_DESCRIPTION = "Marchand du prix précédent auquel lastVariation compare "
            + "le prix actuel. Absent quand ce marchand est inconnu (prix relevés avant que Nudger ne garde le "
            + "marchand).";

    /** Schema description of {@link PriceTrendView#medianPrice()}. */
    static final String MEDIAN_PRICE_DESCRIPTION = "Prix habituel : médiane des prix de medianMerchant, le marchand de la "
            + "meilleure offre, relevés qu'il ait ou non le meilleur prix parmi les marchands suivis. À défaut de "
            + "3 tels relevés, médiane de ses prix des jours où il avait ce meilleur prix, quand elle ne dépasse pas "
            + "celle de tous les relevés ; sinon "
            + "médiane de tous les relevés. Chaque changement de prix compte une fois. Absent quand le marchand de la "
            + "meilleure offre a moins de 3 relevés : pas de prix habituel fiable.";

    /** Schema description of {@link PriceTrendView#medianMerchant()}. */
    static final String MEDIAN_MERCHANT_DESCRIPTION = "Marchand de la meilleure offre, dont les prix donnent "
            + "medianPrice. Absent quand medianPrice est absent ou est la médiane de tous les relevés, plus basse que "
            + "celle de ce marchand.";

    /**
     * Result of {@code get_product}. {@code newOffers} and {@code usedOffers} are the next cheapest offers after
     * {@code product.bestOffer}, which they do not repeat.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ProductSheet(ProductSummary product, @Nullable String energyClass, List<CriterionView> criteria,
            @Nullable List<AttributeView> attributes, List<OfferView> newOffers, List<OfferView> usedOffers,
            @Nullable PriceTrendView newPrices, @Nullable String note, String disclosure) {
    }

    /** One technical attribute of a product (dimension, capacity...), {@code key} as in {@code list_category_filters}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AttributeView(String key, @Nullable String name, String value, @Nullable String unit) {
    }

    /** Result of {@code compare_products}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ComparisonResult(List<ComparedProduct> products, @Nullable List<String> notFound,
            @Nullable String bestImpactGtin, String note, String disclosure) {
    }

    /** One product of a comparison, with the criteria of {@code get_product}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ComparedProduct(ProductSummary product, @Nullable String energyClass,
            @Nullable List<CriterionView> criteria) {
    }

    /**
     * Result of {@code find_used_alternatives}. {@code usedOffers} are the next cheapest used offers after
     * {@code product.bestOffer}, which they do not repeat.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record UsedAlternativesResult(ProductSummary product, @Nullable Double bestNewPrice,
            List<OfferView> usedOffers, @Nullable Double savingPercent, @Nullable PriceTrendView usedPrices, String note,
            String disclosure) {
    }

    /** Result of {@code price_advice}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PriceAdviceResult(ProductSummary product, @Nullable PriceTrendView newPrices,
            @Nullable PriceTrendView usedPrices, String signal, String signalRule, String note, String disclosure) {
    }

    /** Result of {@code explain_impact_score}: {@code criteria} are the matrix of the category, heaviest first. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MethodologyResult(@Nullable String categoryId, @Nullable String categoryName,
            @Nullable Integer methodologyVersion, @Nullable String methodologyRevision,
            @Nullable List<CriterionWeightView> criteria,
            @JsonPropertyDescription("Seuils des niveaux de position. Absent en méthodologie 3.")
            @Nullable List<PositionLevelView> positionLevels,
            String principles, @Nullable String categoryUrl, String methodologyUrl,
            @JsonPropertyDescription("Méthodologie 3 : empreinte de l'échelle de la catégorie (bornes, valeurs "
                    + "basses, règles « sans objet »).") @Nullable String scaleRevision,
            @JsonPropertyDescription("Méthodologie 3 : date des données dont l'échelle est tirée.")
            @Nullable String scaleDate,
            @JsonPropertyDescription("Méthodologie 3 : règle qui donne la valeur basse de chaque critère, comptée "
                    + "pour un produit dont la valeur est inconnue.") @Nullable String lowValueRule) {
    }

    /**
     * One criterion of the ImpactScore matrix of a category, id as in the {@code criteria} of a product. A brand
     * criterion (GOU-4438) has {@code type} {@value #BRAND_CRITERION}, its source and edition and a note; the others
     * have none of these fields, as before.
     *
     * @param weightPercent weight of the criterion in the matrix, in percent (from methodology 2)
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CriterionWeightView(String id, String name, @Nullable Double weightPercent,
            @JsonPropertyDescription("brand pour une donnée de marque, hors couverture ; absent pour un critère du "
                    + "produit") @Nullable String type,
            @JsonPropertyDescription("Source de la donnée de marque") @Nullable String source,
            @JsonPropertyDescription("Édition de la source en vigueur pour la catégorie ; absente quand aucune "
                    + "édition en vigueur ne couvre la catégorie : aucun produit n'a alors de valeur") @Nullable String edition,
            @JsonPropertyDescription("Lien vers l'édition de la source") @Nullable String sourceUrl,
            @JsonPropertyDescription("Portée d'une donnée de marque") @Nullable String note,
            @JsonPropertyDescription("Méthodologie 3 : pourquoi le critère a ce poids.") @Nullable String reason,
            @JsonPropertyDescription("Méthodologie 3 : sources de la raison du poids.")
            @Nullable List<SourceView> reasonSources,
            @JsonPropertyDescription("Méthodologie 3 : unité de worstValue et bestValue.") @Nullable String unit,
            @JsonPropertyDescription("Méthodologie 3. bounds : la note va de worstValue à bestValue. grades : la "
                    + "note est celle de la classe du produit, ou de la valeur lue pour lui dans une table "
                    + "(technologie de dalle d'un téléviseur), donnée dans grades.") @Nullable String scaleType,
            @JsonPropertyDescription("Méthodologie 3 : valeur qui vaut 0 sur 20.") @Nullable Double worstValue,
            @JsonPropertyDescription("Méthodologie 3 : valeur qui vaut 20 sur 20.") @Nullable Double bestValue,
            @JsonPropertyDescription("Méthodologie 3 : note sur 20 de chaque classe, ou de chaque valeur d'une table "
                    + "(« OLED », « QLED »), la meilleure d'abord.")
            @Nullable List<GradeView> grades,
            @JsonPropertyDescription("Méthodologie 3 : note sur 20 comptée pour un produit dont la valeur est "
                    + "inconnue.") @Nullable Double lowScoreOn20) {

        /** A criterion before methodology 3. */
        public CriterionWeightView(String id, String name, @Nullable Double weightPercent, @Nullable String type,
                @Nullable String source, @Nullable String edition, @Nullable String sourceUrl, @Nullable String note) {
            this(id, name, weightPercent, type, source, edition, sourceUrl, note, null, null, null, null, null, null,
                    null, null);
        }
    }

    /** Source of the reason of a weight (methodology 3). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SourceView(String title, String url) {
    }

    /** Score out of 20 of one class, or of one value of a value table of codes, of a criterion (methodology 3). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GradeView(String grade, double scoreOn20) {
    }

    /** {@code type} of a brand criterion of {@link CriterionWeightView}. */
    public static final String BRAND_CRITERION = "brand";

    /** Threshold of a position level: products better than {@code minBetterThanPercent} % of the category. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PositionLevelView(@Nullable String level, @Nullable Double minBetterThanPercent) {
    }

    /**
     * Result of {@code get_category_stats}.
     *
     * @param asOf                  date the figures were computed
     * @param productsCount         products of the category known to Nudger, excluded ones aside (category only)
     * @param withActiveOffersCount products with at least one active offer
     * @param ratedCount            products rated now among them; not the {@code rankedAmong} of a product, counted at
     *                              the last scoring run
     * @param newPrice              price of the best active new offer, one value per product
     * @param impactScore           distribution of the ImpactScore of the rated products
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CategoryStatsResult(String categoryId, @Nullable String subcategoryId, LocalDate asOf,
            @Nullable Long productsCount, @Nullable Long withActiveOffersCount, @Nullable Long ratedCount,
            @Nullable NewPriceStats newPrice, @Nullable ImpactScoreDistribution impactScore,
            @Nullable String categoryUrl, @Nullable String subcategoryUrl, @Nullable String note) {
    }

    /**
     * New price figures in euros. {@code approximate} is false when every value is an actual price at its rank
     * (nearest rank), true when the quartiles are interpolated from a histogram.
     *
     * @param productsCount         products the figures are computed on: those whose cheapest offer is new
     * @param newOfferProductsCount products with at least one active new offer, cheapest or not
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NewPriceStats(@Nullable Double min, @Nullable Double p25, @Nullable Double median,
            @Nullable Double p75, @Nullable Double max, boolean approximate, @Nullable Long productsCount,
            @Nullable Long newOfferProductsCount) {
    }

    /** ImpactScore median and histogram (10 bands of 2 points over 0-20) of the rated products. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ImpactScoreDistribution(@Nullable Double median, List<ScoreBucket> buckets) {
    }

    /** Rated products whose ImpactScore is in {@code [from, to[} (the last band includes 20). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ScoreBucket(int from, int to, long count) {
    }

    /**
     * Result of {@code find_better_alternatives}: products of the reference's category whose ImpactScore is strictly
     * higher, comparable in use, in ImpactScore order (highest first).
     *
     * @param reference      the product the alternatives replace, with its best new offer (the price basis)
     * @param categoryId     category of the reference, where the alternatives come from; absent for a product without
     *                       category
     * @param appliedFilters the comparison as it was applied, absent when no search was made (reference not rated)
     * @param alternatives   the alternatives, best ImpactScore first, possibly empty
     * @param rankedBy       order of {@code alternatives}, absent when no search was made
     * @param note           what the agent must say: why there is no alternative, what was not compared
     * @param disclosure     affiliation disclosure, present when the result holds a merchant link
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record BetterAlternativesResult(ProductSummary reference, @Nullable String categoryId,
            @Nullable AppliedFilters appliedFilters, List<BetterAlternative> alternatives, @Nullable String rankedBy,
            String note, @Nullable String disclosure) {
    }

    /**
     * One alternative: a product line, its best new offer as {@code bestOffer}, and its gain over the reference.
     *
     * @param impactScoreGain ImpactScore points over the reference, from the scores out of 20 as shown (above 0)
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record BetterAlternative(ProductSummary product, double impactScoreGain) {
    }

    /**
     * The filters a {@code find_better_alternatives} search applied, so that the agent can explain the comparison.
     * They narrow the list; the order stays the ImpactScore.
     *
     * @param impactScoreAbove  ImpactScore of the reference out of 20: every alternative is strictly above it
     * @param capacity          band of comparable sizes, absent when the size was not compared (whole category)
     * @param maxPrice          price ceiling in euros of the best new offer, absent when no price was compared
     * @param referenceNewPrice best new price of the reference, the base of the default ceiling
     * @param priceRule         how the ceiling was set, or why there is none
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AppliedFilters(double impactScoreAbove, @Nullable CapacityBand capacity, @Nullable Double maxPrice,
            @Nullable Double referenceNewPrice, String priceRule) {
    }

    /**
     * Band of sizes compared with the reference's, bounds included. A product that does not fill in the size is left
     * out.
     *
     * @param attribute key of the sizing attribute ({@code PLACE_SETTINGS}, {@code WASHING_CAPACITY}...), as in
     *                  {@code list_category_filters}
     * @param unit      unit of the values
     * @param reference size of the reference
     * @param min       lowest size compared
     * @param max       highest size compared
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CapacityBand(String attribute, String unit, double reference, double min, double max) {
    }

    /** Result of {@code list_category_filters}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CategoryFiltersResult(String categoryId, List<FilterView> filters, String note) {
    }

    /**
     * One filter accepted by {@code search_products.filters}: {@code numeric} takes min/max, {@code keyword} takes
     * values. {@code min}/{@code max} are the observed bounds and {@code values} the most frequent values among
     * the products with an active offer, in the configured order of the attribute when it has one (energy classes
     * from A+++ to G). {@code valueLabels} gives the label of the values that have one (code to label, ADR 0025
     * section 10); the filter takes the value, never the label.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record FilterView(String key, String name, String type, @Nullable String unit, @Nullable Double min,
            @Nullable Double max, @Nullable List<String> values, @Nullable Map<String, String> valueLabels) {
    }
}
