package org.open4goods.model.vertical;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.Localisable;
import org.open4goods.model.StandardiserService;
import org.open4goods.model.eprel.EprelModelAliasTable;
import org.open4goods.model.constants.UrlConstants;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.model.product.ProductNature;
import org.open4goods.model.product.Score;

import org.open4goods.model.vertical.referential.TaxonomyReferentials;

import com.fasterxml.jackson.annotation.JsonMerge;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Le parametrage Yaml d'une verticale. Celui ci dispose soit de propriétés de
 * premier niveau, soit de sous-objets de configuration.
 *
 * @author goulven
 *
 */

public class VerticalConfig {


	/**
	 * Vertical ID
	 */
	private String id;

	/**
	 * Unified cross-referential taxonomy block supporting multiple entries per taxonomy
	 * (Wikidata, ETIM, Icecat, Google, EPREL, GS1 GPC, eCl@ss).
	 * This supplements the legacy scalar fields below, which are retained for backward compatibility.
	 */
	@JsonMerge
	private TaxonomyReferentials referentials = new TaxonomyReferentials();

	/**
	 * The corresponding google taxonomy ID
	 */
	private Integer googleTaxonomyId;

	/**
	 * The corresponding icecat taxonomy ID
	 */
	private Integer icecatTaxonomyId;

	/**
	 * When true, a product whose Icecat category ({@code externalIds.icecatCategoryId}) differs from
	 * {@link #icecatTaxonomyId} (the {@code icecatCategoryId} of the matrix) is not classified in this vertical,
	 * whatever its merchant categories (GOU-3919). A product not found in Icecat keeps the rule of its categories.
	 * The loader refuses it on a vertical without Icecat category. False by default.
	 */
	private boolean icecatCategoryRequired = false;

	/**
	 * Icecat category ids ({@code externalIds.icecatCategoryId}) that match this vertical, whatever the language of
	 * their name (GOU-4372). For a product with an Icecat category id, they replace the Icecat category names listed
	 * under {@code matchingCategories}; those names remain the fallback of a product without id (completed before
	 * GOU-3919). An id belongs to one vertical at most: the loader refuses a second one.
	 */
	private List<Integer> matchingIcecatCategoryIds = new ArrayList<>();

	/**
	 * Whether a product without EPREL data is excluded, declared by the vertical itself. {@code null} (default)
	 * leaves it to {@link ImpactScoreConfig#isEprelRequired()}, and to {@code true} without ImpactScore
	 * configuration. {@code false} is for a vertical that has no EPREL label, such as laptops (GOU-4202).
	 */
	private Boolean eprelRequired;

	/**
	 * Whether a product without EPREL data, in a vertical that does not require it, is excluded for
	 * {@code missing_eprel_low_coverage} when the ImpactScore thresholds would not rate it. {@code null} (default) and
	 * {@code true} keep the rule; {@code false} lifts it, the product then stays in the catalogue without rating
	 * (for a hidden vertical, GOU-4532).
	 */
	private Boolean lowCoverageExclusion;

	/**
	 * Words that name, in an offer title, another appliance sold with the one of the vertical ({@code hotte} for an
	 * oven). A product whose titles mostly sell such a bundle is excluded, cause {@code bundle} (GOU-5910). Compared
	 * word by word, ignoring case and accents. Empty (default): no product is excluded for it. Separate from
	 * {@link SameProductConfig#getBundleTerms()}, which one title is enough to trigger.
	 */
	private List<String> bundleExclusionTerms = new ArrayList<>();

	/**
	 * The corresponding EPREL taxonomy IDs.
	 */
	private List<String> eprelGroupNames = new ArrayList<>();

	/**
	 * EPREL appliance types ({@code categorySpecificAttributes.applianceType}, else {@code deviceType}, compared ignoring
	 * case) that the EPREL group does not confirm for this vertical: {@code COMBI} (refrigerator-freezer) in the freezer
	 * vertical, which shares its group with the refrigerator one (GOU-3538), {@code SMARTPHONE} in the tablet one
	 * (GOU-5916). Empty by default.
	 */
	private List<String> eprelExcludedApplianceTypes = new ArrayList<>();

	/**
	 * EPREL compartment types ({@code categorySpecificAttributes.compartments[].compartmentType}, compared ignoring
	 * case) of which a product needs one for its EPREL group to confirm this vertical; {@code wineStorageAppliance =
	 * true} counts as {@code WINE_STORAGE}. Without one, the group no longer keeps the vertical against the category
	 * vote, the excluding tokens and the excluding title patterns, but it does not take the product out of it either:
	 * a glass-door wine cooler declared {@code PANTRY} stays when its categories and titles are those of a wine
	 * cooler, a cigar humidor or a cool box sold in a wine cooler category leaves (GOU-3569). A product without
	 * compartment data is confirmed by its group alone. Empty by default.
	 */
	private List<String> eprelConfirmingCompartmentTypes = new ArrayList<>();

	/**
	 * Brand tables mapping commercial names and part numbers to the model registered in EPREL, discovered from
	 * classpath eprel-model-aliases/{vertical-id}/*.yml files.
	 */
	private List<EprelModelAliasTable> eprelModelAliases = new ArrayList<>();

	/**
	 * If true, then the vertical is handled through batch processing, but is not
	 * exposed on UI / sitemap.
	 **/
	private boolean enabled = false;

	/** Flag indicating whether this category should be highlighted as popular. */
	private boolean popular = false;

	/**
	 * Absolute path to the vertical image (should be hosted on nudger to avoid
	 * recaching failures). Provide a large one, thumnails will be generated
	 * automaticaly. MUST be PNG or JPG
	 */
	@JsonMerge
	@NotBlank
	private String verticalImage;

	/**
	 * Name of the Material Design Icon representing the vertical.
	 */
	private String mdiIcon;

	/**
	 * The product url, metas title, description, ....
	 */
	@JsonMerge
	private Map<String, ProductI18nElements> i18n = new HashMap<>();

//	@JsonMerge
//	private GenAiConfig genAiConfig = new GenAiConfig();

	/**
	 * The list of filters to be added to the ecological filters group
	 */
	private List<String> ecoFilters = new ArrayList<>();

	/**
	 * The list of filters to be added to the technical filters group
	 */
	private List<String> technicalFilters = new ArrayList<>();

	/**
	 * The list of filters to be added to the money ("Les sous") filters group
	 */
	private List<String> moneyFilters = new ArrayList<>();

	/**
	 * The list of attributes considered popular for frontend rendering.
	 */
	private List<String> popularAttributes = new ArrayList<>();

	/**
	 * The list of global technicals filters (weight, ..)
	 */
	private List<String> globalTechnicalFilters = new ArrayList<>();

	/**
	 * The list of attributes considered common/standard for this vertical (to be
	 * extracted by AI).
	 */
	private List<String> commonAttributes = new ArrayList<>();

	/**
	 * The categories that MUST BE PRESENT to associate to this vertical. Prefixed
	 * by datasource on which it applies, using "all" for all datasources
	 */

	private Map<String, Set<String>> matchingCategories = new HashMap<>();

	/**
	 * When true, the {@link #matchingCategories} of this vertical are only read for a product that every other
	 * vertical leaves unclassified (GOU-5623): the vertical never takes a product from another one, and its
	 * categories never vote against another one. For a vertical that shares its EPREL group and part of its merchant
	 * categories with an older one, such as monitors with TVs. False by default.
	 */
	private boolean unclassifiedProductsOnly = false;

	/**
	 * A list a words that will exclude the item from the category if encountered
	 */
	@JsonMerge
	private Set<String> excludingTokensFromCategoriesMatching = new HashSet<String>();

	/**
	 * Java regular expressions searched in the offer names of a product, upper-cased and
	 * without accents (GOU-3313). The vertical given by the categories is dropped when
	 * more than half of the distinct titles contain one of them and none of the
	 * {@link #keepingPatternsFromTitles}, unless the product EPREL group belongs to the
	 * vertical. Merged with {@code _default.yml}; empty means no title rule.
	 */
	@JsonMerge
	private Set<String> excludingPatternsFromTitles = new HashSet<String>();

	/**
	 * Java regular expressions that keep a title out of the
	 * {@link #excludingPatternsFromTitles} count (GOU-3313): an air conditioner set
	 * naming its indoor and outdoor units. Merged with {@code _default.yml}.
	 */
	@JsonMerge
	private Set<String> keepingPatternsFromTitles = new HashSet<String>();

	/**
	 * Tokens that mark a product as a spare part when one of its normalised
	 * merchant categories contains one of them (GOU-2233). Read from
	 * {@code _default.yml}, for products without vertical.
	 */
	@JsonMerge
	private Set<String> sparePartCategoryMarkers = new HashSet<String>();

	/**
	 * Tokens that mark a product as an accessory when one of its normalised
	 * merchant categories contains one of them (GOU-2233). A spare part marker
	 * wins over an accessory marker.
	 */
	@JsonMerge
	private Set<String> accessoryCategoryMarkers = new HashSet<String>();

	/**
	 * Fragments removed from each normalised merchant category before the nature
	 * markers are searched (GOU-2233), e.g. {@code ET ACCESSOIRES} in
	 * {@code PACK TV LED ET ACCESSOIRES}.
	 */
	@JsonMerge
	private Set<String> natureNeutralCategoryFragments = new HashSet<String>();

	/**
	 * Fragments removed from the category of an offer, on top of the
	 * {@code natureNeutralCategoryFragments}, before the nature markers are searched
	 * ({@link #offerCategoryNature(String)}, GOU-4682), e.g. {@code & ACCESSOIRES} in
	 * {@code SMARTPHONES | TELEPHONES PORTABLES & ACCESSOIRES}. They leave the nature
	 * of the products unchanged.
	 */
	@JsonMerge
	private Set<String> offerNeutralCategoryFragments = new HashSet<String>();

	/**
	 * Minimum share (0 to 1) of a product's distinct normalised merchant
	 * categories that must carry a nature marker for the nature to be set
	 * (GOU-2233, measure 7 of GOU-2226). 0 means one marked category is enough; the value of _default.yml is 0.5.
	 */
	private double natureMinMarkedCategoryShare = 0d;

	/**
	 * Resolves the vertical of a product by a vote between its datasources
	 * instead of "first matching category, single excluding token veto"
	 * (GOU-2256). Read from {@code _default.yml} only; false keeps the
	 * historical rule. See {@code VerticalsConfigService#getVerticalForCategories}.
	 */
	private boolean categoryVoteEnabled = false;

	/**
	 * The nightly batch of the vertical also loads the products without vertical holding one of its
	 * {@code matchingCategories}, and lets its classification decide (GOU-3675): a category added to the vertical
	 * then reaches the stock indexed before, which only gets partial offer updates. {@code true} in
	 * {@code _default.yml}; a vertical can turn it off. A hidden vertical ({@code enabled: false}) always loads
	 * them (GOU-3413).
	 */
	private boolean batchUnclassifiedStock = false;

	/**
	 * The aggregation takes the {@code modelIdentifier} of the attached EPREL record as model of a product without
	 * model even when the storage rules reject it as too short, spec-like or numeric ({@code C69},
	 * {@code CONSTRUCTION 3 5G}, {@code 02428}), see {@code Product#adoptEprelRecordModel} (GOU-4248). {@code false}
	 * in {@code _default.yml}: the model rules of {@code main} before GOU-4248.
	 */
	private boolean eprelRecordModelAsIs = false;

	/**
	 * The aggregation writes the laptop family that {@code ModelFamilyResolver} reads in the brand and offer titles
	 * ({@code ThinkPad T14 Gen 3}) as model of a product left without model by the model rules, see
	 * {@code Product#adoptModelFamily} (GOU-4688). A family never replaces a model and gives way to one at the next
	 * aggregation. {@code false} in {@code _default.yml}.
	 */
	private boolean modelFamilyAsModelFallback = false;

	/**
	 * Brands that publish no model reference: whatever the source, their model is a fragment of a title
	 * ({@code COURS/16}, read in "8 Cours/16 Threads") or of a merchant field. The aggregation gives their products no
	 * model, except the one of the EPREL record and the laptop family (GOU-5187). Compared case insensitively with the
	 * elected brand, after aliases. Empty in {@code _default.yml}.
	 */
	private Set<String> brandsWithoutModelReference = new HashSet<>();

	/**
	 * The set of datasourcenames that will be excluded in generation of categories
	 * matching
	 */
	@JsonMerge
	private Set<String> generationExcludedFromCategoriesMatching = new HashSet<String>();

	/**
	 * The set of attributes names that will be excluded in generation of attributes
	 * suggestion
	 */

	@JsonMerge
	private Set<String> generationExcludedFromAttributesMatching = new HashSet<String>();

	/**
	 * The categories that MUST NOT BE PRESENT to associate to this vertical
	 */
//	private Set<String> unmatchingCategories = new HashSet<>();

	/**
	 * The attributes that must be present. If not, the product will have excluded
	 * set to true
	 */
	@JsonMerge
	private Set<String> requiredAttributes = new HashSet<String>();

	/**
	 * if true, regenerates the product titles and meta (display, card, page title, SEO name) even if
	 * already generated. The URL slug is never regenerated by this flag: it is frozen once generated
	 * and only changes with the product vertical (GOU-1708).
	 */
	private boolean forceNameGeneration = false;

	@JsonMerge
	/**
	 * Brand alias mappings (eg : LG ELECTRONICS : LG)
	 */
	private Map<String, String> brandsAlias = new HashMap<>();

	/**
	 * The brands that must be removes (eg. NON COMMUNIQUE)
	 */
	private Set<String> brandsExclusion = new HashSet<String>();

	/**
	 * The order of this vertical, for restitution
	 */

	private Integer order = Integer.MAX_VALUE;

	/**
	 * Average daily usage for the vertical, in hours, used for cost estimations.
	 */
	private Double averageHoursPerDay;

	/**
	 * Average electricity cost per kilowatt-hour, in euros, shared via the default configuration. It is the price of the
	 * French market, at which {@code USAGE_COST_YEAR} is indexed.
	 */
	private Double averageKwhCost;

	/**
	 * Average electricity cost per kilowatt-hour on the other markets, shared via the default configuration
	 * (ADR 0025, GOU-5238). Read with {@link #kwhCost(Market)}.
	 */
	private Map<Market, Double> averageKwhCostByMarket = new EnumMap<>(Market.class);

	/**
	 * Markets of the ImpactScore cohort, shared via the default configuration (ADR 0025, section 9): a product offered
	 * on one of them is scored and ranked, once for every edition. Read with {@link ImpactScoreConfig#isInCohort}.
	 */
	private Set<Market> impactScoreCohortMarkets = EnumSet.of(Market.FR);

	/**
	 * The attribute key holding the power consumption in Watts during usage.
	 */
	private String usagePowerAttribute;

	/**
	 * The attribute key holding the power consumption in Watts during standby.
	 */
	private String standbyPowerAttribute;

	/**
	 * The I18n URL Mappings. Think SEO !
	 */
	@JsonMerge
	private SiteNaming namings = new SiteNaming();

	/**
	 * The behavior of resource aggregation
	 */
	@JsonMerge
	private ResourcesAggregationConfig resourcesConfig = new ResourcesAggregationConfig();

	/**
	 * Configuration relativ to attributes aggregation
	 */
	@JsonMerge
	private AttributesConfig attributesConfig = new AttributesConfig();

	/**
	 * Attribute names that represent descriptions for products.
	 */
	@JsonMerge
	private Set<String> descriptionAttributes = new HashSet<>();

	/**
	 * Preferred aggregation parameters for attributes and impact scores. The map is
	 * indexed by the document mapping (e.g. {@code attributes.indexed.WEIGHT}) used
	 * by Elasticsearch so the same configuration can be reused across attributes
	 * and scores exposed by the API.
	 */
	@JsonMerge
	private Map<String, AggregationConfiguration> aggregationConfiguration = new HashMap<>();

	/**
	 * Keys identifying the scores that are eligible to participate to the impact
	 * score construction. Titles and descriptions were previously embedded here but
	 * are now resolved elsewhere to keep the configuration lightweight and focused
	 * on selectable criteria identifiers.
	 */
	@JsonMerge
	private List<String> availableImpactScoreCriterias = new ArrayList<>();

	/**
	 * Keys identifying composite scores that are computed by the scoring pipeline
	 * and do not have a backing attribute definition.
	 */
	@JsonMerge
	private List<String> compositeScores = new ArrayList<>();

	/**
	 * Configuration relativ to ecoscore computation. Key / values are : scoreName
	 * -> Ponderation (0.1 = 10%) NOTE : No json merge, since default score has to
	 * be fully described if overrided
	 */
	private ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();

	/**
	 * Switch of the factual product summary (SEO lot I.8, GOU-2802), off by default. The templates are in
	 * {@code i18n.<lang>.factualSummary}.
	 */
	@JsonMerge
	private FactualSummaryConfig factualSummary = new FactualSummaryConfig();

	/**
	 * Switch of the canonical to the master page for the duplicate pages of the vertical (SEO lot I.7, GOU-2733), off
	 * by default. See {@code ProductDuplicateGroups}.
	 */
	@JsonMerge
	private MasterCanonicalConfig masterCanonical = new MasterCanonicalConfig();

	/**
	 * Same product rule of the vertical (ADR 0027): label values compared, and switch of its readers, off by default.
	 * See {@code SameProductGroups}.
	 */
	@JsonMerge
	private SameProductConfig sameProduct = new SameProductConfig();

	/**
	 * Variants of one model (ADR 0031): switches of the readers, off by default, and vocabulary of the titles. See
	 * {@code VariantLines}.
	 */
	@JsonMerge
	private VariantsConfig variants = new VariantsConfig();

	/**
	 * Thresholds of the aberrant offers (facade, high and low prices) dropped from the prices of a product of the
	 * vertical (GOU-4683), set in {@code _default.yml}. Every step is off by default.
	 */
	@JsonMerge
	private PriceOutliersConfig priceOutliers = new PriceOutliersConfig();

	////////////////////
	// The subsets for this vertical
	////////////////////

	/**
	 * The vertical custom subsets
	 */
	@JsonMerge
	private List<VerticalSubset> subsets = new ArrayList<VerticalSubset>();

	/**
	 * Search-intent landing pages derived from this vertical.
	 */
	@JsonMerge
	private List<VerticalSubCategory> subCategories = new ArrayList<>();

	/**
	 * Groups of the "Refine your choice" column, in display order (GOU-5126). A vertical that declares the list
	 * replaces the one of _default.yml.
	 */
	private List<RefineGroup> refineGroups = new ArrayList<>();

	/**
	 * Attribute keys of the filters shown folded under {@link #refineGroups}, in display order; the other filters of
	 * the vertical go under "Other filters". {@code BRAND} is the brand.
	 */
	private List<String> refineFilters = new ArrayList<>();

	/**
	 * Localised end of the category banner sentence, naming criteria shown in the category: "le prix, la
	 * consommation et l'Impact Score".
	 */
	private Localisable<String, String> comparisonCriteria = new Localisable<>();

	/**
	 * Buying guides of each edition, discovered in the classpath guides/{vertical-id}/ files. Not a YAML field.
	 */
	private final Map<Edition, List<BuyingGuide>> guides = new EnumMap<>(Edition.class);

	/**
	 * The nudge tool configuration displayed to guide user selection.
	 */
	@JsonMerge
	private NudgeToolConfig nudgeToolConfig = new NudgeToolConfig();

//
//	/**
//	 * Configuration relativ to ratings aggregation
//	 */
//	@JsonMerge
//	private RatingsConfig ratingsConfig = new RatingsConfig();

	/**
	 * The behavior of barcode generation
	 */
	@JsonMerge
	private BarcodeAggregationProperties barcodeConfig = new BarcodeAggregationProperties();

	/**
	 * The recommandations configuration
	 */
	private RecommandationsConfig recommandationsConfig = new RecommandationsConfig();

	/**
	 * The behaviour of descriptions aggregation
	 */
	private DescriptionsAggregationConfig descriptionsAggregationConfig = new DescriptionsAggregationConfig();

	/**
	 * The product scoring configuration
	 */
	@NotNull
	private ScoringAggregationConfig scoringAggregationConfig;

	/**
	 * The feature groups, to order / render attributes
	 */
	private List<FeatureGroup> featureGroups = new ArrayList<>();

	// A local cache for token names
	private Set<String> cacheTokenNames;

	/**
	 * List of domains/urls to restrict results on.
	 */
	@JsonMerge
	private List<String> injectSitesResults = new ArrayList<>();

	public List<String> getInjectSitesResults() {
		return injectSitesResults;
	}

	public void setInjectSitesResults(List<String> injectSitesResults) {
		this.injectSitesResults = injectSitesResults;
	}

	@Override
	public String toString() {
		return "config:" + id;
	}

	@Override
	public int hashCode() {
		return id.hashCode();
	}

	@Override
	public boolean equals(Object obj) {
		return id.equals(((VerticalConfig) obj).id);
	}

	/**
	 * Texts of the vertical in one language, without fallback to another language (ADR 0025, D13): a language the
	 * YAML does not define ({@code de} before its translation) gives {@code null}, never the French or English texts.
	 *
	 * @param lang language code ({@code fr}, {@code en}, {@code de})
	 * @return the texts of that language, or {@code null} when the vertical has none
	 */
	public ProductI18nElements i18n(String lang) {
		return lang == null ? null : i18n.get(lang);
	}

	/**
	 * Tell whether the pages of the vertical exist in an edition (ADR 0025, section 5): its URL, title and description
	 * are written in the edition's language.
	 *
	 * @param edition edition of the site
	 * @return {@code true} when the category page is translated
	 */
	public boolean isTranslatedIn(Edition edition) {
		ProductI18nElements texts = edition.localise(i18n);
		return texts != null && Stream.of(texts.getVerticalHomeUrl(), texts.getVerticalHomeTitle(),
				texts.getVerticalMetaTitle(), texts.getVerticalMetaDescription()).noneMatch(StringUtils::isBlank);
	}

	/**
	 * Groups VerticalSubset objects into a LinkedHashMap, where the key is the
	 * group name and the value is the list of VerticalSubset objects for that
	 * group. The order of the keys in the map matches the order of appearance of
	 * the group values in the input list.
	 *
	 * @param subsets The input list of VerticalSubset objects to group.
	 * @return A LinkedHashMap where the key is the group name and the value is the
	 *         list of VerticalSubset objects.
	 */
	public LinkedHashMap<String, List<VerticalSubset>> getSubsetGroups() {
		// Use LinkedHashMap to preserve the order of appearance of groups
		return subsets.stream().collect(Collectors.groupingBy(VerticalSubset::getGroup, LinkedHashMap::new, // Ensures
																											// order of
																											// keys
																											// matches
																											// order of
																											// appearance
				Collectors.toList()));
	}

	/**
	 * Compute the token names, used to do a product.offernames matching categories
	 *
	 * @param additionalNames
	 * @return
	 */
	public Set<String> getTokenNames(Collection<String> additionalNames) {

		if (null == cacheTokenNames) {

			Set<String> verticalNames = new HashSet<String>();
			verticalNames.add(getId());
			verticalNames.addAll(additionalNames);

			getI18n().entrySet().forEach(e -> {
				// verticalNames.add(e.getValue().getH1Title().getPrefix().toLowerCase());
				verticalNames.add(e.getValue().getVerticalHomeUrl());
				// verticalNames.add(e.getValue().getUrl().getPrefix());

			});

			// Adding singular derivativs, removing -
			Set<String> derivativs = new HashSet<String>();
			verticalNames.forEach(e -> {
				String derivativ = e.replace("-", " ");
				derivativs.add(derivativ);

				if (derivativ.endsWith("s")) {
					derivativ = derivativ.substring(0, derivativ.length() - 1);
				}
				derivativs.add(derivativ);

				// If composed word (laves linges"
				derivativ = derivativ.replace("s ", " ");
				derivativs.add(derivativ);

			});

			verticalNames.addAll(derivativs);
			cacheTokenNames = verticalNames;
		}
		return cacheTokenNames;
	}

	/**
	 * Return the participation in percentage of a score in the ecoscore
	 *
	 * @param scoreName
	 * @return
	 */
	public Integer ecoscorePercentOf(String scoreName) {

		Double ponderation = impactScoreConfig.activeCriteriasPonderation().get(scoreName);
		if (null == ponderation) {
			return -1;
		} else {
			return (int) Math.round(ponderation * 100);
		}
	}

	/**
	 * Return the participation in points of the score
	 *
	 * @param scoreName
	 * @return
	 */
	public Double ecoscoreParticipationPointsOf20(String scoreName, Double relValue) {

		return ecoscoreParticipationMaxPointsOf20(scoreName) * relValue / StandardiserService.DEFAULT_MAX_RATING;
	}

	/**
	 * Return the max participation points of the score
	 *
	 * @param scoreName
	 * @return
	 */
	public Double ecoscoreParticipationMaxPointsOf20(String scoreName) {
		return Double.valueOf(ecoscorePercentOf(scoreName)) / 5;
	}

	/**
	 * Collects the identifiers of composite scores that aggregate at least one
	 * attribute marked as a score. Aggregations are derived from
	 * {@link AttributeConfig#getParticipateInScores()} and returned as a distinct
	 * set to avoid duplicates when multiple attributes contribute to the same
	 * aggregate.
	 *
	 * @return distinct aggregate score identifiers, or an empty set when no score
	 *         attributes are configured
	 */
	public Set<String> getAggregatedScores() {
		if (attributesConfig == null || attributesConfig.getConfigs() == null) {
			return Set.of();
		}

		return attributesConfig.getConfigs().stream().filter(AttributeConfig::isAsScore)
				.map(AttributeConfig::getParticipateInScores).filter(Objects::nonNull).flatMap(Collection::stream)
				.filter(Objects::nonNull).filter(s -> !s.isBlank()).sorted()
				.collect(Collectors.toCollection(LinkedHashSet::new));
	}

	/**
	 *
	 * @return the specific attributes config for this vertical
	 */
	public List<AttributeConfig> verticalFilters() {

		return getVerticalFilters().stream()

				.map(e -> getAttributesConfig().getAttributeConfigByKey(e)).filter(Objects::nonNull)
				.collect(Collectors.toList());

	}

	/**
	 *
	 * @return all attributes filters (eco & technical)
	 */
	public List<String> getVerticalFilters() {
		List<String> filters = new ArrayList<String>();

		if (null != ecoFilters) {
			filters.addAll(ecoFilters);
		}

		if (null != technicalFilters) {
			filters.addAll(technicalFilters);
		}
		if (null != moneyFilters) {
			filters.addAll(moneyFilters);
		}
		filters.addAll(globalTechnicalFilters);
		return filters;

	}

	/**
	 *
	 * @return the sum of the coefficient applyed to this ecoscore
	 */
	public Double getEcoscoreCriteriasSum() {
		return impactScoreConfig.activeCriteriasPonderation().values().stream().mapToDouble(Double::doubleValue).sum();
	}

	public String topProductsEndPoint() {
		return UrlConstants.API_TOP_PRODUCTS;
	}

	public String getRecommandationFilterFor(final String id) {

		for (final RecommandationCriteria rc : recommandationsConfig.getRecommandations()) {
			for (final RecommandationChoice rf : rc.getChoices()) {
				if (rf.name().equals(id)) {
					return rf.queryFragment();
				}
			}
		}

		return "";
	}

	/**
	 * Ui Helper : return the ecoscore composing score, allowing filtering on
	 * provided (existing) score
	 *
	 * @param existing
	 * @return
	 */
	public List<Score> ecoScoreDetails(Collection<Score> existing) {

		List<Score> ret = new ArrayList<Score>();

		impactScoreConfig.activeCriteriasPonderation().keySet().forEach(ecoConfig -> {
			existing.forEach(exisiting -> {
				if (exisiting.getName().equals(ecoConfig)) {
					ret.add(exisiting);
				}
			});
		});
		return ret;
	}

	public FeatureGroup getOrCreateByIceCatCategoryFeatureGroup(int categoryFeatureGroupId) {

		Optional<FeatureGroup> existing = featureGroups.stream()
				.filter(e -> e.getIcecatCategoryFeatureGroupId() == categoryFeatureGroupId).findFirst();
		if (existing.isPresent()) {
			return existing.get();
		} else {
			FeatureGroup fg = new FeatureGroup(categoryFeatureGroupId);
			featureGroups.add(fg);
			return fg;
		}
	}

	//////////////////////////////////////
	// Getters / Setters
	//////////////////////////////////////

	public String getId() {
		return id;
	}

	public void setId(final String id) {
		this.id = id;
	}

	public SiteNaming getNamings() {
		return namings;
	}

	public void setNamings(final SiteNaming urls) {
		namings = urls;
	}

	public ResourcesAggregationConfig getResourcesConfig() {
		return resourcesConfig;
	}

	public void setResourcesConfig(ResourcesAggregationConfig resourcesConfig) {
		this.resourcesConfig = resourcesConfig;
	}

	public AttributesConfig getAttributesConfig() {
		return attributesConfig;
	}

	public void setAttributesConfig(AttributesConfig attributesConfig) {
		this.attributesConfig = attributesConfig;
	}

	public Set<String> getDescriptionAttributes() {
		return descriptionAttributes;
	}

	public void setDescriptionAttributes(final Set<String> descriptionAttributes) {
		this.descriptionAttributes = descriptionAttributes;
	}

	public Map<String, AggregationConfiguration> getAggregationConfiguration() {
		return aggregationConfiguration;
	}

	public void setAggregationConfiguration(Map<String, AggregationConfiguration> aggregationConfiguration) {
		this.aggregationConfiguration = aggregationConfiguration;
	}

	public AggregationConfiguration getAggregationConfigurationFor(String key) {
		if (aggregationConfiguration == null || aggregationConfiguration.isEmpty() || key == null) {
			return null;
		}
		String normalizedKey = key.trim();
		if (normalizedKey.isEmpty()) {
			return null;
		}
		AggregationConfiguration directMatch = aggregationConfiguration.get(normalizedKey);
		if (directMatch != null) {
			return directMatch;
		}
		for (Entry<String, AggregationConfiguration> entry : aggregationConfiguration.entrySet()) {
			if (entry.getKey() == null) {
				continue;
			}
			if (normalizedKey.equals(entry.getKey().trim())) {
				return entry.getValue();
			}
		}
		return null;
	}

//
//	public RatingsConfig getRatingsConfig() {
//		return ratingsConfig;
//	}
//
//
//	public void setRatingsConfig(RatingsConfig ratingsConfig) {
//		this.ratingsConfig = ratingsConfig;
//	}

	public BarcodeAggregationProperties getBarcodeConfig() {
		return barcodeConfig;
	}

	public void setBarcodeConfig(BarcodeAggregationProperties barcodeConfig) {
		this.barcodeConfig = barcodeConfig;
	}

	public RecommandationsConfig getRecommandationsConfig() {
		return recommandationsConfig;
	}

	public void setRecommandationsConfig(RecommandationsConfig recommandationsConfig) {
		this.recommandationsConfig = recommandationsConfig;
	}

	public DescriptionsAggregationConfig getDescriptionsAggregationConfig() {
		return descriptionsAggregationConfig;
	}

	public void setDescriptionsAggregationConfig(DescriptionsAggregationConfig descriptionsAggregationConfig) {
		this.descriptionsAggregationConfig = descriptionsAggregationConfig;
	}

	public ScoringAggregationConfig getScoringAggregationConfig() {
		return scoringAggregationConfig;
	}

	public void setScoringAggregationConfig(ScoringAggregationConfig scoringAggregationConfig) {
		this.scoringAggregationConfig = scoringAggregationConfig;
	}

	public Map<String, Set<String>> getMatchingCategories() {
		return matchingCategories;
	}

	public void setMatchingCategories(Map<String, Set<String>> matchingCategories) {
		this.matchingCategories = matchingCategories;
	}

//	public Set<String> getUnmatchingCategories() {
//		return unmatchingCategories;
//	}
//
//	public void setUnmatchingCategories(Set<String> unmatchingCategories) {
//		this.unmatchingCategories = unmatchingCategories;
//	}

	public Integer getGoogleTaxonomyId() {
		return googleTaxonomyId;
	}

	public ImpactScoreConfig getImpactScoreConfig() {
		return impactScoreConfig;
	}

	public void setImpactScoreConfig(ImpactScoreConfig impactScoreConfig) {
		this.impactScoreConfig = impactScoreConfig;
	}

	public FactualSummaryConfig getFactualSummary() {
		return factualSummary;
	}

	public void setFactualSummary(FactualSummaryConfig factualSummary) {
		this.factualSummary = factualSummary;
	}

	public MasterCanonicalConfig getMasterCanonical() {
		return masterCanonical;
	}

	public void setMasterCanonical(MasterCanonicalConfig masterCanonical) {
		this.masterCanonical = masterCanonical;
	}

	public VariantsConfig getVariants() {
		return variants;
	}

	public void setVariants(VariantsConfig variants) {
		this.variants = variants == null ? new VariantsConfig() : variants;
	}

	public SameProductConfig getSameProduct() {
		return sameProduct;
	}

	public void setSameProduct(SameProductConfig sameProduct) {
		this.sameProduct = sameProduct;
	}

	public PriceOutliersConfig getPriceOutliers() {
		return priceOutliers;
	}

	public void setPriceOutliers(PriceOutliersConfig priceOutliers) {
		this.priceOutliers = priceOutliers;
	}



	public void setGoogleTaxonomyId(Integer taxonomyId) {
		this.googleTaxonomyId = taxonomyId;
	}

	public Double getAverageHoursPerDay() {
		return averageHoursPerDay;
	}

	public void setAverageHoursPerDay(Double averageHoursPerDay) {
		this.averageHoursPerDay = averageHoursPerDay;
	}

	public Double getAverageKwhCost() {
		return averageKwhCost;
	}

	public void setAverageKwhCost(Double averageKwhCost) {
		this.averageKwhCost = averageKwhCost;
	}

	public Map<Market, Double> getAverageKwhCostByMarket() {
		return averageKwhCostByMarket;
	}

	public void setAverageKwhCostByMarket(Map<Market, Double> averageKwhCostByMarket) {
		this.averageKwhCostByMarket = averageKwhCostByMarket;
	}

	public Set<Market> getImpactScoreCohortMarkets() {
		return impactScoreCohortMarkets;
	}

	public void setImpactScoreCohortMarkets(Set<Market> impactScoreCohortMarkets) {
		this.impactScoreCohortMarkets = impactScoreCohortMarkets;
	}

	/**
	 * @param market market of the edition
	 * @return the price of a kilowatt-hour on this market, {@code null} when it has none: the price of another market
	 *         is never used instead
	 */
	public Double kwhCost(Market market) {
		Double cost = market == Market.FR ? averageKwhCost
				: averageKwhCostByMarket == null ? null : averageKwhCostByMarket.get(market);
		return cost != null && Double.isFinite(cost) && cost > 0 ? cost : null;
	}

	/**
	 * Factor from an indexed usage cost, computed at the French price, to the cost on a market: the cost is
	 * proportional to the price of the kilowatt-hour.
	 *
	 * @param market market of the edition
	 * @return 1 for France, {@code null} when a price is missing: the cost is then unknown on this market
	 */
	public Double usageCostFactor(Market market) {
		if (market == Market.FR) {
			return 1.0;
		}
		Double indexed = kwhCost(Market.FR);
		Double local = kwhCost(market);
		return indexed == null || local == null ? null : local / indexed;
	}

	public String getUsagePowerAttribute() {
		return usagePowerAttribute;
	}

	public void setUsagePowerAttribute(String usagePowerAttribute) {
		this.usagePowerAttribute = usagePowerAttribute;
	}

	public String getStandbyPowerAttribute() {
		return standbyPowerAttribute;
	}

	public void setStandbyPowerAttribute(String standbyPowerAttribute) {
		this.standbyPowerAttribute = standbyPowerAttribute;
	}

	public Map<String, ProductI18nElements> getI18n() {
		return i18n;
	}

	public void setI18n(Map<String, ProductI18nElements> texts) {
		this.i18n = texts;
	}

//
//	public GenAiConfig getGenAiConfig() {
//		return genAiConfig;
//	}
//
//
//
//	public void setGenAiConfig(GenAiConfig genAiConfig) {
//		this.genAiConfig = genAiConfig;
//	}

	public List<FeatureGroup> getFeatureGroups() {
		return featureGroups;
	}

	public void setFeatureGroups(List<FeatureGroup> featureGroups) {
		this.featureGroups = featureGroups;
	}

	public Integer getIcecatTaxonomyId() {
		return icecatTaxonomyId;
	}

	public void setIcecatTaxonomyId(Integer icecatTaxonomyId) {
		this.icecatTaxonomyId = icecatTaxonomyId;
	}

	public boolean isIcecatCategoryRequired() {
		return icecatCategoryRequired;
	}

	public void setIcecatCategoryRequired(boolean icecatCategoryRequired) {
		this.icecatCategoryRequired = icecatCategoryRequired;
	}

	public boolean isUnclassifiedProductsOnly() {
		return unclassifiedProductsOnly;
	}

	public void setUnclassifiedProductsOnly(boolean unclassifiedProductsOnly) {
		this.unclassifiedProductsOnly = unclassifiedProductsOnly;
	}

	public List<Integer> getMatchingIcecatCategoryIds() {
		return matchingIcecatCategoryIds;
	}

	public void setMatchingIcecatCategoryIds(List<Integer> matchingIcecatCategoryIds) {
		this.matchingIcecatCategoryIds = matchingIcecatCategoryIds;
	}

	public Boolean getEprelRequired() {
		return eprelRequired;
	}

	public void setEprelRequired(Boolean eprelRequired) {
		this.eprelRequired = eprelRequired;
	}

	public List<String> getBundleExclusionTerms() {
		return bundleExclusionTerms;
	}

	public void setBundleExclusionTerms(List<String> bundleExclusionTerms) {
		this.bundleExclusionTerms = bundleExclusionTerms == null ? new ArrayList<>() : bundleExclusionTerms;
	}

	public Boolean getLowCoverageExclusion() {
		return lowCoverageExclusion;
	}

	public void setLowCoverageExclusion(Boolean lowCoverageExclusion) {
		this.lowCoverageExclusion = lowCoverageExclusion;
	}

	public List<String> getGlobalTechnicalFilters() {
		return globalTechnicalFilters;
	}

	public void setGlobalTechnicalFilters(List<String> globalTechnicalFilters) {
		this.globalTechnicalFilters = globalTechnicalFilters;
	}

	public List<String> getEcoFilters() {
		return ecoFilters;
	}

	public void setEcoFilters(List<String> ecoFilters) {
		this.ecoFilters = ecoFilters;
	}

	public List<String> getCommonAttributes() {
		return commonAttributes;
	}

	public void setCommonAttributes(List<String> commonAttributes) {
		this.commonAttributes = commonAttributes;
	}

	public List<String> getTechnicalFilters() {
		return technicalFilters;
	}

	public void setTechnicalFilters(List<String> technicalFilters) {
		this.technicalFilters = technicalFilters;
	}

	public List<String> getMoneyFilters() {
		return moneyFilters;
	}

	public void setMoneyFilters(List<String> moneyFilters) {
		this.moneyFilters = moneyFilters;
	}

	public List<String> getPopularAttributes() {
		return popularAttributes;
	}

	public void setPopularAttributes(List<String> popularAttributes) {
		this.popularAttributes = popularAttributes;
	}

	public boolean isEnabled() {
		return enabled;
	}

	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	public boolean isPopular() {
		return popular;
	}

	public void setPopular(boolean popular) {
		this.popular = popular;
	}

	public Set<String> getRequiredAttributes() {
		return requiredAttributes;
	}

	public void setRequiredAttributes(Set<String> requiredAttributes) {
		this.requiredAttributes = requiredAttributes;
	}

	public Map<String, String> getBrandsAlias() {
		return brandsAlias;
	}

	public void setBrandsAlias(Map<String, String> brandsAlias) {
		if (brandsAlias == null) {
			this.brandsAlias = new HashMap<>();
		} else {
			this.brandsAlias = brandsAlias.entrySet().stream().collect(
					Collectors.toMap(e -> e.getKey().toUpperCase(), Entry::getValue, (v1, v2) -> v2, HashMap::new));
		}
	}

	public Set<String> getBrandsExclusion() {
		return brandsExclusion;
	}

	public void setBrandsExclusion(Set<String> brandsExclusion) {
		this.brandsExclusion = brandsExclusion;
	}

	public boolean isForceNameGeneration() {
		return forceNameGeneration;
	}

	public void setForceNameGeneration(boolean forceUrlNameGeneration) {
		this.forceNameGeneration = forceUrlNameGeneration;
	}

	public Set<String> getGenerationExcludedFromCategoriesMatching() {
		return generationExcludedFromCategoriesMatching;
	}

	public void setGenerationExcludedFromCategoriesMatching(Set<String> excludedFromCategoriesMatching) {
		this.generationExcludedFromCategoriesMatching = excludedFromCategoriesMatching;
	}

	public Set<String> getExcludingTokensFromCategoriesMatching() {
		return excludingTokensFromCategoriesMatching;
	}

	public void setExcludingTokensFromCategoriesMatching(Set<String> excludingTokens) {
		this.excludingTokensFromCategoriesMatching = excludingTokens;
	}

	public Set<String> getExcludingPatternsFromTitles() {
		return excludingPatternsFromTitles;
	}

	public void setExcludingPatternsFromTitles(Set<String> excludingPatternsFromTitles) {
		this.excludingPatternsFromTitles = excludingPatternsFromTitles;
	}

	public Set<String> getKeepingPatternsFromTitles() {
		return keepingPatternsFromTitles;
	}

	public void setKeepingPatternsFromTitles(Set<String> keepingPatternsFromTitles) {
		this.keepingPatternsFromTitles = keepingPatternsFromTitles;
	}

	public Set<String> getSparePartCategoryMarkers() {
		return sparePartCategoryMarkers;
	}

	public void setSparePartCategoryMarkers(Set<String> sparePartCategoryMarkers) {
		this.sparePartCategoryMarkers = sparePartCategoryMarkers;
	}

	public Set<String> getAccessoryCategoryMarkers() {
		return accessoryCategoryMarkers;
	}

	public void setAccessoryCategoryMarkers(Set<String> accessoryCategoryMarkers) {
		this.accessoryCategoryMarkers = accessoryCategoryMarkers;
	}

	public Set<String> getNatureNeutralCategoryFragments() {
		return natureNeutralCategoryFragments;
	}

	public void setNatureNeutralCategoryFragments(Set<String> natureNeutralCategoryFragments) {
		this.natureNeutralCategoryFragments = natureNeutralCategoryFragments;
	}

	public Set<String> getOfferNeutralCategoryFragments() {
		return offerNeutralCategoryFragments;
	}

	public void setOfferNeutralCategoryFragments(Set<String> offerNeutralCategoryFragments) {
		this.offerNeutralCategoryFragments = offerNeutralCategoryFragments;
	}

	/**
	 * Reads the nature marker of one merchant category (GOU-2233): the category is
	 * normalised ({@link IdHelper#getCategoryName(String)}), the
	 * {@code natureNeutralCategoryFragments} are removed from it, then the remainder
	 * is searched for the {@code sparePartCategoryMarkers} and
	 * {@code accessoryCategoryMarkers}, as substrings. A spare part marker wins.
	 *
	 * @param category the merchant category, raw or normalised, may be null
	 * @return {@link ProductNature#SPARE_PART}, {@link ProductNature#ACCESSORY}, or
	 *         null when the category carries no marker
	 */
	public ProductNature categoryNature(String category) {
		return categoryNature(category, natureNeutralCategoryFragments, null);
	}

	/**
	 * Same as {@link #categoryNature(String)} for the category of an offer, with the
	 * {@code offerNeutralCategoryFragments} removed as well (GOU-4682).
	 *
	 * @param category the category of the offer, raw or normalised, may be null
	 * @return {@link ProductNature#SPARE_PART}, {@link ProductNature#ACCESSORY}, or
	 *         null when the category carries no marker
	 */
	public ProductNature offerCategoryNature(String category) {
		return categoryNature(category, natureNeutralCategoryFragments, offerNeutralCategoryFragments);
	}

	private ProductNature categoryNature(String rawCategory, Set<String> neutral, Set<String> moreNeutral) {
		String category = IdHelper.getCategoryName(rawCategory);
		if (category == null) {
			return null;
		}
		List<String> fragments = new ArrayList<>();
		if (neutral != null) {
			fragments.addAll(neutral);
		}
		if (moreNeutral != null) {
			fragments.addAll(moreNeutral);
		}
		// Longest first, so that a fragment containing another one is removed whole
		fragments.sort(Comparator.comparingInt(String::length).reversed());
		for (String fragment : fragments) {
			if (fragment != null && !fragment.isBlank()) {
				category = category.replace(fragment, " ");
			}
		}
		if (containsAny(category, sparePartCategoryMarkers)) {
			return ProductNature.SPARE_PART;
		}
		return containsAny(category, accessoryCategoryMarkers) ? ProductNature.ACCESSORY : null;
	}

	private static boolean containsAny(String category, Set<String> markers) {
		if (markers == null) {
			return false;
		}
		for (String marker : markers) {
			if (marker != null && !marker.isBlank() && category.contains(marker)) {
				return true;
			}
		}
		return false;
	}

	public double getNatureMinMarkedCategoryShare() {
		return natureMinMarkedCategoryShare;
	}

	public void setNatureMinMarkedCategoryShare(double natureMinMarkedCategoryShare) {
		this.natureMinMarkedCategoryShare = natureMinMarkedCategoryShare;
	}

	public boolean isCategoryVoteEnabled() {
		return categoryVoteEnabled;
	}

	public void setCategoryVoteEnabled(boolean categoryVoteEnabled) {
		this.categoryVoteEnabled = categoryVoteEnabled;
	}

	public boolean isBatchUnclassifiedStock() {
		return batchUnclassifiedStock;
	}

	public void setBatchUnclassifiedStock(boolean batchUnclassifiedStock) {
		this.batchUnclassifiedStock = batchUnclassifiedStock;
	}

	public boolean isEprelRecordModelAsIs() {
		return eprelRecordModelAsIs;
	}

	public void setEprelRecordModelAsIs(boolean eprelRecordModelAsIs) {
		this.eprelRecordModelAsIs = eprelRecordModelAsIs;
	}

	public boolean isModelFamilyAsModelFallback() {
		return modelFamilyAsModelFallback;
	}

	public void setModelFamilyAsModelFallback(boolean modelFamilyAsModelFallback) {
		this.modelFamilyAsModelFallback = modelFamilyAsModelFallback;
	}

	public Set<String> getBrandsWithoutModelReference() {
		return brandsWithoutModelReference;
	}

	public void setBrandsWithoutModelReference(Set<String> brandsWithoutModelReference) {
		this.brandsWithoutModelReference = brandsWithoutModelReference == null ? new HashSet<>()
				: brandsWithoutModelReference;
	}

	/**
	 * Tells whether a brand is listed in {@link #getBrandsWithoutModelReference()}, whatever its case.
	 *
	 * @param brand elected brand of a product, may be {@code null}
	 * @return {@code true} when the brand publishes no model reference
	 */
	public boolean publishesNoModelReference(String brand) {
		return brand != null && brandsWithoutModelReference.stream().anyMatch(brand.strip()::equalsIgnoreCase);
	}

	public Set<String> getGenerationExcludedFromAttributesMatching() {
		return generationExcludedFromAttributesMatching;
	}

	public void setGenerationExcludedFromAttributesMatching(Set<String> generationExcludedFromAttributesMatching) {
		this.generationExcludedFromAttributesMatching = generationExcludedFromAttributesMatching;
	}

	public List<String> getAvailableImpactScoreCriterias() {
		return availableImpactScoreCriterias;
	}

	public void setAvailableImpactScoreCriterias(List<String> availableImpactScoreCriterias) {
		this.availableImpactScoreCriterias = availableImpactScoreCriterias;
	}

	public List<String> getCompositeScores() {
		return compositeScores;
	}

	public void setCompositeScores(List<String> compositeScores) {
		this.compositeScores = compositeScores;
	}

	public List<VerticalSubset> getSubsets() {
		return subsets;
	}

	public void setSubsets(List<VerticalSubset> subsets) {
		this.subsets = subsets;
	}

	/**
	 * Returns the search-intent landing pages derived from this vertical.
	 *
	 * @return configured sub-categories
	 */
	public List<VerticalSubCategory> getSubCategories() {
		return subCategories;
	}

	/**
	 * Defines the search-intent landing pages derived from this vertical.
	 *
	 * @param subCategories configured sub-categories
	 */
	public void setSubCategories(List<VerticalSubCategory> subCategories) {
		this.subCategories = subCategories;
	}

	public List<RefineGroup> getRefineGroups() {
		return refineGroups;
	}

	public void setRefineGroups(List<RefineGroup> refineGroups) {
		this.refineGroups = refineGroups;
	}

	public List<String> getRefineFilters() {
		return refineFilters;
	}

	public void setRefineFilters(List<String> refineFilters) {
		this.refineFilters = refineFilters;
	}

	public Localisable<String, String> getComparisonCriteria() {
		return comparisonCriteria;
	}

	public void setComparisonCriteria(Localisable<String, String> comparisonCriteria) {
		this.comparisonCriteria = comparisonCriteria;
	}

	/**
	 * Buying guides of an edition. A guide is written for one market: an edition never gets the guides of another one,
	 * even in the same language (ADR 0025, section 3).
	 *
	 * @param edition edition of the site
	 * @return its guides, empty when it has none
	 */
	public List<BuyingGuide> guides(Edition edition) {
		return Collections.unmodifiableList(guides.getOrDefault(edition, List.of()));
	}

	/**
	 * Add a buying guide to an edition. A slug it already has is ignored.
	 *
	 * @param edition edition the guide is written for
	 * @param guide   guide to list
	 */
	public void addGuide(Edition edition, BuyingGuide guide) {
		List<BuyingGuide> listed = guides.computeIfAbsent(edition, key -> new ArrayList<>());
		if (listed.stream().noneMatch(other -> other.slug().equals(guide.slug()))) {
			listed.add(guide);
		}
	}

	public List<EprelModelAliasTable> getEprelModelAliases() {
		return eprelModelAliases;
	}

	public void setEprelModelAliases(List<EprelModelAliasTable> eprelModelAliases) {
		this.eprelModelAliases = eprelModelAliases == null ? new ArrayList<>() : eprelModelAliases;
	}

	public NudgeToolConfig getNudgeToolConfig() {
		return nudgeToolConfig;
	}

	public void setNudgeToolConfig(NudgeToolConfig nudgeToolConfig) {
		this.nudgeToolConfig = nudgeToolConfig;
	}

	public Integer getOrder() {
		return order;
	}

	public void setOrder(Integer order) {
		this.order = order;
	}



	public String getVerticalImage() {
		return verticalImage;
	}

	public void setVerticalImage(String verticalImage) {
		this.verticalImage = verticalImage;
	}

	public String getMdiIcon() {
		return mdiIcon;
	}

	public void setMdiIcon(String mdiIcon) {
		this.mdiIcon = mdiIcon;
	}

	public Set<String> getCacheTokenNames() {
		return cacheTokenNames;
	}

	public void setCacheTokenNames(Set<String> cacheTokenNames) {
		this.cacheTokenNames = cacheTokenNames;
	}

	public TaxonomyReferentials getReferentials()
	{
		return referentials;
	}

	public void setReferentials(TaxonomyReferentials referentials)
	{
		this.referentials = referentials == null ? new TaxonomyReferentials() : referentials;
	}

	public List<String> getEprelGroupNames() {
		return eprelGroupNames;
	}

	public void setEprelGroupNames(List<String> eprelGroupNames) {
		if (eprelGroupNames == null) {
			this.eprelGroupNames = new ArrayList<>();
			return;
		}

		List<String> sanitizedNames = eprelGroupNames.stream().filter(Objects::nonNull).map(String::trim)
				.filter(name -> !name.isEmpty()).distinct().toList();

		this.eprelGroupNames = new ArrayList<>(sanitizedNames);
	}

	public List<String> getEprelExcludedApplianceTypes() {
		return eprelExcludedApplianceTypes;
	}

	public void setEprelExcludedApplianceTypes(List<String> eprelExcludedApplianceTypes) {
		this.eprelExcludedApplianceTypes = eprelExcludedApplianceTypes == null ? new ArrayList<>()
				: new ArrayList<>(eprelExcludedApplianceTypes.stream().filter(Objects::nonNull).map(String::trim)
						.filter(type -> !type.isEmpty()).distinct().toList());
	}

	public List<String> getEprelConfirmingCompartmentTypes() {
		return eprelConfirmingCompartmentTypes;
	}

	public void setEprelConfirmingCompartmentTypes(List<String> eprelConfirmingCompartmentTypes) {
		this.eprelConfirmingCompartmentTypes = eprelConfirmingCompartmentTypes == null ? new ArrayList<>()
				: new ArrayList<>(eprelConfirmingCompartmentTypes.stream().filter(Objects::nonNull).map(String::trim)
						.filter(type -> !type.isEmpty()).distinct().toList());
	}

	/**
	 * @deprecated Use {@link #getEprelGroupNames()} instead.
	 */
	@Deprecated
	public String getEprelGroupName() {
		return eprelGroupNames.isEmpty() ? null : eprelGroupNames.getFirst();
	}

	/**
	 * Accepts both legacy scalar EPREL group names and the new list-based format.
	 *
	 * @param eprelGroupName single EPREL category name
	 * @deprecated use {@link #setEprelGroupNames(List)}
	 */
	@Deprecated
	@com.fasterxml.jackson.annotation.JsonSetter("eprelGroupName")
	public void setEprelGroupName(String eprelGroupName) {
		setEprelGroupNames(eprelGroupName == null ? null : List.of(eprelGroupName));
	}

	@com.fasterxml.jackson.annotation.JsonSetter("eprelGroupNames")
	public void setEprelGroupNamesFromYaml(List<String> eprelGroupNames) {
		setEprelGroupNames(eprelGroupNames);
	}

	///////////////////////////////////////////////////////////////////////
	// Parsers Configuration
	///////////////////////////////////////////////////////////////////////

	/**
	 * Dedicated configuration section for specific parsers (weight, dimensions,
	 * etc.).
	 */
	@JsonMerge
	private ParsersConfig parsers = new ParsersConfig();

	public ParsersConfig getParsers() {
		return parsers;
	}

	public void setParsers(ParsersConfig parsers) {
		this.parsers = parsers;
	}

	public static class ParsersConfig {
		@JsonMerge
		private WeightParserConfig weight = new WeightParserConfig();

		@JsonMerge
		private WarrantyParserConfig warranty = new WarrantyParserConfig();

		/**
		 * Plausible range of a numeric attribute in this vertical, by attribute key, in the unit of the indexed
		 * value (cm for WIDTH, kg for WEIGHT, years for WARRANTY). A source outside it does not vote, and an
		 * elected value outside it is neither indexed (product page, ImpactScore) nor kept: it is logged.
		 */
		@JsonMerge
		private Map<String, NumericBoundsConfig> bounds = new HashMap<>();

		/**
		 * Attributes whose value is left out unless it is strictly above the value of another attribute, by attribute
		 * key: {@code POWER_CONSUMPTION_STANDBY_NETWORKD: POWER_CONSUMPTION_STANDBY}, since keeping the network up draws
		 * more than the standby (GOU-5744). Compared on the elected values; a value without the other is kept. The
		 * value left out is neither indexed (product page, ImpactScore) nor replaced.
		 */
		@JsonMerge
		private Map<String, String> ignoredUnlessAbove = new HashMap<>();

		public WeightParserConfig getWeight() {
			return weight;
		}

		public void setWeight(WeightParserConfig weight) {
			this.weight = weight;
		}

		public WarrantyParserConfig getWarranty() {
			return warranty;
		}

		public void setWarranty(WarrantyParserConfig warranty) {
			this.warranty = warranty;
		}

		public Map<String, NumericBoundsConfig> getBounds() {
			return bounds;
		}

		public void setBounds(Map<String, NumericBoundsConfig> bounds) {
			this.bounds = bounds == null ? new HashMap<>() : bounds;
		}

		public Map<String, String> getIgnoredUnlessAbove() {
			return ignoredUnlessAbove;
		}

		public void setIgnoredUnlessAbove(Map<String, String> ignoredUnlessAbove) {
			this.ignoredUnlessAbove = ignoredUnlessAbove == null ? new HashMap<>() : ignoredUnlessAbove;
		}

		/**
		 * @param attributeKey attribute key, e.g. "WIDTH"
		 * @return the plausible range of the attribute in this vertical, or {@code null} when none is configured
		 */
		public NumericBoundsConfig boundsFor(String attributeKey) {
			return attributeKey == null || bounds == null ? null : bounds.get(attributeKey);
		}
	}

	/**
	 * Plausible range of a numeric attribute, bounds included. A {@code null} bound is open.
	 */
	public static class NumericBoundsConfig {
		private Double min;
		private Double max;

		public NumericBoundsConfig() {
		}

		public NumericBoundsConfig(Double min, Double max) {
			this.min = min;
			this.max = max;
		}

		/**
		 * @param value value in the unit of the indexed attribute
		 * @return {@code true} when the value is inside the range
		 */
		public boolean contains(double value) {
			return (min == null || value >= min) && (max == null || value <= max);
		}

		public Double getMin() {
			return min;
		}

		public void setMin(Double min) {
			this.min = min;
		}

		public Double getMax() {
			return max;
		}

		public void setMax(Double max) {
			this.max = max;
		}

		@Override
		public String toString() {
			return "[" + min + ", " + max + "]";
		}
	}

	public static class WeightParserConfig {
		private Double minKg;
		private Double maxKg;

		public Double getMinKg() {
			return minKg;
		}

		public void setMinKg(Double minKg) {
			this.minKg = minKg;
		}

		public Double getMaxKg() {
			return maxKg;
		}

		public void setMaxKg(Double maxKg) {
			this.maxKg = maxKg;
		}
	}

	public static class WarrantyParserConfig {
		private Double minYears;
		private Double maxYears;

		/**
		 * When {@code true}, a warranty read from EPREL is the only source: the merchant values are ignored. Without
		 * a readable EPREL value, the longest warranty of the sources is kept, as when {@code false} (GOU-3097).
		 */
		private Boolean eprelOnlyWhenPresent;

		/**
		 * From this number of years, an EPREL warranty equal to the support, software update or spare part duration
		 * EPREL gives for the same product is left out: the supplier typed the support duration in the warranty field.
		 * The other sources stay. {@code null}: rule off (GOU-5122).
		 */
		private Double eprelIgnoredFromYearsWhenEqualToSupport;

		/**
		 * An EPREL warranty whose raw value is below this number is left out: the field is in months, and a value such
		 * as 6 may have been typed in months or in years. Compared with the value as EPREL gives it, not with the
		 * duration read from it. The other sources stay. {@code null}: rule off (GOU-5666).
		 */
		private Double eprelIgnoredBelowRawValue;

		/**
		 * Datasources whose warranty counts only when no other source gives a readable one (Icecat): they fill a
		 * missing warranty and never change the one of the other sources. {@code null} or empty: none (GOU-5747).
		 */
		private List<String> fallbackDatasources;

		/**
		 * A warranty of a {@link #fallbackDatasources} source above this number of years is left out: it is the
		 * warranty of one part, such as 10 years on a motor. {@code null}: no limit but the range (GOU-5747).
		 */
		private Double fallbackMaxYears;

		public Double getMinYears() {
			return minYears;
		}

		public void setMinYears(Double minYears) {
			this.minYears = minYears;
		}

		public Double getMaxYears() {
			return maxYears;
		}

		public void setMaxYears(Double maxYears) {
			this.maxYears = maxYears;
		}

		public Boolean getEprelOnlyWhenPresent() {
			return eprelOnlyWhenPresent;
		}

		public void setEprelOnlyWhenPresent(Boolean eprelOnlyWhenPresent) {
			this.eprelOnlyWhenPresent = eprelOnlyWhenPresent;
		}

		public Double getEprelIgnoredFromYearsWhenEqualToSupport() {
			return eprelIgnoredFromYearsWhenEqualToSupport;
		}

		public void setEprelIgnoredFromYearsWhenEqualToSupport(Double eprelIgnoredFromYearsWhenEqualToSupport) {
			this.eprelIgnoredFromYearsWhenEqualToSupport = eprelIgnoredFromYearsWhenEqualToSupport;
		}

		public Double getEprelIgnoredBelowRawValue() {
			return eprelIgnoredBelowRawValue;
		}

		public void setEprelIgnoredBelowRawValue(Double eprelIgnoredBelowRawValue) {
			this.eprelIgnoredBelowRawValue = eprelIgnoredBelowRawValue;
		}

		public List<String> getFallbackDatasources() {
			return fallbackDatasources;
		}

		public void setFallbackDatasources(List<String> fallbackDatasources) {
			this.fallbackDatasources = fallbackDatasources;
		}

		public Double getFallbackMaxYears() {
			return fallbackMaxYears;
		}

		public void setFallbackMaxYears(Double fallbackMaxYears) {
			this.fallbackMaxYears = fallbackMaxYears;
		}
	}
}
