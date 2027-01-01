package org.open4goods.api.services.completion;

import java.lang.reflect.Array;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.EprelMatchingProperties;
import org.open4goods.commons.services.AbstractCompletionService;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.EprelMatchMetrics;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.api.services.reference.ReferenceMatch;
import org.open4goods.api.services.reference.ReferenceMatchStatus;
import org.open4goods.api.services.reference.ReferenceMatcher;
import org.open4goods.commons.exceptions.AggregationSkipException;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.eprel.EprelModelAliasTable;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.eprel.OvenCavityEnergy;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.product.Product;
import org.open4goods.model.util.ProductModelCandidateHelper;
import org.open4goods.model.util.ProductModelCandidateHelper.ModelCandidateSource;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.eprelservice.service.EprelSearchService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Enriches catalogue products with EPREL (EU energy label) data.
 *
 * <p>Search flow per product: {@link EprelSearchService#search} runs the tiered
 * GTIN → model strategy; {@link ReferenceMatcher#selectUnique} then narrows candidates
 * conservatively (GTIN → brand → model-label containment) to guard against false
 * positives. A wrong EPREL match would corrupt energy-class and category attributes,
 * so the selection deliberately rejects ambiguous results rather than guessing.
 *
 * <p>Re-processing is throttled via {@code getDatasourceCodes()} timestamps: a product
 * associated with an EPREL record is searched again after {@code api.eprelRefreshDays}
 * (default 2 days, spread by product), a product without association after {@code api.eprelMissRefreshDays}
 * (default 7 days) or as soon as its search inputs change (GOU-2099), both less
 * {@code api.eprelRefreshMarginHours} (GOU-3421), see
 * {@link #shouldProcess(VerticalConfig, Product)}.
 */
public class EprelCompletionService extends AbstractCompletionService {

	public static final String EPREL_DS_NAME = "eprel";

	/**
	 * Raw attribute of the cycle consumption kept from the first oven cavity of an EPREL record
	 * ({@link OvenCavityEnergy#keptConsumptionKwh}, GOU-4622): the only EPREL synonym of
	 * {@code OVEN_ENERGY_CONSUMPTION_CYCLE}.
	 */
	public static final String OVEN_CONSUMPTION_ATTRIBUTE = "ovenEnergyConsumptionCycle";

	/**
	 * Key of {@code datasourceCodes} holding the {@link #searchSignature signature} of the inputs of the last
	 * EPREL search (GOU-2099). Not a datasource: {@link Product#removeDatasourceData(String)} keeps it.
	 */
	public static final String EPREL_SEARCH_SIGNATURE_CODE = Product.EPREL_SEARCH_SIGNATURE_CODE;

	/** Brand equivalences accepted on an equal model, written to {@code eprel-match.log} (GOU-3629). */
	private static final Logger BRAND_EQUIVALENCE_LOGGER =
			LoggerFactory.getLogger(EprelMatchMetrics.BRAND_EQUIVALENCE_LOGGER);

	/** Matches by a reference a merchant gives, and its divergences, written to {@code eprel-match.log} (GOU-5915). */
	private static final Logger MERCHANT_REFERENCE_LOGGER =
			LoggerFactory.getLogger(EprelMatchMetrics.MERCHANT_REFERENCE_LOGGER);

	/** Matches the final "+" guard refuses or replaces, written to {@code eprel-match.log} (GOU-5954). */
	private static final Logger PLUS_SIGN_LOGGER = LoggerFactory.getLogger(EprelMatchMetrics.PLUS_SIGN_LOGGER);

	private static final long HOUR_MS = 3600L * 1000;
	private static final long DAY_MS = 24 * HOUR_MS;
	/** Zone of the batch day, which gives the refresh day of a matched product. */
	private static final ZoneId BATCH_ZONE = ZoneId.of("Europe/Paris");
	/** Evidence score of an equal model (normalized or compact), see {@link #getModelEvidenceScore}. */
	private static final int EQUAL_MODEL_SCORE = ReferenceMatcher.EQUAL_MODEL_SCORE;
	/** Separators of the parts of a split-system EPREL model ({@code INDOOR / OUTDOOR}, {@code A+B}). */
	private static final Pattern SPLIT_PART_SEPARATOR = Pattern.compile("[/+]");
	/**
	 * A unit is the product only when named in the singular, not negated ("sans unité extérieure" of a monoblock), not
	 * the target of the product ("pour unité intérieure") and not excluded ("unité intérieure non incl"): plurals name
	 * the units of a kit ("+ 3 unités intérieures") or the capacity of an outdoor unit ("pour 2 unités").
	 */
	private static final String UNIT_NOT_THE_PRODUCT_BEFORE =
			"(?<!\\b(sans|without|senza|sin|ohne|no|pour|per|para|for|fur) )";
	private static final String UNIT_NOT_INCLUDED_AFTER = "(?! (non|not|no|nicht) (incl|enthalten))";
	/** Reference between a unit and the elided one: "unité intérieure FTXF20E et extérieure RXF20E" (GOU-5430). */
	private static final String REFERENCE_AND = "(?: \\w+){0,4} et (?:l )?";
	/** Indoor unit sold as the product, named in a normalized offer title (French, Italian, Spanish, English, German). */
	private static final Pattern INDOOR_UNIT = Pattern.compile(UNIT_NOT_THE_PRODUCT_BEFORE
			+ "\\b(unite interieure|unita interna|unidad interior|indoor unit|innengerat|innenteil"
			+ "|unite exterieure" + REFERENCE_AND + "interieure)\\b"
			+ UNIT_NOT_INCLUDED_AFTER);
	/** Outdoor unit sold as the product, named in a normalized offer title. */
	private static final Pattern OUTDOOR_UNIT = Pattern.compile(UNIT_NOT_THE_PRODUCT_BEFORE
			+ "\\b(unite exterieure|unita esterna|unidad exterior|outdoor unit|aussengerat|groupe exterieur"
			+ "|unite interieure" + REFERENCE_AND + "exterieure)\\b"
			+ UNIT_NOT_INCLUDED_AFTER);
	/** Purely numeric reference long enough to be a manufacturer code rather than a size ({@code 01928}). */
	private static final Pattern NUMERIC_MODEL_PATTERN = Pattern.compile("\\d{5,}");
	/** Reference embedding an EPREL model after a short prefix: {@code A01_EU01_117901} gives {@code EU01_117901}. */
	private static final Pattern EMBEDDED_REFERENCE_MODEL_PATTERN = Pattern.compile(
			"(?i)[A-Z]\\d{2}_([A-Z]{2}\\d{2}_\\d{5,})");
	/** Model input of the search signature of a product the title references can match (GOU-3283). */
	/** Separators of several codes in one reference ({@code 2510ERA8BG, MZB0MI4EU}, {@code 72809 / MZB0MI4EU}). */
	private static final Pattern CODE_SEPARATOR = Pattern.compile("\\s*[,;]\\s*|\\s+/\\s+");

	/** A code: one word with a letter and a digit, separators allowed ({@code 2510ERA8BG}, {@code SM-F966B/DS}). */
	private static final Pattern CONFLICTING_CODE = Pattern.compile(
			"(?=[^\\s]*\\p{L})(?=[^\\s]*\\d)[\\p{L}\\d][\\p{L}\\d./_+-]*");

	/** Shortest compact code read by {@link #conflictingRecords}. */
	private static final int MIN_CONFLICTING_CODE_LENGTH = 6;

	private static final String TITLE_REFERENCES_SIGNATURE = "title-references";

	private static final String SMARTPHONE_REFERENCES_SIGNATURE = "smartphone-references";
	/** Marker of the brand groups in the search signature, see {@link #smartphoneReferenceInputs}. */
	private static final String BRAND_GROUP_SIGNATURE = "brand-group:";

	/** Key of the product datasource codes marking a match from the curated table (GOU-4048). */
	public static final String CURATED_MATCH_CODE = Product.EPREL_CURATED_MATCH_CODE;

	/** Trace of a match by the reference written in the GTIN (GOU-5071), see {@link Product#EPREL_GTIN_REFERENCE_CODE}. */
	private static final String GTIN_REFERENCE_CODE = Product.EPREL_GTIN_REFERENCE_CODE;

	/** Trace of a match by a merchant reference (GOU-5915), see {@link Product#EPREL_MERCHANT_REFERENCE_CODE}. */
	private static final String MERCHANT_REFERENCE_CODE = Product.EPREL_MERCHANT_REFERENCE_CODE;

	/** EPREL registration number in a merchant value, alone or in a link ({@code .../qr/2261267}). */
	private static final Pattern REGISTRATION_NUMBER_PATTERN = Pattern.compile("(?<!\\d)\\d{5,8}(?!\\d)");

	/** Shortest compact model number read in a merchant value: Apple registers {@code A3268}. */
	private static final int MIN_MERCHANT_MODEL_LENGTH = 4;

	/** EPREL attributes giving the screen size of a display, with the difference accepted on a merchant value. */
	private static final Map<String, Double> SCREEN_SIZE_TOLERANCES = Map.of("diagonalInch", 1.5, "diagonalCm", 3.0);

	/** First number of a merchant value ({@code 23.8}, {@code 101 cm}). */
	private static final Pattern FIRST_NUMBER_PATTERN = Pattern.compile("\\d+(?:[.,]\\d+)?");

	/** Purely numeric word of a label, as long as a reference written in a GTIN or longer. */
	private static final Pattern NUMERIC_WORD_PATTERN = Pattern.compile("(?<![\\p{L}\\d])\\d{5,}(?![\\p{L}\\d])");

	/** Model input of the search signature of a product the curated table matches, followed by the number. */
	private static final String CURATED_MATCH_SIGNATURE = "curated-match:";

	/** EPREL supplier of the Samsung codes ({@link SmartphoneReferenceMatcher#samsungCode}). */
	private static final String SAMSUNG = "Samsung";
	/** Lists of brand models in memory beyond which the expired ones are dropped. */
	private static final int BRAND_MODEL_CACHE_SWEEP_SIZE = 5_000;

	private final EprelSearchService eprelSearchService;
	private final ApiProperties apiProperties;
	private final StandardAggregator aggregator;
	private final ReferenceMatcher referenceMatcher = new ReferenceMatcher();
	private final Clock clock;
	/** Suffix table compiled from the matching properties (GOU-3282), see {@link #suffixTable()}. */
	private volatile CompiledSuffixes compiledSuffixes;
	/** EPREL models per brand and EPREL groups, read by the title references (GOU-3283). */
	private final Map<BrandModelsKey, BrandModels> brandModelCache = new ConcurrentHashMap<>();
	/** Reads of the models of a brand that failed since the start, see {@link #failedBrandModelReads()}. */
	private final LongAdder failedBrandModelReads = new LongAdder();
	/** Curated table of lever 9 (GOU-4048), loaded again when its location changes, see {@link #curatedTable()}. */
	private volatile LoadedCuratedTable loadedCuratedTable;

	public EprelCompletionService(VerticalsConfigService verticalConfigService, ProductRepository dataRepository, ApiProperties apiProperties, EprelSearchService eprelSearchService, AggregationFacadeService aggregationFacade) {
		this(verticalConfigService, dataRepository, apiProperties, eprelSearchService, aggregationFacade,
				Clock.system(BATCH_ZONE));
	}

	/**
	 * @param clock clock giving the age of the last search and the batch day (injected by the tests)
	 */
	public EprelCompletionService(VerticalsConfigService verticalConfigService, ProductRepository dataRepository, ApiProperties apiProperties, EprelSearchService eprelSearchService, AggregationFacadeService aggregationFacade, Clock clock) {

		super(dataRepository, verticalConfigService, apiProperties.logsFolder(), apiProperties.aggLogLevel());

		this.apiProperties = apiProperties;
		this.eprelSearchService = eprelSearchService;
		this.aggregator = aggregationFacade.getStandardAggregator();
		this.clock = clock;
	}

	/**
	 * @return reads of the EPREL models of a brand that failed since the start: the rules that need them found nothing for
	 *         the product, which can then have lost a right match until its next search
	 */
	public long failedBrandModelReads() {
		return failedBrandModelReads.sum();
	}

	/**
	 * Decides whether the product is searched in EPREL again (GOU-2099).
	 *
	 * <ul>
	 * <li>never searched: {@code true};</li>
	 * <li>associated with an EPREL record at the last search: {@code true} once {@code api.eprelRefreshDays} have
	 * elapsed, to follow the new label versions, see {@link #isMatchedRefreshDue(Product, long)};</li>
	 * <li>left without association at the last search: {@code true} as soon as its GTIN, its model candidates or
	 * the EPREL groups of the vertical changed since that search (new identifiers can match), otherwise once
	 * {@code api.eprelMissRefreshDays} less {@code api.eprelRefreshMarginHours} have elapsed (records added to the
	 * catalogue). Such a search runs every
	 * model strategy on every candidate, contains and regular expression queries included, and most products of
	 * some verticals have no EPREL record (smartphones sold before the 2025 regulation): searching them again on
	 * each daily batch made it last hours.</li>
	 * </ul>
	 *
	 * <p>Excluded products follow the same rule: the exclusion depends on the EPREL association
	 * ({@code missing_eprel}), so their search is what can bring them back.
	 *
	 * <p>A product searched before the signature was recorded has none: its inputs are deemed unchanged.
	 *
	 * <p>A product matched by the curated table (GOU-4048) is searched again as soon as its table entry no longer
	 * gives the same number: the source is off, the entry left the table or changed. The search then removes or
	 * replaces that match. The same holds when the model that entry shows on a product without model is no longer the
	 * one of the entry, or is missing (GOU-5429), see {@link #isCuratedModelOutdated}.
	 *
	 * <p>A product holding the model of the record its table entry gives, learned from the table match before
	 * GOU-4195, is searched again at once: the search forgets that model, see {@link #curatedRecordModel}.
	 *
	 * <p>So is a product holding a model code its offer titles contradict (GOU-4854), see {@link #contradictedModels},
	 * and one holding a model that only a code shared by several models proves (GOU-4943), see {@link #unprovenModels}.
	 *
	 * <p>A product matched by the reference written in its GTIN (GOU-5071) is searched again at once when the rule no
	 * longer reads one: the search removes that match and the model it gave. So is a product matched by a merchant
	 * reference (GOU-5915) when the rule is off or the merchants no longer give one.
	 */
	@Override
	public boolean shouldProcess(VerticalConfig vertical, Product data) {
		Long lastProcessed = data.getDatasourceCodes().get(getDatasourceName());
		if (lastProcessed == null) {
			return true;
		}
		long age = clock.millis() - lastProcessed;
		Long curated = data.getDatasourceCodes().get(CURATED_MATCH_CODE);
		if (curated != null && !curated.equals(curatedEntry(vertical, data).map(EprelCuratedMatchTable.Entry::number)
				.orElse(null))) {
			return true;
		}
		if (curated != null && isCuratedModelOutdated(vertical, data)) {
			return true;
		}
		if (curatedRecordModel(vertical, data).filter(model -> holdsModel(data, model)).isPresent()) {
			return true;
		}
		if (!contradictedModels(vertical, data).isEmpty() || !unprovenModels(vertical, data).isEmpty()) {
			return true;
		}
		if (data.getDatasourceCodes().containsKey(GTIN_REFERENCE_CODE) && gtinReference(data).isEmpty()) {
			return true;
		}
		if (data.getDatasourceCodes().containsKey(MERCHANT_REFERENCE_CODE) && merchantReferences(data).isEmpty()) {
			return true;
		}
		if (data.getEprelDatas() != null) {
			return isMatchedRefreshDue(data, age);
		}
		Long signature = data.getDatasourceCodes().get(EPREL_SEARCH_SIGNATURE_CODE);
		if (signature != null && signature.longValue() != searchSignature(vertical, data)) {
			return true;
		}
		return age > apiProperties.getEprelMissRefreshDays() * DAY_MS - refreshMarginMs();
	}

	/**
	 * Refresh rule of a product associated with an EPREL record (GOU-3421). With {@code N = api.eprelRefreshDays}
	 * and the margin {@code api.eprelRefreshMarginHours}, the product is searched again:
	 * <ul>
	 * <li>when older than {@code N × 24 h − margin}, in any case;</li>
	 * <li>when older than {@code (N − 1) × 24 h − margin} on its own day, that is when
	 * {@code (batch day + floorMod(hash of the id, N)) % N == 0}, the batch day being counted in Europe/Paris.</li>
	 * </ul>
	 * The products are so spread over the {@code N} days instead of being all searched again on the same batch.
	 * The margin keeps a daily batch started at a fixed hour from skipping a run. For {@code N = 1}, the rule is
	 * {@code age > 24 h − margin}.
	 *
	 * @param data the product
	 * @param age  milliseconds elapsed since its last EPREL search
	 * @return whether the product is searched again
	 */
	private boolean isMatchedRefreshDue(Product data, long age) {
		int days = apiProperties.getEprelRefreshDays();
		long margin = refreshMarginMs();
		if (age > days * DAY_MS - margin) {
			return true;
		}
		if (days <= 1 || age <= (days - 1) * DAY_MS - margin) {
			return false;
		}
		long batchDay = LocalDate.now(clock.withZone(BATCH_ZONE)).toEpochDay();
		return Math.floorMod(batchDay + refreshSlot(data, days), days) == 0;
	}

	/**
	 * Refresh slot of the product among {@code days}, stable between JVMs ({@link Long#hashCode(long)} of the id,
	 * which is the GTIN).
	 */
	private static int refreshSlot(Product data, int days) {
		Long id = data.getId();
		return id == null ? 0 : Math.floorMod(Long.hashCode(id), days);
	}

	private long refreshMarginMs() {
		return apiProperties.getEprelRefreshMarginHours() * HOUR_MS;
	}

	/**
	 * Signature of the inputs of an EPREL search: GTIN, model candidates (in priority order, alias table
	 * resolution included) and EPREL groups of the vertical. Stable between JVMs ({@link List#hashCode()} and
	 * {@link String#hashCode()} are specified).
	 *
	 * @param vertical the vertical, giving the EPREL groups and the model alias tables
	 * @param data     the product
	 * @return the signature
	 */
	long searchSignature(VerticalConfig vertical, Product data) {
		List<String> models = withEprelModelAlias(vertical, data,
				sharedCodes(data.brand(), vertical).withoutSharedCodes(modelCandidates(data)));
		return searchSignature(data.gtin(),
				signatureModels(models, numericModelCandidates(data), suffixlessModelCandidates(data, models),
						titleReferenceInputs(data), smartphoneReferenceInputs(vertical, data), curatedMatchInputs(vertical, data),
						gtinReferenceInputs(data), merchantReferences(data).signatureInputs()),
				vertical == null ? null : vertical.getEprelGroupNames());
	}

	/**
	 * Model inputs of the signature: the model candidates, then the numeric references, then the references without
	 * suffix, then the title and smartphone references markers, then the curated table number, then the reference
	 * written in the GTIN, then the references the merchants give (GOU-5915). A product without numeric reference,
	 * suffix nor marker keeps the signature it had before GOU-3281; a marker makes a product left without match searched
	 * again once when its rule is turned on or off, or its table entry changes.
	 */
	private static List<String> signatureModels(List<String> models, List<String> numericModels,
			List<String> suffixlessModels, List<String> titleReferences, List<String> smartphoneReferences,
			List<String> curatedMatches, List<String> gtinReferences, List<String> merchantReferences) {
		if (numericModels.isEmpty() && suffixlessModels.isEmpty() && titleReferences.isEmpty()
				&& smartphoneReferences.isEmpty() && curatedMatches.isEmpty() && gtinReferences.isEmpty()
				&& merchantReferences.isEmpty()) {
			return models;
		}
		return Stream.of(models, numericModels, suffixlessModels, titleReferences, smartphoneReferences, curatedMatches,
				gtinReferences, merchantReferences).flatMap(List::stream).toList();
	}

	/** GTIN reference input of the signature: the reference the GTIN gives when the rule reads one (GOU-5071). */
	private List<String> gtinReferenceInputs(Product product) {
		return gtinReference(product).map(reference -> "gtin-reference:" + reference).stream().toList();
	}

	/**
	 * Title references input of the signature: a marker when the rule is on and the product has a brand for its titles
	 * ({@link #titleRuleBrand}) and offer titles. The titles themselves are left out: they change with the offers.
	 */
	private List<String> titleReferenceInputs(Product product) {
		if (!apiProperties.getEprelMatching().isTitleReferences()
				|| StringUtils.isBlank(titleRuleBrand(product)) || product.getOfferNames() == null
				|| product.getOfferNames().isEmpty()) {
			return List.of();
		}
		return List.of(TITLE_REFERENCES_SIGNATURE);
	}

	/**
	 * Smartphone references input of the signature: a marker when the rule reads the EPREL groups of the vertical, then
	 * the brand groups of a product the alias tables can resolve (GOU-4694): the record of the resolved model is
	 * accepted under an equivalent brand only, so a new group makes the products left without match searched again.
	 */
	private List<String> smartphoneReferenceInputs(VerticalConfig vertical, Product product) {
		List<String> inputs = new ArrayList<>();
		if (isSmartphoneReferenceVertical(vertical)) {
			inputs.add(SMARTPHONE_REFERENCES_SIGNATURE);
		}
		EprelMatchingProperties matching = apiProperties.getEprelMatching();
		String brand = ProductModelCandidateHelper.compactModel(product.brand());
		if (brand != null && matching.isBrandEquivalenceOnEqualModel() && vertical != null
				&& !vertical.getEprelModelAliases().isEmpty()) {
			matching.getBrandGroups().stream()
					.filter(group -> group.stream().map(ProductModelCandidateHelper::compactModel).anyMatch(brand::equals))
					.map(group -> BRAND_GROUP_SIGNATURE + String.join(",", group))
					.forEach(inputs::add);
		}
		return inputs;
	}

	/** Curated table input of the signature: the number of the product's table entry, when the source is on. */
	private List<String> curatedMatchInputs(VerticalConfig vertical, Product product) {
		return curatedEntry(vertical, product).map(entry -> List.of(CURATED_MATCH_SIGNATURE + entry.number()))
				.orElse(List.of());
	}

	private boolean isSmartphoneReferenceVertical(VerticalConfig vertical) {
		EprelMatchingProperties matching = apiProperties.getEprelMatching();
		return matching.isSmartphoneReferences() && vertical != null && vertical.getEprelGroupNames() != null
				&& vertical.getEprelGroupNames().contains(matching.getSmartphoneReferenceGroup());
	}

	private static long searchSignature(String gtin, List<String> models, Collection<String> groups) {
		return Objects.hash(gtin, models, groups == null ? null : List.copyOf(groups));
	}

	@Override
	public String getDatasourceName() {
		// No datasource name for resource completion
		return EPREL_DS_NAME;
	}

	/**
	 * Processes the product when {@link #shouldProcess} says so; otherwise derives again, from its stored EPREL record,
	 * the oven consumption ({@link #OVEN_CONSUMPTION_ATTRIBUTE}, GOU-4622), so that a change of that rule applies to
	 * every product at the next batch instead of after its next EPREL search.
	 */
	@Override
	public boolean process(VerticalConfig vertical, Product data) {
		if (super.process(vertical, data)) {
			return true;
		}
		if (data.getEprelDatas() != null && hasOvenCavities(data.getEprelDatas().getCategorySpecificAttributes())) {
			DataFragment df = initDataFragment(data);
			addOvenEnergyConsumption(df, data, data.getEprelDatas().getCategorySpecificAttributes());
			try {
				aggregator.onDatafragment(df, data);
			} catch (AggregationSkipException e) {
				logger.error("Error occurs during EPREL oven consumption aggregation", e);
			}
		}
		return false;
	}

	/**
	 * Searches EPREL for the product's GTIN and model candidates, selects a unique
	 * match, resolves the latest label version, and applies the resulting energy-class
	 * and category attributes via the standard aggregation pipeline.
	 *
	 * @param vertical vertical context (used for EPREL category restriction)
	 * @param data     product to enrich (mutated in place)
	 */
	@Override
	public void processProduct(VerticalConfig vertical, Product data) {

		// The model and the brand a table match taught the product prove nothing to the rules (GOU-4195).
		curatedRecordModel(vertical, data).ifPresent(model -> {
			if (data.forgetModel(model, ModelCandidateSource.EPREL)) {
				logger.info("Forgot model {} of {}: learned from its curated EPREL match", model, data);
			}
			if (data.forgetEprelBrand()) {
				logger.info("Forgot the EPREL brand of {}: learned from its curated EPREL match", data);
			}
		});
		// The model given by the reference of the GTIN would find the record again by the numeric rule (GOU-5071).
		if (data.getDatasourceCodes().containsKey(GTIN_REFERENCE_CODE) && data.forgetEprelRecordModel()) {
			logger.info("Forgot the EPREL model of {}: only the reference of its GTIN proves it", data);
		}
		// A code of another model would find its own record before the alias of the titles (GOU-4854).
		for (String model : contradictedModels(vertical, data)) {
			if (data.forgetModel(model, ModelCandidateSource.DATASOURCE_REFERENTIAL)) {
				logger.info("Forgot model {} of {}: all its offer titles name another model", model, data);
			}
		}
		// The model of a record found by a code of the whole range would find it again (GOU-4943).
		for (String model : unprovenModels(vertical, data)) {
			if (data.forgetModel(model, ModelCandidateSource.EPREL)) {
				logger.info("Forgot model {} of {}: only a code shared by several models proves it", model, data);
			}
		}
		List<String> catalogueModels = sharedCodes(data.brand(), vertical).withoutSharedCodes(modelCandidates(data));
		List<String> models = withEprelModelAlias(vertical, data, catalogueModels);
		List<String> numericModels = numericModelCandidates(data);
		List<String> suffixlessModels = suffixlessModelCandidates(data, models);
		data.getDatasourceCodes().put(EPREL_SEARCH_SIGNATURE_CODE, searchSignature(data.gtin(),
				signatureModels(models, numericModels, suffixlessModels, titleReferenceInputs(data),
						smartphoneReferenceInputs(vertical, data), curatedMatchInputs(vertical, data),
						gtinReferenceInputs(data), merchantReferences(data).signatureInputs()),
				vertical.getEprelGroupNames()));
		// The trace of a curated match changes only at the outcomes below: an exception keeps it, and the match stays
		// removable.
		boolean curatedBefore = data.getDatasourceCodes().containsKey(CURATED_MATCH_CODE);

		List<EprelProduct> results = eprelSearchService.search(data.gtin(), models, vertical.getEprelGroupNames());
		boolean noResult = null == results || results.isEmpty();

		Optional<EprelProduct> selected = Optional.empty();
		// An ambiguity rejected by a precision rule is not reopened by the suffix fallback.
		boolean rejectedAsAmbiguous = false;
		if (!noResult) {
			ReferenceMatch<EprelProduct> match = referenceMatcher.selectUnique(data, models, results,
					candidateView(vertical));
			selected = Optional.ofNullable(match.candidate());
			rejectedAsAmbiguous = match.status() == ReferenceMatchStatus.AMBIGUOUS;
			if (selected.isPresent() && !hasSameGtin(data.gtin(), selected.get())
					&& apiProperties.getEprelMatching().isPreferTitledSibling()) {
				selected = preferTitledSibling(selected.get(), data, models, vertical);
				rejectedAsAmbiguous |= selected.isEmpty();
			}
			if (selected.isPresent() && !hasSameGtin(data.gtin(), selected.get())
					&& apiProperties.getEprelMatching().isMarketSuffixPreference()) {
				selected = Optional.of(preferMarketSuffix(selected.get(), results, data, models, vertical));
			}
		}
		boolean titleMatch = false;
		if (!rejectedAsAmbiguous && (selected.isEmpty() || !hasSameGtin(data.gtin(), selected.get()))) {
			Optional<EprelProduct> titled = selectSharedCodeReference(data, data.brand(), vertical);
			// The record another code of the product found stays, unless fewer titles name it.
			if (titled.isPresent() && (selected.isEmpty() || namedMore(data, titled.get(), selected.get()))) {
				selected = titled;
				titleMatch = true;
			}
		}
		if (selected.isPresent() && !hasSameGtin(data.gtin(), selected.get()) && StringUtils.isBlank(data.brand())) {
			EprelProduct found = selected.get();
			selected = withoutSharedCodeEvidence(found, data, models, vertical);
			titleMatch = selected.isPresent() && selected.get() != found;
			rejectedAsAmbiguous |= selected.isEmpty();
		}
		boolean numericMatch = false;
		if (selected.isEmpty() && !numericModels.isEmpty()) {
			selected = selectSameBrandNumericModel(data, numericModels, vertical);
			numericMatch = selected.isPresent();
		}
		boolean suffixMatch = false;
		if (selected.isEmpty() && !rejectedAsAmbiguous && (apiProperties.getEprelMatching().isReferenceSuffixes()
				|| apiProperties.getEprelMatching().isProductCodeSuffixes())) {
			selected = selectSuffixlessReference(data, models, suffixlessModels, noResult ? List.of() : results,
					vertical);
			suffixMatch = selected.isPresent();
		}
		if (selected.isEmpty() && !rejectedAsAmbiguous && (apiProperties.getEprelMatching()
				.isDotAndParenthesisSeparators() || apiProperties.getEprelMatching().isSuffixedRecordSearch())) {
			selected = selectWithOtherSeparators(data, models, suffixlessModels, vertical);
			suffixMatch = selected.isPresent();
		}
		if (selected.isEmpty() && !rejectedAsAmbiguous && apiProperties.getEprelMatching().isTitleReferences()) {
			selected = selectTitleReference(data, data.provenModel(), vertical);
			titleMatch = selected.isPresent();
		}
		boolean smartphoneMatch = false;
		if (selected.isEmpty() && !rejectedAsAmbiguous && isSmartphoneReferenceVertical(vertical)) {
			selected = selectSmartphoneReference(data, vertical);
			smartphoneMatch = selected.isPresent();
		}
		boolean gtinReferenceMatch = false;
		if (selected.isEmpty() && !rejectedAsAmbiguous) {
			selected = selectGtinReference(data, vertical);
			gtinReferenceMatch = selected.isPresent();
		}
		// When another code of the product names the record of another model (GOU-4178), the offer titles choose.
		if (selected.isPresent() && !hasSameGtin(data.gtin(), selected.get())
				&& apiProperties.getEprelMatching().isConflictingCodeGuard()) {
			EprelProduct found = selected.get();
			selected = settleConflictingCodes(data, found, vertical);
			if (selected.isEmpty() || selected.get() != found) {
				// As a match by that code, the other record gives its model to the product.
				numericMatch = false;
				suffixMatch = false;
				titleMatch = false;
				smartphoneMatch = false;
				gtinReferenceMatch = false;
			}
		}
		// No rule above reads the "+" of a name: the record of Tab A9+ is equal to the one of Tab A9 (GOU-5914).
		if (selected.isPresent() && !gtinReferenceMatch && !hasSameGtin(data.gtin(), selected.get())
				&& apiProperties.getEprelMatching().isPlusSignGuard()) {
			selected = settlePlusSign(selected.get(), data, vertical);
		}
		// The curated table comes last, ambiguity included: a verified entry settles what the rules leave open. It
		// replaces no match of another rule: without a safe result, that match is removed below anyway.
		boolean curatedMatch = false;
		String curatedModel = null;
		if (selected.isEmpty()) {
			Optional<EprelCuratedMatchTable.Entry> entry = curatedEntry(vertical, data);
			selected = entry.flatMap(found -> selectCuratedMatch(found, data, vertical));
			curatedMatch = selected.isPresent();
			curatedModel = entry.map(EprelCuratedMatchTable.Entry::displayModel).orElse(null);
		}
		// After every other rule, ambiguity included: the merchant names the record itself (GOU-5915).
		boolean merchantMatch = false;
		if (selected.isEmpty()) {
			selected = selectMerchantReference(data, vertical);
			merchantMatch = selected.isPresent();
		} else {
			logMerchantDivergence(data, selected.get(), vertical);
		}

		// The model shown by the table leaves with its match, and comes back below with a new one (GOU-5429). An
		// exception above keeps both.
		data.forgetCuratedModel();

		if (selected.isEmpty() && noResult) {
			logger.warn("No EPREL results when completing {}-{}", data.brand(), data.model());
			data.setEprelDatas(null);
			data.getExternalIds().setEprel(null);
			data.getDatasourceCodes().remove(CURATED_MATCH_CODE);
			data.getDatasourceCodes().remove(GTIN_REFERENCE_CODE);
			data.removeDatasourceData(getDatasourceName());
			// After the removal, which keeps the brand that proved the merchant reference.
			data.getDatasourceCodes().remove(MERCHANT_REFERENCE_CODE);
			markCompletionAttempt(data);
			return;
		}
		if (selected.isEmpty()) {
			logger.warn("No safe unique EPREL result ({} candidates) when completing {}", results.size(), data);
			if (curatedBefore) {
				logger.info("EPREL {} removed from {}: its curated match is off or left the table",
						data.getExternalIds().getEprel(), data);
			}
			data.getDatasourceCodes().remove(CURATED_MATCH_CODE);
			data.getDatasourceCodes().remove(GTIN_REFERENCE_CODE);
			// Removes the earlier match too, whatever rule gave it. A brand an offer title names stays: the one of a product
			// sold by one merchant looks borrowed from that match (GOU-4964). A curated match may have taught it.
			String titledBrand = !curatedBefore && titlesName(data, data.brand()) ? data.brand() : null;
			data.removeDatasourceData(getDatasourceName());
			data.getDatasourceCodes().remove(MERCHANT_REFERENCE_CODE);
			if (titledBrand != null && StringUtils.isBlank(data.brand())) {
				data.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, titledBrand);
			}
			markCompletionAttempt(data);
			return;
		}
		{
			logger.info("Completing product {} with EPREL datas", data);

			// The model resolved by an alias table proves the record, not a product reference (GOU-4692): only the
			// catalogue models count here.
			boolean strongEvidence = hasSameGtin(data.gtin(), selected.get())
					|| getModelEvidenceScore(selected.get(), catalogueModels) >= EQUAL_MODEL_SCORE;
			if (curatedMatch) {
				data.getDatasourceCodes().put(CURATED_MATCH_CODE, Long.valueOf(selected.get().getEprelRegistrationNumber()));
			} else {
				data.getDatasourceCodes().remove(CURATED_MATCH_CODE);
			}
			if (gtinReferenceMatch) {
				data.getDatasourceCodes().put(GTIN_REFERENCE_CODE, Long.valueOf(selected.get().getEprelRegistrationNumber()));
			} else {
				data.getDatasourceCodes().remove(GTIN_REFERENCE_CODE);
			}
			EprelProduct eprelData = resolveLatestVersion(selected.get(), vertical);

			// The record replaces the whole previous contribution, at each search: an attribute it does not publish must
			// not keep the value of another appliance, and products replaced earlier are cleaned too (GOU-4943, as
			// GOU-4166). The aggregation offers the EPREL brand again; the datasource code is written back below.
			data.removeDatasourceData(getDatasourceName());
			if (merchantMatch) {
				data.getDatasourceCodes().put(MERCHANT_REFERENCE_CODE,
						Long.valueOf(selected.get().getEprelRegistrationNumber()));
			} else {
				data.getDatasourceCodes().remove(MERCHANT_REFERENCE_CODE);
			}
			data.setEprelDatas(eprelData);
			data.getExternalIds().setEprel(eprelData.getEprelRegistrationNumber());
			// A numeric match equals a product reference already; a suffix match is equal without suffixes only; a
			// title, smartphone, curated or merchant reference match proves the record, not a product reference.
			if (gtinReferenceMatch) {
				// The reference is the product's own: it becomes its model when the catalogue gives none.
				logger.info("GTIN reference of {} matched EPREL {}, model {}", data, eprelData.getEprelRegistrationNumber(),
						data.adoptEprelRecordModel() ? "taken from the record" : "kept");
			} else if (numericMatch || suffixMatch || titleMatch || smartphoneMatch || curatedMatch
					|| merchantMatch) {
				logger.info("Keeping {} model of {}: matched EPREL {}",
						numericMatch ? "numeric" : suffixMatch ? "suffixed" : titleMatch ? "titled"
								: smartphoneMatch ? "smartphone" : curatedMatch ? "curated" : "merchant", data,
						eprelData.getEprelRegistrationNumber());
				if (curatedMatch && data.adoptCuratedModel(curatedModel)) {
					logger.info("Model {} of {} shown from its curated table entry", data.model(), data);
				}
			} else if (strongEvidence || !apiProperties.getEprelMatching().isPromoteModelOnStrongEvidenceOnly()) {
				data.promoteModel(eprelData.getModelIdentifier(), ModelCandidateSource.EPREL);
			} else {
				logger.info("Keeping model of {}: EPREL model {} only weakly matches its model candidates", data,
						eprelData.getModelIdentifier());
			}

			// Set attributes

			Set<DataFragment> fragments = getEprelAttributesFragments(data, vertical);
			// Apply aggregation
			for (DataFragment df : fragments) {
				try {
					aggregator.onDatafragment(df, data);
				} catch (AggregationSkipException e) {
					logger.error("Error occurs during EPREL aggregation", e);
				}
			}

			// Setting the computed flag
			markCompletionAttempt(data);

			logger.info("product {} completed with EPREL datas ", data);

		}
	}

	/**
	 * Reads EPREL records for {@link ReferenceMatcher#selectUnique}: registration number in the log messages, GTIN
	 * numeric or published, {@link EprelSearchService#filterByBrand} as brand filter, the brand compatibility of
	 * {@link #hasCompatibleBrand(String, EprelProduct, List, VerticalConfig)} (equivalent brands on an equal model,
	 * GOU-3280), {@link #candidatePreference} among records of equal model evidence, the
	 * {@code eprel-matching.short-word-evidence-guard} switch (GOU-3278), and the split-system narrowing and tie
	 * rejection under {@code eprel-matching.split-system-references} (GOU-3279).
	 *
	 * @param vertical vertical giving the EPREL groups and the brand aliases
	 * @return the candidate view
	 */
	private ReferenceMatcher.CandidateView<EprelProduct> candidateView(VerticalConfig vertical) {
		return new ReferenceMatcher.CandidateView<>("EPREL", EprelProduct::getEprelRegistrationNumber,
				candidate -> Arrays.asList(
						candidate.getNumericGtin() == null ? null : String.valueOf(candidate.getNumericGtin()),
						candidate.getGtinIdentifier()),
				EprelProduct::getModelIdentifier, eprelSearchService::filterByBrand,
				(brand, candidate, modelCandidates) -> hasCompatibleBrand(brand, candidate, modelCandidates, vertical),
				candidatePreference(vertical), apiProperties.getEprelMatching().isShortWordEvidenceGuard(),
				(product, candidates, modelCandidates) -> apiProperties.getEprelMatching().isSplitSystemReferences()
						? narrowSplitSystems(candidates, product, modelCandidates)
						: candidates,
				this::isUnresolvedSplitTie);
	}

	/**
	 * Records a completion attempt, including safe negative outcomes, so the
	 * configured refresh window prevents the same product from being queried on
	 * every batch run.
	 *
	 * @param data product whose EPREL lookup completed
	 */
	private void markCompletionAttempt(Product data) {
		data.getDatasourceCodes().put(getDatasourceName(), clock.millis());
	}

    /**
     * Replaces a model match by a longer sibling EPREL model that the offer titles name (GOU-3278).
     *
     * <p>A catalogue model can be truncated: the titles of {@code BLADE10} all read "Doogee Blade 10 Ultra Energy",
     * and EPREL registers both {@code Blade10} and {@code Blade10 Ultra Energy}. The siblings are the EPREL models
     * of the vertical groups that start with the selected model followed by more words, with a compatible brand.
     * A sibling is named by the titles when every offer title naming the selected model names the sibling too,
     * compared in compact form: some offers titled "WIC 3C33 PFE UK" do not make a {@code WIC 3C33 PFE} product
     * the UK variant. One named sibling (or several records of the same model) replaces the selection; named
     * siblings contained in a longer named sibling are ignored. Two different named siblings make the match
     * ambiguous: it is rejected. Without catalogue brand or title naming the selected model, the selection is
     * kept.
     *
     * @param selected selected EPREL candidate
     * @param product product being completed
     * @param modelCandidates product model labels
     * @param vertical vertical giving the EPREL groups
     * @return the selection, the titled sibling, or empty when the titles name several siblings
     */
    private Optional<EprelProduct> preferTitledSibling(EprelProduct selected, Product product,
            List<String> modelCandidates, VerticalConfig vertical)
    {
        String brand = product.isBrandOnlyFromEprel() ? null : product.brand();
        String selectedModel = ProductModelCandidateHelper.normalizePhrase(selected.getModelIdentifier());
        if (StringUtils.isBlank(brand) || selectedModel == null || product.getOfferNames() == null
                || product.getOfferNames().isEmpty())
        {
            return Optional.of(selected);
        }
        String compactSelected = ProductModelCandidateHelper.compactModel(selected.getModelIdentifier());
        List<String> compactTitles = product.getOfferNames().stream()
                .map(ProductModelCandidateHelper::compactModel)
                .filter(title -> title != null && title.contains(compactSelected))
                .toList();
        if (compactTitles.isEmpty())
        {
            return Optional.of(selected);
        }
        List<EprelProduct> titledSiblings = eprelSearchService
                .searchByModelPrefix(selected.getModelIdentifier(), vertical.getEprelGroupNames()).stream()
                .filter(candidate -> {
                    String model = ProductModelCandidateHelper.normalizePhrase(candidate.getModelIdentifier());
                    return model != null && model.startsWith(selectedModel + " ");
                })
                .filter(candidate -> hasCompatibleBrand(brand, candidate))
                .filter(candidate -> {
                    String compact = ProductModelCandidateHelper.compactModel(candidate.getModelIdentifier());
                    return compactTitles.stream().allMatch(title -> title.contains(compact));
                })
                .toList();
        if (titledSiblings.isEmpty())
        {
            return Optional.of(selected);
        }
        Set<String> namedModels = new HashSet<>();
        titledSiblings.forEach(candidate -> namedModels.add(
                ProductModelCandidateHelper.compactModel(candidate.getModelIdentifier())));
        namedModels.removeIf(model -> namedModels.stream()
                .anyMatch(other -> other.length() > model.length() && other.contains(model)));
        if (namedModels.size() > 1)
        {
            logger.warn("Rejecting EPREL result {} for {}: its titles name several longer sibling models {}",
                    selected.getEprelRegistrationNumber(), product, namedModels);
            return Optional.empty();
        }
        String namedModel = namedModels.iterator().next();
        EprelProduct sibling = titledSiblings.stream()
                .filter(candidate -> namedModel.equals(
                        ProductModelCandidateHelper.compactModel(candidate.getModelIdentifier())))
                .max((left, right) -> compareDeterministicCandidate(left, right, modelCandidates, vertical))
                .orElseThrow();
        logger.info("Preferring EPREL sibling {} ({}) named by the titles of {} over {} ({})",
                sibling.getEprelRegistrationNumber(), sibling.getModelIdentifier(), product,
                selected.getEprelRegistrationNumber(), selected.getModelIdentifier());
        return Optional.of(sibling);
    }

    /**
     * Narrows the split-system records part by part (GOU-3279).
     *
     * <p>EPREL registers a split air conditioner as a system whose model names its units:
     * {@code RAS-10J2AVSG-E1+RAS-B10N4KVRG-E}, {@code MSZ-HR25VF / MUZ-HR25VF}. A product reference that equals a
     * part of a candidate (or names it as a whole phrase, such as {@code HAORI RAS-B10N4KVRG-E}) is a known part,
     * and the record of the product must hold every known part: the Toshiba Haori naming its outdoor and indoor
     * units leaves the Shorai Edge record sharing the same outdoor unit, the {@code MSZ-HR25VF} product leaves the
     * {@code MSZ-HR25VFK} variant. Records outside the {@code split-system-groups} are kept as they are.
     *
     * <p>An indoor or outdoor unit sold alone, named by the offer titles, has no record of its own: EPREL registers
     * the system. Its system records are removed, except those another title names by all their parts (GOU-5430):
     * "Adt71ux4rcl8 + Auw71u4rj7" sells the set, whatever unit the other titles describe.
     *
     * @param results EPREL candidates
     * @param product product being completed
     * @param modelCandidates product model labels
     * @return the candidates left, empty when no record can be the product
     */
    private List<EprelProduct> narrowSplitSystems(List<EprelProduct> results, Product product,
            List<String> modelCandidates)
    {
        List<EprelProduct> systems = results.stream().filter(this::isInSplitSystemGroup).toList();
        if (systems.isEmpty())
        {
            return results;
        }
        if (isUnitSoldAlone(product.getOfferNames()))
        {
            List<EprelProduct> named = systems.stream()
                    .filter(system -> isSetNamedByTitle(system, product.getOfferNames()))
                    .toList();
            if (named.size() < systems.size())
            {
                logger.warn("Leaving {} of {} EPREL system records for {}: its titles name an indoor or outdoor unit "
                        + "sold alone", systems.size() - named.size(), systems.size(), product);
            }
            results = results.stream()
                    .filter(candidate -> !isInSplitSystemGroup(candidate) || named.contains(candidate))
                    .toList();
            if (named.isEmpty())
            {
                return results;
            }
            systems = named;
        }
        Set<String> knownParts = knownSplitParts(systems, modelCandidates);
        if (knownParts.isEmpty())
        {
            return results;
        }
        List<EprelProduct> kept = results.stream()
                .filter(candidate -> !isInSplitSystemGroup(candidate)
                        || compactSplitParts(candidate).containsAll(knownParts))
                .toList();
        if (kept.size() < results.size())
        {
            logger.info("Split-system parts {} of {} kept {} of {} EPREL records", knownParts, product, kept.size(),
                    results.size());
        }
        return kept;
    }

    /**
     * Tells whether an offer title names every part of a split system as a whole phrase, without calling one a unit:
     * "unité intérieure MSZ-HR25VF compatible MUZ-HR25VF" still sells one unit.
     */
    private boolean isSetNamedByTitle(EprelProduct system, Collection<String> offerNames)
    {
        List<String> parts = splitParts(system).stream().distinct().toList();
        return parts.size() > 1 && offerNames.stream()
                .map(ProductModelCandidateHelper::normalizePhrase)
                .filter(Objects::nonNull)
                .filter(title -> !INDOOR_UNIT.matcher(title).find() && !OUTDOOR_UNIT.matcher(title).find())
                .anyMatch(title -> parts.stream().allMatch(part -> containsWholePhrase(title, part)));
    }

    /**
     * Tells whether tied candidates are different split systems that no product reference tells apart: none of
     * their parts equals a product reference (GOU-3279). Such a tie is rejected rather than broken by freshness.
     */
    private boolean isUnresolvedSplitTie(List<EprelProduct> tied, List<String> modelCandidates)
    {
        if (!apiProperties.getEprelMatching().isSplitSystemReferences() || tied.size() < 2)
        {
            return false;
        }
        List<EprelProduct> systems = tied.stream()
                .filter(this::isInSplitSystemGroup)
                .filter(candidate -> splitParts(candidate).size() > 1)
                .toList();
        long distinctSystems = systems.stream()
                .map(candidate -> ProductModelCandidateHelper.compactModel(candidate.getModelIdentifier()))
                .distinct()
                .count();
        return distinctSystems > 1 && knownSplitParts(systems, modelCandidates).isEmpty();
    }

    private boolean isInSplitSystemGroup(EprelProduct candidate)
    {
        List<String> groups = apiProperties.getEprelMatching().getSplitSystemGroups();
        return candidate != null && groups != null && groups.contains(candidate.getProductGroup());
    }

    /** Normalized parts of an EPREL model split on {@code /} and {@code +}. */
    private List<String> splitParts(EprelProduct candidate)
    {
        String model = candidate == null ? null : candidate.getModelIdentifier();
        if (model == null)
        {
            return List.of();
        }
        return SPLIT_PART_SEPARATOR.splitAsStream(model)
                .map(ProductModelCandidateHelper::normalizePhrase)
                .filter(Objects::nonNull)
                .toList();
    }

    private Set<String> compactSplitParts(EprelProduct candidate)
    {
        return splitParts(candidate).stream().map(part -> part.replace(" ", "")).collect(Collectors.toSet());
    }

    /**
     * Parts of the records (compact form) that a product model label equals, or names as a whole phrase when the
     * part has at least 7 compact characters.
     */
    private Set<String> knownSplitParts(List<EprelProduct> systems, List<String> modelCandidates)
    {
        Set<String> known = new HashSet<>();
        for (EprelProduct system : systems)
        {
            for (String part : splitParts(system))
            {
                String compactPart = part.replace(" ", "");
                for (String modelCandidate : modelCandidates)
                {
                    String normalizedCandidate = ProductModelCandidateHelper.normalizePhrase(modelCandidate);
                    if (normalizedCandidate == null)
                    {
                        continue;
                    }
                    if (compactPart.equals(normalizedCandidate.replace(" ", ""))
                            || (compactPart.length() >= ReferenceMatcher.MIN_COMPACT_MODEL_CONTAINMENT_LENGTH
                                    && containsWholePhrase(normalizedCandidate, part)))
                    {
                        known.add(compactPart);
                        break;
                    }
                }
            }
        }
        return known;
    }

    /**
     * Tells whether the offer titles describe an indoor or outdoor unit sold alone: a title names one kind of unit
     * as the product ({@link #INDOOR_UNIT}, {@link #OUTDOOR_UNIT}) and no title names both (a set).
     *
     * @param offerNames offer titles of the product, may be {@code null}
     * @return true when the product is a unit sold alone
     */
    static boolean isUnitSoldAlone(Collection<String> offerNames)
    {
        if (offerNames == null)
        {
            return false;
        }
        boolean oneUnit = false;
        for (String title : offerNames)
        {
            String normalized = ProductModelCandidateHelper.normalizePhrase(title);
            if (normalized == null)
            {
                continue;
            }
            boolean indoor = INDOOR_UNIT.matcher(normalized).find();
            boolean outdoor = OUTDOOR_UNIT.matcher(normalized).find();
            if (indoor && outdoor)
            {
                return false;
            }
            oneUnit |= indoor || outdoor;
        }
        return oneUnit;
    }

    /**
     * Orders EPREL candidates by model evidence, then by {@link #candidatePreference}; the preferred one greatest.
     */
    private int compareDeterministicCandidate(EprelProduct left, EprelProduct right,
            List<String> modelCandidates, VerticalConfig vertical)
    {
        int comparison = Integer.compare(getModelEvidenceScore(left, modelCandidates),
                getModelEvidenceScore(right, modelCandidates));
        if (comparison != 0)
        {
            return comparison;
        }
        return candidatePreference(vertical).compare(left, right);
    }

    /**
     * Orders EPREL candidates of equal model evidence, the preferred one greatest: the latest version, the greatest
     * version number, version id and model core id, the freshest, then the EPREL group listed first by the vertical.
     *
     * @param vertical vertical giving the EPREL groups
     * @return the preference
     */
    private Comparator<EprelProduct> candidatePreference(VerticalConfig vertical)
    {
        return (left, right) -> {
            int comparison = Boolean.compare(Boolean.TRUE.equals(left.getLastVersion()), Boolean.TRUE.equals(right.getLastVersion()));
            if (comparison != 0)
            {
                return comparison;
            }
            comparison = nullSafeCompare(left.getVersionNumber(), right.getVersionNumber());
            if (comparison != 0)
            {
                return comparison;
            }
            comparison = nullSafeCompare(left.getVersionId(), right.getVersionId());
            if (comparison != 0)
            {
                return comparison;
            }
            comparison = nullSafeCompare(left.getProductModelCoreId(), right.getProductModelCoreId());
            if (comparison != 0)
            {
                return comparison;
            }
            comparison = Long.compare(candidateFreshness(left), candidateFreshness(right));
            if (comparison != 0)
            {
                return comparison;
            }
            return Integer.compare(categoryPreference(right, vertical), categoryPreference(left, vertical));
        };
    }

    private int categoryPreference(EprelProduct candidate, VerticalConfig vertical)
    {
        if (candidate == null || vertical == null || vertical.getEprelGroupNames() == null)
        {
            return Integer.MAX_VALUE;
        }
        int index = vertical.getEprelGroupNames().indexOf(candidate.getProductGroup());
        return index < 0 ? Integer.MAX_VALUE : index;
    }

    private long candidateFreshness(EprelProduct candidate)
    {
        if (candidate == null)
        {
            return Long.MIN_VALUE;
        }
        return java.util.stream.Stream.of(candidate.getImportedOn(), candidate.getPublishedOnDateTs(),
                candidate.getPublishedOnDate(), candidate.getOnMarketStartDateTs(), candidate.getOnMarketStartDate(),
                candidate.getFirstPublicationDateTs(), candidate.getFirstPublicationDate())
                .filter(Objects::nonNull)
                .mapToLong(Long::longValue)
                .max()
                .orElse(Long.MIN_VALUE);
    }

    private <T extends Comparable<T>> int nullSafeCompare(T left, T right)
    {
        if (left == null && right == null)
        {
            return 0;
        }
        if (left == null)
        {
            return -1;
        }
        if (right == null)
        {
            return 1;
        }
        return left.compareTo(right);
    }

    /**
     * Returns product model labels in priority order without duplicates.
     *
     * @param product source product
     * @return model candidates
     */
    private List<String> modelCandidates(Product product)
    {
        List<String> candidates = ProductModelCandidateHelper.expandedCandidates(product);
        if (!apiProperties.getEprelMatching().isEmbeddedReferenceModel())
        {
            return candidates;
        }
        List<String> embedded = catalogueReferences(product, true)
                .map(EMBEDDED_REFERENCE_MODEL_PATTERN::matcher)
                .filter(Matcher::matches)
                .map(matcher -> matcher.group(1))
                .filter(model -> candidates.stream().noneMatch(model::equalsIgnoreCase))
                .distinct()
                .toList();
        if (embedded.isEmpty())
        {
            return candidates;
        }
        List<String> extended = new ArrayList<>(candidates);
        extended.addAll(embedded);
        return extended;
    }

    /**
     * Returns the purely numeric references of at least 5 digits of the product model and MPN (GOU-3281), searched
     * only when the other candidates give no match. The SKU is left out: marketplaces put their offer numbers there.
     *
     * @param product source product
     * @return numeric references, empty when the rule is off
     */
    private List<String> numericModelCandidates(Product product)
    {
        if (!apiProperties.getEprelMatching().isSameBrandNumericModel())
        {
            return List.of();
        }
        return catalogueReferences(product, false)
                .filter(reference -> NUMERIC_MODEL_PATTERN.matcher(reference).matches())
                .distinct()
                .toList();
    }

    /**
     * Returns the trimmed raw references of the product: model, MPN, then alternate models and SKU when asked.
     */
    private Stream<String> catalogueReferences(Product product, boolean withAkaAndSku)
    {
        List<String> references = new ArrayList<>();
        references.add(product.provenModel());
        if (withAkaAndSku && product.getAkaModels() != null)
        {
            references.addAll(product.getAkaModels());
        }
        if (product.getExternalIds() != null)
        {
            if (product.getExternalIds().getMpn() != null)
            {
                references.addAll(product.getExternalIds().getMpn());
            }
            if (withAkaAndSku && product.getExternalIds().getSku() != null)
            {
                references.addAll(product.getExternalIds().getSku());
            }
        }
        return references.stream().filter(Objects::nonNull).map(String::trim).filter(value -> !value.isEmpty());
    }

    /**
     * Matches a purely numeric reference to the EPREL record registering exactly that model under the catalogue
     * brand (GOU-3281). Cecotec registers {@code 01928}; Silver and Valberg use numeric codes too. The supplier
     * must be the brand itself, a brand group is not enough, and a record naming another GTIN is left out. Several
     * records are kept only when they are versions of one model.
     *
     * @param product product being completed
     * @param numericModels numeric references of the product
     * @param vertical vertical giving the EPREL groups
     * @return the record, or empty without catalogue brand, without match or when ambiguous
     */
    private Optional<EprelProduct> selectSameBrandNumericModel(Product product, List<String> numericModels,
            VerticalConfig vertical)
    {
        String brand = product.isBrandOnlyFromEprel() ? null
                : ProductModelCandidateHelper.normalizePhrase(product.brand());
        if (brand == null)
        {
            return Optional.empty();
        }
        ReferenceMatcher.CandidateView<EprelProduct> view = candidateView(vertical);
        Long productGtin = ReferenceMatcher.numericGtin(product.gtin());
        List<EprelProduct> matches = numericModels.stream()
                .flatMap(model -> eprelSearchService.searchByExactModel(model, vertical.getEprelGroupNames()).stream())
                .filter(Objects::nonNull)
                .filter(candidate -> brand.equals(
                        ProductModelCandidateHelper.normalizePhrase(candidate.getSupplierOrTrademark())))
                .filter(candidate -> !ReferenceMatcher.hasConflictingGtin(productGtin, candidate, view))
                .filter(candidate -> numericModels.contains(StringUtils.trim(candidate.getModelIdentifier())))
                .toList();
        if (matches.isEmpty())
        {
            return Optional.empty();
        }
        Set<Long> modelCores = new HashSet<>();
        matches.forEach(candidate -> modelCores.add(candidate.getProductModelCoreId()));
        if (modelCores.size() > 1 || (modelCores.contains(null) && matches.size() > 1))
        {
            logger.warn("Rejecting {} same-brand EPREL records of numeric models {} for {}: several models",
                    matches.size(), numericModels, product);
            return Optional.empty();
        }
        EprelProduct selected = matches.stream().max(this::compareVersionId).orElseThrow();
        logger.info("Numeric model {} matched EPREL {} of the same brand for {}", selected.getModelIdentifier(),
                selected.getEprelRegistrationNumber(), product);
        return Optional.of(selected);
    }

    /**
     * Returns the manufacturer reference written in the GTIN (GOU-5071): the digits between a company prefix that
     * {@code eprel-matching.gtin-reference-prefixes} lists for the catalogue brand and the check digit. Cecotec
     * {@code 8435484021425} gives {@code 02142}.
     *
     * @param product source product
     * @return the reference, empty when the rule is off, without catalogue brand, listed prefix or 5 digits left
     */
    private Optional<String> gtinReference(Product product)
    {
        EprelMatchingProperties matching = apiProperties.getEprelMatching();
        if (!matching.isGtinReferences() || product.isBrandOnlyFromEprel())
        {
            return Optional.empty();
        }
        String brand = ProductModelCandidateHelper.normalizePhrase(product.brand());
        Long gtin = ReferenceMatcher.numericGtin(product.gtin());
        if (brand == null || gtin == null)
        {
            return Optional.empty();
        }
        String gtin13 = String.format("%013d", gtin);
        if (gtin13.length() != 13)
        {
            return Optional.empty();
        }
        return matching.getGtinReferencePrefixes().entrySet().stream()
                .filter(entry -> brand.equals(ProductModelCandidateHelper.normalizePhrase(entry.getKey())))
                .flatMap(entry -> entry.getValue().stream())
                .filter(prefix -> prefix.length() < 12 && gtin13.startsWith(prefix))
                .map(prefix -> gtin13.substring(prefix.length(), 12))
                .filter(reference -> NUMERIC_MODEL_PATTERN.matcher(reference).matches())
                .findFirst();
    }

    /**
     * Matches the reference written in the GTIN to the record registering exactly that model under the catalogue
     * brand, with the guards of {@link #selectSameBrandNumericModel}. The match is rejected when the model, the MPN
     * or an offer title holds another numeric reference that the brand registers too: the GTIN 8435484001298
     * ({@code 00129}) sold as "Cecotec 02766".
     *
     * @param product product being completed, left without match by the other rules
     * @param vertical vertical giving the EPREL groups
     * @return the record, or empty
     */
    private Optional<EprelProduct> selectGtinReference(Product product, VerticalConfig vertical)
    {
        Optional<String> reference = gtinReference(product);
        Optional<EprelProduct> selected = reference
                .flatMap(value -> selectSameBrandNumericModel(product, List.of(value), vertical));
        if (selected.isEmpty())
        {
            return Optional.empty();
        }
        String brand = ProductModelCandidateHelper.normalizePhrase(product.brand());
        Stream<String> titles = product.getOfferNames() == null ? Stream.empty() : product.getOfferNames().stream();
        Optional<String> other = Stream.concat(catalogueReferences(product, false), titles)
                .filter(Objects::nonNull)
                .flatMap(label -> NUMERIC_WORD_PATTERN.matcher(label).results().map(MatchResult::group))
                .distinct()
                .filter(number -> !number.equals(reference.get()))
                .filter(number -> eprelSearchService.searchByExactModel(number, vertical.getEprelGroupNames()).stream()
                        .filter(Objects::nonNull)
                        .anyMatch(candidate -> brand.equals(
                                ProductModelCandidateHelper.normalizePhrase(candidate.getSupplierOrTrademark()))))
                .findFirst();
        if (other.isPresent())
        {
            logger.warn("Rejecting EPREL {} of the GTIN reference {} for {}: a label names the model {}",
                    selected.get().getEprelRegistrationNumber(), reference.get(), product, other.get());
            return Optional.empty();
        }
        return selected;
    }

    /**
     * References to an EPREL record that merchants give in the raw attributes of the product (GOU-5915).
     *
     * @param codes EPREL registration numbers
     * @param models model numbers of the manufacturer, as registered in EPREL ({@code A3268})
     */
    private record MerchantReferences(List<String> codes, List<String> models)
    {
        private static final MerchantReferences NONE = new MerchantReferences(List.of(), List.of());

        private boolean isEmpty()
        {
            return codes.isEmpty() && models.isEmpty();
        }

        /** Inputs of the search signature: a new merchant reference starts a new search at once. */
        private List<String> signatureInputs()
        {
            return Stream.concat(codes.stream().map(code -> "merchant-code:" + code),
                    models.stream().map(model -> "merchant-model:" + model)).toList();
        }
    }

    /**
     * Reads the EPREL codes and the model numbers the merchants give, in a stable order.
     *
     * @param product source product
     * @return the references, empty when {@code eprel-matching.merchant-references} is off
     */
    private MerchantReferences merchantReferences(Product product)
    {
        EprelMatchingProperties matching = apiProperties.getEprelMatching();
        if (!matching.isMerchantReferences())
        {
            return MerchantReferences.NONE;
        }
        List<String> codes = merchantValues(product, matching.getMerchantCodeAttributes())
                .flatMap(value -> REGISTRATION_NUMBER_PATTERN.matcher(value).results().map(MatchResult::group))
                .distinct().sorted().toList();
        List<String> models = merchantValues(product, matching.getMerchantModelAttributes())
                .flatMap(CODE_SEPARATOR::splitAsStream)
                .map(String::trim)
                .filter(model -> {
                    String compact = ProductModelCandidateHelper.compactModel(model);
                    return compact != null && compact.length() >= MIN_MERCHANT_MODEL_LENGTH
                            && compact.chars().anyMatch(Character::isDigit);
                })
                .distinct().sorted().toList();
        return new MerchantReferences(codes, models);
    }

    /** Values that the sources other than EPREL give to the raw attributes of these names. */
    private Stream<String> merchantValues(Product product, List<String> attributeNames)
    {
        return attributeNames.stream()
                .map(name -> product.getAttributes().getAll().get(IdHelper.normalizeAttributeName(name)))
                .filter(Objects::nonNull)
                .flatMap(attribute -> attribute.getSource().stream())
                .filter(source -> !EPREL_DS_NAME.equals(source.getDataSourcename()))
                .map(SourcedAttribute::getValue)
                .filter(StringUtils::isNotBlank);
    }

    /**
     * Matches a product left without match by every other rule to the record a merchant names (GOU-5915): by its EPREL
     * registration number first, then by the model number of the manufacturer, which merchants get wrong more often
     * (A3459 beside the code of A3460). The record must be in the groups of the vertical, of the catalogue brand, name
     * no other GTIN, have no other screen size ({@link #hasOtherScreenSize}) and not be the other "+" model
     * ({@link #isOtherPlusSignModel}); a set is left out for a unit sold alone, and so is a record another code of the
     * product contradicts ({@link #settleConflictingCodes}). Records of several models give no match, and the model number
     * does not settle several codes.
     *
     * @param product product being completed
     * @param vertical vertical giving the EPREL groups
     * @return the record, or empty
     */
    private Optional<EprelProduct> selectMerchantReference(Product product, VerticalConfig vertical)
    {
        MerchantReferences references = merchantReferences(product);
        if (references.isEmpty() || vertical.getEprelGroupNames() == null || vertical.getEprelGroupNames().isEmpty())
        {
            return Optional.empty();
        }
        List<EprelProduct> byCode = merchantRecords(product, merchantCodeRecords(references, vertical), vertical);
        List<EprelProduct> byModel = merchantRecords(product, references.models().stream()
                .flatMap(model -> eprelSearchService.searchByExactModel(model, vertical.getEprelGroupNames()).stream()),
                vertical);
        List<EprelProduct> records = byCode.isEmpty() ? byModel : byCode;
        if (records.isEmpty())
        {
            return Optional.empty();
        }
        EprelProduct selected = records.stream().max(this::compareVersionId).orElseThrow();
        if (records.stream().anyMatch(other -> !isSameEprelModel(selected, other)))
        {
            MERCHANT_REFERENCE_LOGGER.info("eprel_merchant_reference outcome=several_models gtin={} vertical={} "
                    + "codes={} models={} records={}", product.gtin(), vertical.getId(), references.codes(),
                    references.models(), registrationNumbers(records));
            return Optional.empty();
        }
        // The merchant names this record only: the titles can confirm it, not replace it.
        if (apiProperties.getEprelMatching().isConflictingCodeGuard()
                && settleConflictingCodes(product, selected, vertical)
                        .filter(settled -> isSameEprelModel(selected, settled)).isEmpty())
        {
            return Optional.empty();
        }
        boolean diverging = !byCode.isEmpty() && !byModel.isEmpty()
                && byModel.stream().noneMatch(other -> isSameEprelModel(selected, other));
        MERCHANT_REFERENCE_LOGGER.info("eprel_merchant_reference outcome=matched by={} gtin={} vertical={} eprel={} "
                + "model={} codes={} models={} diverging={}", byCode.isEmpty() ? "model" : "code", product.gtin(),
                vertical.getId(), selected.getEprelRegistrationNumber(), selected.getModelIdentifier(),
                references.codes(), references.models(), diverging);
        return Optional.of(selected);
    }

    private Stream<EprelProduct> merchantCodeRecords(MerchantReferences references, VerticalConfig vertical)
    {
        return references.codes().stream().flatMap(code -> eprelSearchService
                .searchByRegistrationNumber(code, vertical.getEprelGroupNames()).stream());
    }

    /** Keeps the records a merchant reference can prove, see {@link #selectMerchantReference}. */
    private List<EprelProduct> merchantRecords(Product product, Stream<EprelProduct> records, VerticalConfig vertical)
    {
        String brand = titleRuleBrand(product);
        String compactBrand = ProductModelCandidateHelper.compactModel(brand);
        if (compactBrand == null)
        {
            return List.of();
        }
        ReferenceMatcher.CandidateView<EprelProduct> view = candidateView(vertical);
        Long productGtin = ReferenceMatcher.numericGtin(product.gtin());
        List<EprelProduct> kept = records
                .filter(Objects::nonNull)
                .filter(record -> compactBrand.equals(
                        ProductModelCandidateHelper.compactModel(record.getSupplierOrTrademark()))
                        || hasCompatibleBrand(brand, record))
                .filter(record -> !ReferenceMatcher.hasConflictingGtin(productGtin, record, view))
                .filter(record -> !hasOtherScreenSize(product, record)
                        && !isOtherPlusSignModel(product, record, vertical))
                .toList();
        return apiProperties.getEprelMatching().isSplitSystemReferences()
                ? narrowSplitSystems(kept, product, modelCandidates(product))
                : kept;
    }

    /**
     * Tells whether the sources give screen sizes and none is the size of the record, in inches or centimetres: a
     * merchant repeats the code of one size on the others of the range (32" record on a 40" television). One agreeing
     * source is enough, since a merchant size can be wrong too.
     */
    private boolean hasOtherScreenSize(Product product, EprelProduct record)
    {
        Map<String, Object> characteristics = record.getCategorySpecificAttributes();
        if (characteristics == null
                || SCREEN_SIZE_TOLERANCES.keySet().stream().noneMatch(key -> characteristics.get(key) instanceof Number))
        {
            return false;
        }
        List<Double> sizes = merchantValues(product, apiProperties.getEprelMatching().getMerchantScreenSizeAttributes())
                .flatMap(value -> FIRST_NUMBER_PATTERN.matcher(value).results().limit(1).map(MatchResult::group))
                .map(number -> Double.valueOf(number.replace(',', '.')))
                .toList();
        return !sizes.isEmpty() && sizes.stream().noneMatch(size -> SCREEN_SIZE_TOLERANCES.entrySet().stream()
                .anyMatch(tolerance -> characteristics.get(tolerance.getKey()) instanceof Number expected
                        && Math.abs(size - expected.doubleValue()) <= tolerance.getValue()));
    }

    /** Logs a match of another rule whose EPREL code given by a merchant names another model; the match stays. */
    private void logMerchantDivergence(Product product, EprelProduct selected, VerticalConfig vertical)
    {
        MerchantReferences references = merchantReferences(product);
        if (references.codes().isEmpty() || vertical.getEprelGroupNames() == null
                || references.codes().contains(selected.getEprelRegistrationNumber()))
        {
            return;
        }
        List<EprelProduct> named = merchantCodeRecords(references, vertical).filter(Objects::nonNull).toList();
        if (!named.isEmpty() && named.stream().noneMatch(other -> isSameEprelModel(selected, other)))
        {
            MERCHANT_REFERENCE_LOGGER.info("eprel_merchant_reference outcome=kept_other gtin={} vertical={} eprel={} "
                    + "model={} codes={} records={}", product.gtin(), vertical.getId(),
                    selected.getEprelRegistrationNumber(), selected.getModelIdentifier(), references.codes(),
                    registrationNumbers(named));
        }
    }

    private static List<String> registrationNumbers(List<EprelProduct> records)
    {
        return records.stream().map(EprelProduct::getEprelRegistrationNumber).distinct().toList();
    }

    /** Whether two records are the same one, or versions of one model ({@code productModelCoreId}). */
    private static boolean isSameEprelModel(EprelProduct left, EprelProduct right)
    {
        return Objects.equals(left.getEprelRegistrationNumber(), right.getEprelRegistrationNumber())
                || left.getProductModelCoreId() != null
                        && left.getProductModelCoreId().equals(right.getProductModelCoreId());
    }

    /**
     * Returns the catalogue references of the product without the catalogue suffixes of its brand (GOU-3282):
     * {@code SM-F966BZSBEUE} gives {@code SM-F966B}, {@code SBS7367-INOX} gives {@code SBS7367}; without its product
     * code under {@code eprel-matching.product-code-suffixes} (GOU-3639): {@code L7TER652C 913123814} gives
     * {@code L7TER652C}.
     *
     * @param product source product
     * @param models product model candidates
     * @return the references without suffix, empty without catalogue brand, without suffix or when the rule is off
     */
    private List<String> suffixlessModelCandidates(Product product, List<String> models)
    {
        EprelMatchingProperties matching = apiProperties.getEprelMatching();
        if (product.isBrandOnlyFromEprel() || StringUtils.isBlank(product.brand()))
        {
            return List.of();
        }
        return suffixTable().catalogueReferences(product.brand(), models, matching.isReferenceSuffixes(),
                matching.isProductCodeSuffixes());
    }

    /**
     * Matches a product left without match once the suffixes of the closed list of its brand are removed
     * (GOU-3282). The records of the first search are read again first ({@code 85T8DX1}, {@code 85T8DXB} found by
     * prefix for {@code 85T8D}); without match, the references without catalogue suffix are searched
     * ({@code SM-A576B} for {@code SM-A576BLBBEUB}); still without match, for a brand with product codes, the models
     * followed by a code ({@code TW 621 SILENCE FR 859991737740} for {@code TW621SILENCEFR}, GOU-3639).
     *
     * <p>A record is kept when its supplier names the catalogue brand ({@link #hasCompatibleBrand(String,
     * EprelProduct)}, whole words, no brand group), it names no other GTIN, it is not a split system, and it equals a
     * product reference in compact form once a suffix of the list is removed: its EPREL suffix, the catalogue suffix
     * of the reference, or both. The records kept must be of one model without suffix. The one without EPREL suffix,
     * then the suffix listed first ({@code eprel-matching.market-suffix-preference}), then the version order decide;
     * records left tied must be versions of one model (one model identifier, one model core), else the match is
     * rejected. The caller skips this fallback when the usual selection rejected an ambiguity.
     *
     * @param product product being completed
     * @param models product model candidates
     * @param suffixlessModels references without catalogue suffix
     * @param results records of the first search
     * @param vertical vertical giving the EPREL groups
     * @return the record, or empty without catalogue brand, without match or when several models remain
     */
    private Optional<EprelProduct> selectSuffixlessReference(Product product, List<String> models,
            List<String> suffixlessModels, List<EprelProduct> results, VerticalConfig vertical)
    {
        String brand = product.isBrandOnlyFromEprel() ? null : product.brand();
        if (StringUtils.isBlank(brand))
        {
            return Optional.empty();
        }
        Set<String> catalogue = compactModels(models);
        Set<String> suffixless = compactModels(suffixlessModels);
        Optional<EprelProduct> selected = selectSuffixlessEqual(product, brand, catalogue, suffixless, results,
                vertical);
        if (selected.isEmpty() && !suffixlessModels.isEmpty())
        {
            List<EprelProduct> found = eprelSearchService.search(null, suffixlessModels, vertical.getEprelGroupNames());
            selected = selectSuffixlessEqual(product, brand, catalogue, suffixless, found == null ? List.of() : found,
                    vertical);
        }
        if (selected.isEmpty() && apiProperties.getEprelMatching().isProductCodeSuffixes()
                && suffixTable().hasProductCodes(brand))
        {
            List<EprelProduct> found = eprelSearchService.searchBySpaceInsensitiveModelWithCode(models,
                    vertical.getEprelGroupNames());
            selected = selectSuffixlessEqual(product, brand, catalogue, suffixless, found == null ? List.of() : found,
                    vertical);
        }
        return selected;
    }

    /**
     * Searches a product still without match again with other separators or an EPREL suffix (GOU-3640), never after
     * an ambiguity rejection (the caller checks it):
     * <ol>
     * <li>under {@code eprel-matching.dot-and-parenthesis-separators}, the model candidates with a dot and parentheses
     * as separators, selected as usual ({@link ReferenceMatcher#selectUnique}): INDESIT {@code BTWPD61253FR} gets
     * {@code BTW P D61253 (FR)}; an ambiguity stops here;</li>
     * <li>under the same switch, the references without catalogue suffix, selected as by
     * {@link #selectSuffixlessReference}: Bomann {@code KG320-3-INOX} gets {@code KG 320.3};</li>
     * <li>under {@code eprel-matching.suffixed-record-search} and {@code reference-suffixes}, for a brand with EPREL
     * suffixes, the references followed by a separated block, kept when the block is an EPREL suffix of the brand:
     * Sharp {@code QWNI15I47D34X} gets {@code QW-NI15I47D34X-FR}, Comfee {@code CFE12EW80W} gets
     * {@code CFE12EW80/W-FR} before {@code -UK}, Teka {@code RVU10020} gets {@code RVU 10020 GBK }.</li>
     * </ol>
     * The product model is not replaced.
     *
     * @return the record, or empty without match or when ambiguous
     */
    private Optional<EprelProduct> selectWithOtherSeparators(Product product, List<String> models,
            List<String> suffixlessModels, VerticalConfig vertical)
    {
        EprelMatchingProperties matching = apiProperties.getEprelMatching();
        boolean separators = matching.isDotAndParenthesisSeparators();
        if (separators)
        {
            List<EprelProduct> found = eprelSearchService.searchBySeparatorInsensitiveModel(models,
                    vertical.getEprelGroupNames(), true, false);
            if (found != null && !found.isEmpty())
            {
                ReferenceMatch<EprelProduct> match = referenceMatcher.selectUnique(product, models, found,
                        candidateView(vertical));
                if (match.candidate() != null || match.status() == ReferenceMatchStatus.AMBIGUOUS)
                {
                    return Optional.ofNullable(match.candidate());
                }
            }
        }
        String brand = product.isBrandOnlyFromEprel() ? null : product.brand();
        if (StringUtils.isBlank(brand))
        {
            return Optional.empty();
        }
        Set<String> catalogue = compactModels(models);
        Set<String> suffixless = compactModels(suffixlessModels);
        Optional<EprelProduct> selected = Optional.empty();
        if (separators && !suffixlessModels.isEmpty())
        {
            List<EprelProduct> found = eprelSearchService.searchBySeparatorInsensitiveModel(suffixlessModels,
                    vertical.getEprelGroupNames(), true, false);
            selected = selectSuffixlessEqual(product, brand, catalogue, suffixless, found == null ? List.of() : found,
                    vertical);
        }
        if (selected.isEmpty() && matching.isSuffixedRecordSearch() && matching.isReferenceSuffixes()
                && suffixTable().hasEprelSuffixes(brand))
        {
            List<EprelProduct> found = eprelSearchService.searchBySeparatorInsensitiveModel(
                    Stream.concat(models.stream(), suffixlessModels.stream()).distinct().toList(),
                    vertical.getEprelGroupNames(), separators, true);
            selected = selectSuffixlessEqual(product, brand, catalogue, suffixless, found == null ? List.of() : found,
                    vertical);
        }
        return selected;
    }

    /**
     * Keeps the records equal to a product reference once a suffix is removed: the EPREL suffix of the record, the
     * catalogue suffix of the reference, or both. A record equal to a reference as it is belongs to the usual
     * selection, not to this fallback.
     */
    private Optional<EprelProduct> selectSuffixlessEqual(Product product, String brand, Set<String> catalogue,
            Set<String> suffixless, List<EprelProduct> results, VerticalConfig vertical)
    {
        ReferenceMatcher.CandidateView<EprelProduct> view = candidateView(vertical);
        Long productGtin = ReferenceMatcher.numericGtin(product.gtin());
        List<EprelProduct> equal = results.stream()
                .filter(Objects::nonNull)
                .filter(candidate -> !isInSplitSystemGroup(candidate))
                .filter(candidate -> isEqualWithoutSuffix(candidate, catalogue, suffixless))
                .filter(candidate -> hasCompatibleBrand(brand, candidate)
                        || isEquivalentWithoutProductCode(brand, candidate, catalogue, vertical))
                .filter(candidate -> !ReferenceMatcher.hasConflictingGtin(productGtin, candidate, view))
                .toList();
        if (equal.isEmpty())
        {
            return Optional.empty();
        }
        Set<String> suffixlessModels = equal.stream().map(this::suffixlessModel).collect(Collectors.toSet());
        if (suffixlessModels.size() > 1)
        {
            logger.warn("Rejecting {} EPREL records {} for {}: several models {} without suffix", equal.size(),
                    ids(equal), product, suffixlessModels);
            return Optional.empty();
        }
        Comparator<EprelProduct> preference = suffixPreference(vertical);
        EprelProduct selected = equal.stream().max(preference).orElseThrow();
        // Records the preference does not tell apart must be versions of one model: different article numbers
        // (Liebherr _994866651, _994866652) or regional variants without market order can differ in class.
        List<EprelProduct> tied = equal.stream().filter(candidate -> isSameSuffixTier(candidate, selected)).toList();
        long models = tied.stream().map(candidate -> ProductModelCandidateHelper.compactModel(
                candidate.getModelIdentifier())).distinct().count();
        // One product code registered under two regulations (washingmachines, washingmachines2019) is one product.
        boolean productCode = eprelSuffix(selected).filter(ReferenceSuffixTable.Stripped::productCode).isPresent();
        long modelCores = tied.stream()
                .filter(candidate -> !productCode || Objects.equals(candidate.getProductGroup(), selected.getProductGroup()))
                .map(EprelProduct::getProductModelCoreId).filter(Objects::nonNull).distinct().count();
        if (models > 1 || modelCores > 1)
        {
            logger.warn("Rejecting {} EPREL records {} for {}: several models or model cores share the suffix order",
                    tied.size(), ids(tied), product);
            return Optional.empty();
        }
        logger.info("EPREL {} ({}) matched {} without reference suffixes", selected.getEprelRegistrationNumber(),
                selected.getModelIdentifier(), product);
        return Optional.of(selected);
    }

    private boolean isEqualWithoutSuffix(EprelProduct candidate, Set<String> catalogue, Set<String> suffixless)
    {
        if (suffixless.contains(ProductModelCandidateHelper.compactModel(candidate.getModelIdentifier())))
        {
            return true;
        }
        // The colour or market suffixes belong to eprel-matching.reference-suffixes, the product codes to their switch.
        Optional<ReferenceSuffixTable.Stripped> suffix = eprelSuffix(candidate)
                .filter(stripped -> stripped.productCode() || apiProperties.getEprelMatching().isReferenceSuffixes());
        if (suffix.isEmpty())
        {
            return false;
        }
        String model = ProductModelCandidateHelper.compactModel(suffix.get().reference());
        return catalogue.contains(model) || suffixless.contains(model);
    }

    /**
     * Accepts an EPREL supplier equivalent to the catalogue brand ({@link #isEquivalentBrand}) when the record equals
     * a product reference once its product code is removed (GOU-3639): the code is no part of the model, so the
     * model is equal, as in {@code eprel-matching.brand-equivalence-on-equal-model} (AEG {@code L6TB62K 913123504}
     * for the ELECTROLUX {@code L6TB62K}).
     */
    private boolean isEquivalentWithoutProductCode(String brand, EprelProduct candidate, Set<String> catalogue,
            VerticalConfig vertical)
    {
        Optional<ReferenceSuffixTable.Stripped> code = eprelSuffix(candidate)
                .filter(ReferenceSuffixTable.Stripped::productCode);
        if (code.isEmpty() || !apiProperties.getEprelMatching().isBrandEquivalenceOnEqualModel()
                || !catalogue.contains(ProductModelCandidateHelper.compactModel(code.get().reference()))
                || !isEquivalentBrand(brand, candidate.getSupplierOrTrademark(), vertical))
        {
            return false;
        }
        BRAND_EQUIVALENCE_LOGGER.info("EPREL supplier {} of {} accepted for brand {} on an equal model without product"
                + " code, vertical {}", candidate.getSupplierOrTrademark(), candidate.getEprelRegistrationNumber(), brand,
                vertical == null ? null : vertical.getId());
        return true;
    }

    /** Whether two records rank the same in {@link #suffixPreference}, versions aside. */
    private boolean isSameSuffixTier(EprelProduct candidate, EprelProduct selected)
    {
        Optional<ReferenceSuffixTable.Stripped> suffix = eprelSuffix(candidate);
        Optional<ReferenceSuffixTable.Stripped> selectedSuffix = eprelSuffix(selected);
        if (suffix.isEmpty() || selectedSuffix.isEmpty())
        {
            return suffix.isEmpty() && selectedSuffix.isEmpty();
        }
        return !apiProperties.getEprelMatching().isMarketSuffixPreference()
                || suffix.get().rank() == selectedSuffix.get().rank();
    }

    private static Set<String> compactModels(List<String> models)
    {
        return models.stream().map(ProductModelCandidateHelper::compactModel).filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    private static List<String> ids(List<EprelProduct> candidates)
    {
        return candidates.stream().map(EprelProduct::getEprelRegistrationNumber).toList();
    }

    /**
     * Replaces a selected record carrying an EPREL suffix of the closed list by the record of the same model and
     * supplier whose suffix is listed first, at equal or better model evidence (GOU-3282): {@code ES-NFA714BWNNA-FR}
     * instead of {@code ES-NFA714BWNNA-IT}, chosen by the version order before.
     *
     * @param selected selected record, not matched by GTIN
     * @param results records of the search
     * @param product product being completed
     * @param models product model candidates
     * @param vertical vertical giving the EPREL groups
     * @return the preferred record, or the selection
     */
    private EprelProduct preferMarketSuffix(EprelProduct selected, List<EprelProduct> results, Product product,
            List<String> models, VerticalConfig vertical)
    {
        Optional<ReferenceSuffixTable.Stripped> suffix = eprelSuffix(selected);
        if (suffix.isEmpty() || suffix.get().rank() == 0)
        {
            return selected;
        }
        String model = ProductModelCandidateHelper.compactModel(suffix.get().reference());
        String supplier = ProductModelCandidateHelper.normalizePhrase(selected.getSupplierOrTrademark());
        int evidence = getModelEvidenceScore(selected, models);
        ReferenceMatcher.CandidateView<EprelProduct> view = candidateView(vertical);
        Long productGtin = ReferenceMatcher.numericGtin(product.gtin());
        Optional<EprelProduct> preferred = results.stream()
                .filter(Objects::nonNull)
                .filter(candidate -> candidate != selected)
                .filter(candidate -> Objects.equals(supplier,
                        ProductModelCandidateHelper.normalizePhrase(candidate.getSupplierOrTrademark())))
                .filter(candidate -> eprelSuffix(candidate)
                        .filter(other -> other.rank() < suffix.get().rank()
                                && model.equals(ProductModelCandidateHelper.compactModel(other.reference())))
                        .isPresent())
                .filter(candidate -> !ReferenceMatcher.hasConflictingGtin(productGtin, candidate, view))
                .filter(candidate -> getModelEvidenceScore(candidate, models) >= evidence)
                .max(suffixPreference(vertical));
        if (preferred.isEmpty())
        {
            return selected;
        }
        logger.info("Preferring EPREL {} ({}) over {} ({}) for {}: suffix listed first",
                preferred.get().getEprelRegistrationNumber(), preferred.get().getModelIdentifier(),
                selected.getEprelRegistrationNumber(), selected.getModelIdentifier(), product);
        return preferred.get();
    }

    /**
     * Orders records of one model, the preferred one greatest: without EPREL suffix, then the suffix listed first
     * when {@code eprel-matching.market-suffix-preference} is on, then {@link #candidatePreference}.
     */
    private Comparator<EprelProduct> suffixPreference(VerticalConfig vertical)
    {
        Comparator<EprelProduct> versions = candidatePreference(vertical);
        Comparator<EprelProduct> withoutSuffixFirst = Comparator.comparing(candidate -> eprelSuffix(candidate).isEmpty());
        if (!apiProperties.getEprelMatching().isMarketSuffixPreference())
        {
            return withoutSuffixFirst.thenComparing(versions);
        }
        return withoutSuffixFirst
                .thenComparing(Comparator.comparingInt(
                        (EprelProduct candidate) -> eprelSuffix(candidate).map(ReferenceSuffixTable.Stripped::rank)
                                .orElse(0)).reversed())
                .thenComparing(versions);
    }

    /** Compact model of a record without its EPREL suffix, or its compact model without suffix of the list. */
    private String suffixlessModel(EprelProduct candidate)
    {
        return ProductModelCandidateHelper.compactModel(eprelSuffix(candidate)
                .map(ReferenceSuffixTable.Stripped::reference)
                .orElse(candidate.getModelIdentifier()));
    }

    private Optional<ReferenceSuffixTable.Stripped> eprelSuffix(EprelProduct candidate)
    {
        return suffixTable().eprelModel(candidate.getSupplierOrTrademark(), candidate.getModelIdentifier())
                .filter(stripped -> !stripped.productCode() || apiProperties.getEprelMatching().isProductCodeSuffixes());
    }

    /** The compiled {@code eprel-matching.brand-reference-suffixes}, compiled again when the list is replaced. */
    private ReferenceSuffixTable suffixTable()
    {
        List<EprelMatchingProperties.BrandReferenceSuffixes> source =
                apiProperties.getEprelMatching().getBrandReferenceSuffixes();
        CompiledSuffixes compiled = compiledSuffixes;
        if (compiled == null || compiled.source() != source)
        {
            compiled = new CompiledSuffixes(source, new ReferenceSuffixTable(source));
            compiledSuffixes = compiled;
        }
        return compiled.table();
    }

    private record CompiledSuffixes(List<EprelMatchingProperties.BrandReferenceSuffixes> source,
            ReferenceSuffixTable table)
    {
    }

    /**
     * Matches a product left without match to the EPREL model of its brand that its offer titles name (GOU-3283),
     * see {@link TitleReferenceMatcher}: {@code G7} for "OUKITEL G7 Téléphone Portable…" whose model is
     * {@code 6.52HD}. The models are those the catalogue brand registers in the EPREL groups of the vertical, the
     * supplier equal to the brand in compact form (no brand group). The records of the model kept must name no other
     * GTIN; a split-system record is left out for a unit sold alone. In the smartphone group, the model must end a
     * commercial name in the title (GOU-4056): "DOOGEE Note 56 Plus" never gives {@code Note 56}. Among them, {@link #candidatePreference} decides.
     *
     * @param product product being completed
     * @param catalogueModel catalogue model read as one more title when long, {@code null} to read the titles only
     * @param vertical vertical giving the EPREL groups
     * @return the record, or empty without catalogue brand, without model named or when several are
     */
    private Optional<EprelProduct> selectTitleReference(Product product, String catalogueModel, VerticalConfig vertical)
    {
        String brand = titleRuleBrand(product);
        String compactBrand = ProductModelCandidateHelper.compactModel(brand);
        if (compactBrand == null || vertical == null)
        {
            return Optional.empty();
        }
        List<String> brandModels = brandModels(brand, compactBrand, vertical.getEprelGroupNames());
        if (brandModels.isEmpty())
        {
            return Optional.empty();
        }
        EprelMatchingProperties matching = apiProperties.getEprelMatching();
        // The titles name the commercial model, not the EPREL suffix of the brand (GOU-5622).
        Map<String, List<String>> modelsByTitleForm = new LinkedHashMap<>();
        brandModels.forEach(model -> modelsByTitleForm.computeIfAbsent(titleForm(brand, model),
                form -> new ArrayList<>()).add(model));
        TitleReferenceMatcher.Outcome outcome = new TitleReferenceMatcher(matching.getTitleReferenceShortModelLength(),
                vertical.getEprelGroupNames() != null
                        && vertical.getEprelGroupNames().contains(matching.getSmartphoneReferenceGroup()))
                .match(brand, product.getOfferNames(), catalogueModel, modelsByTitleForm.keySet());
        if (!outcome.matched())
        {
            logger.info("No EPREL model of brand {} kept from the titles of {}: {}", brand, product, outcome.reason());
            return Optional.empty();
        }
        String compactModel = ProductModelCandidateHelper.compactModel(outcome.model());
        ReferenceMatcher.CandidateView<EprelProduct> view = candidateView(vertical);
        Long productGtin = ReferenceMatcher.numericGtin(product.gtin());
        boolean unitSoldAlone = isUnitSoldAlone(product.getOfferNames());
        Set<String> suppliers = brandSupplierForms(brand, compactBrand);
        Optional<EprelProduct> selected = modelsByTitleForm.entrySet().stream()
                .filter(entry -> compactModel.equals(ProductModelCandidateHelper.compactModel(entry.getKey())))
                .flatMap(entry -> entry.getValue().stream())
                .distinct()
                .flatMap(model -> eprelSearchService.searchByExactModel(model, vertical.getEprelGroupNames()).stream())
                .filter(Objects::nonNull)
                .filter(candidate -> compactModel.equals(ProductModelCandidateHelper.compactModel(
                        titleForm(brand, candidate.getModelIdentifier()))))
                .filter(candidate -> suppliers.contains(
                        ProductModelCandidateHelper.compactModel(candidate.getSupplierOrTrademark())))
                .filter(candidate -> !ReferenceMatcher.hasConflictingGtin(productGtin, candidate, view))
                .filter(candidate -> !(unitSoldAlone && isInSplitSystemGroup(candidate)))
                .max(suffixPreference(vertical));
        if (selected.isEmpty())
        {
            logger.info("No EPREL record left for model {} of brand {} named by the titles of {}", outcome.model(),
                    brand, product);
            return Optional.empty();
        }
        logger.info("EPREL {} ({}) matched {} by its titles: {}", selected.get().getEprelRegistrationNumber(),
                selected.get().getModelIdentifier(), product, outcome.reason());
        return selected;
    }

    /**
     * The EPREL model as the offer titles name it: without the EPREL suffix of the brand in the closed list
     * ({@code E24 G4 HSD-0054-W} gives {@code E24 G4}, GOU-5622) when {@code eprel-matching.reference-suffixes} is
     * on, as it is otherwise. A product code (PNC, 12NC) is left: it belongs to its own rule.
     */
    private String titleForm(String brand, String model)
    {
        if (model == null || !apiProperties.getEprelMatching().isReferenceSuffixes())
        {
            return model;
        }
        return suffixTable().eprelModel(brand, model)
                .filter(stripped -> !stripped.productCode())
                .map(ReferenceSuffixTable.Stripped::reference)
                .orElse(model);
    }

    /**
     * The EPREL suppliers that are the catalogue brand, in compact form: the brand itself and its names of
     * {@code eprel-matching.brand-suppliers} ({@code HP, Inc.} for {@code HP}, GOU-5622).
     */
    private Set<String> brandSupplierForms(String brand, String compactBrand)
    {
        Set<String> forms = new LinkedHashSet<>();
        forms.add(compactBrand);
        brandSupplierNames(compactBrand).stream().map(ProductModelCandidateHelper::compactModel)
                .filter(Objects::nonNull).forEach(forms::add);
        return forms;
    }

    /**
     * Keeps a record only when the product is, or is not, the "+" model as the record is (GOU-5914), see
     * {@link PlusSignMatcher}. A product read the other way takes the record of the other model, same name and same
     * supplier, when there is one. A product that says nothing keeps a record without "+" unless the supplier also
     * registers the "+" model; so does a "+" record whose name no label holds, unless the supplier also registers the
     * model without "+" (GOU-5957). Records without a "+" to read are left out, see {@link #hasNoPlusSign}.
     *
     * @param selected record found by a model, a title or a smartphone reference
     * @param product  product being completed
     * @param vertical vertical giving the EPREL groups
     * @return the record kept, the one of the other model, or empty
     */
    private Optional<EprelProduct> settlePlusSign(EprelProduct selected, Product product, VerticalConfig vertical)
    {
        String supplier = selected.getSupplierOrTrademark();
        String name = PlusSignMatcher.name(selected.getModelIdentifier(), supplier);
        if (name == null || hasNoPlusSign(selected))
        {
            return Optional.of(selected);
        }
        boolean plusRecord = PlusSignMatcher.isPlus(selected.getModelIdentifier());
        PlusSignMatcher.Reading reading = plusSignReading(name, selected, product, vertical);
        if (reading == (plusRecord ? PlusSignMatcher.Reading.PLUS : PlusSignMatcher.Reading.PLAIN))
        {
            return Optional.of(selected);
        }
        boolean unknown = reading == PlusSignMatcher.Reading.UNKNOWN;
        boolean nothingAgainst = unknown && !(plusRecord && PlusSignMatcher.isNamed(name, supplier,
                product.getOfferNames(), plusSignReferences(product)));
        Optional<EprelProduct> other = unknown && !nothingAgainst ? Optional.empty()
                : otherPlusSignRecord(name, !plusRecord, supplier, product, vertical);
        if (nothingAgainst && other.isEmpty())
        {
            return Optional.of(selected);
        }
        if (unknown)
        {
            other = Optional.empty();
        }
        PLUS_SIGN_LOGGER.info("EPREL {} ({}) not kept for {}: its labels read {}, {}, vertical {}",
                selected.getEprelRegistrationNumber(), selected.getModelIdentifier(), product, reading,
                other.map(record -> "replaced by " + record.getEprelRegistrationNumber()).orElse("no match"),
                vertical == null ? null : vertical.getId());
        return other;
    }

    /**
     * Tells whether the "+" of a record is no part of a name: it joins the two units of a split system, or belongs to
     * the energy class that ends the model ({@code CUBECV40A++}), which no smartphone or tablet label ever had.
     */
    private boolean hasNoPlusSign(EprelProduct record)
    {
        String smartphones = apiProperties.getEprelMatching().getSmartphoneReferenceGroup();
        return isInSplitSystemGroup(record) || !Objects.equals(record.getProductGroup(), smartphones)
                && PlusSignMatcher.endsWithFormerEnergyClass(record.getModelIdentifier());
    }

    private PlusSignMatcher.Reading plusSignReading(String name, EprelProduct record, Product product,
            VerticalConfig vertical)
    {
        String supplier = record.getSupplierOrTrademark();
        return PlusSignMatcher.read(name, supplier, product.getOfferNames(), plusSignReferences(product),
                () -> PlusSignMatcher.endsWithPlusWord(record.getModelIdentifier())
                        || plusSignModels(name, true, supplier, vertical).anyMatch(PlusSignMatcher::endsWithPlusWord));
    }

    private static List<String> plusSignReferences(Product product)
    {
        return Stream.of(Stream.ofNullable(product.provenModel()), product.getAkaModels().stream(),
                product.getExternalIds().getMpn().stream()).flatMap(references -> references).toList();
    }

    /**
     * Tells whether the product reads as the other model of the record, with or without its final "+": a merchant
     * reference does not bring back a record {@link #settlePlusSign} refuses.
     */
    private boolean isOtherPlusSignModel(Product product, EprelProduct record, VerticalConfig vertical)
    {
        String name = PlusSignMatcher.name(record.getModelIdentifier(), record.getSupplierOrTrademark());
        if (name == null || !apiProperties.getEprelMatching().isPlusSignGuard() || hasNoPlusSign(record))
        {
            return false;
        }
        return plusSignReading(name, record, product, vertical) == (PlusSignMatcher.isPlus(record.getModelIdentifier())
                ? PlusSignMatcher.Reading.PLAIN : PlusSignMatcher.Reading.PLUS);
    }

    /** The record of the supplier with the same name, with or without its final "+", that no GTIN contradicts. */
    private Optional<EprelProduct> otherPlusSignRecord(String name, boolean plus, String supplier, Product product,
            VerticalConfig vertical)
    {
        String compactSupplier = ProductModelCandidateHelper.compactModel(supplier);
        if (compactSupplier == null)
        {
            return Optional.empty();
        }
        ReferenceMatcher.CandidateView<EprelProduct> view = candidateView(vertical);
        Long productGtin = ReferenceMatcher.numericGtin(product.gtin());
        return plusSignModels(name, plus, supplier, vertical)
                .flatMap(model -> eprelSearchService.searchByExactModel(model, vertical.getEprelGroupNames()).stream())
                .filter(record -> compactSupplier.equals(
                        ProductModelCandidateHelper.compactModel(record.getSupplierOrTrademark())))
                .filter(record -> !ReferenceMatcher.hasConflictingGtin(productGtin, record, view))
                .max(candidatePreference(vertical));
    }

    /** The EPREL models of the supplier with this name, with or without a final "+". */
    private Stream<String> plusSignModels(String name, boolean plus, String supplier, VerticalConfig vertical)
    {
        String compactSupplier = ProductModelCandidateHelper.compactModel(supplier);
        return compactSupplier == null ? Stream.empty()
                : brandModels(supplier, compactSupplier, vertical.getEprelGroupNames()).stream()
                        .filter(model -> PlusSignMatcher.isPlus(model) == plus
                                && name.equals(PlusSignMatcher.name(model, supplier)));
    }

    /** The names of {@code eprel-matching.brand-suppliers} of a brand given in compact form. */
    private List<String> brandSupplierNames(String compactBrand)
    {
        Map<String, List<String>> table = apiProperties.getEprelMatching().getBrandSuppliers();
        if (compactBrand == null || table == null)
        {
            return List.of();
        }
        return table.entrySet().stream()
                .filter(entry -> compactBrand.equals(ProductModelCandidateHelper.compactModel(entry.getKey())))
                .flatMap(entry -> entry.getValue() == null ? Stream.<String>empty() : entry.getValue().stream())
                .filter(Objects::nonNull)
                .toList();
    }

    /**
     * Matches a smartphone left without match by a deterministic reference (GOU-4047), see
     * {@link SmartphoneReferenceMatcher}: the Samsung code of its labels gives the {@code /DS} record, else the record
     * without suffix; the commercial name its titles put after a brand of {@code eprel-matching.commercial-name-brands}
     * gives the record of that model. The catalogue brand must name the brand, the supplier must be the brand in
     * compact form, and the records must name no other GTIN. Among them, {@link #candidatePreference} decides.
     *
     * @param product product being completed
     * @param vertical vertical whose EPREL groups contain {@code eprel-matching.smartphone-reference-group}
     * @return the record, or empty without catalogue brand, without reference or when several are named
     */
    private Optional<EprelProduct> selectSmartphoneReference(Product product, VerticalConfig vertical)
    {
        String brand = titleRuleBrand(product);
        if (StringUtils.isBlank(brand))
        {
            return Optional.empty();
        }
        EprelMatchingProperties matching = apiProperties.getEprelMatching();
        List<String> groups = List.of(matching.getSmartphoneReferenceGroup());
        String supplier;
        SmartphoneReferenceMatcher.Outcome outcome;
        List<String> models;
        if (namesSupplier(brand, SAMSUNG))
        {
            supplier = SAMSUNG;
            List<String> labels = Stream.concat(catalogueReferences(product, true),
                    product.getOfferNames() == null ? Stream.empty() : product.getOfferNames().stream()).toList();
            outcome = SmartphoneReferenceMatcher.samsungCode(labels);
            models = outcome.matched() ? List.of(outcome.model() + "/DS", outcome.model()) : List.of();
        }
        else
        {
            supplier = matching.getCommercialNameBrands().stream().filter(name -> namesSupplier(brand, name))
                    .findFirst().orElse(null);
            if (supplier == null)
            {
                return Optional.empty();
            }
            List<String> brandModels = brandModels(supplier, ProductModelCandidateHelper.compactModel(supplier),
                    groups);
            outcome = SmartphoneReferenceMatcher.commercialName(supplier, product.getOfferNames(), brandModels);
            String compactNamed = ProductModelCandidateHelper.compactModel(outcome.model());
            models = brandModels.stream()
                    .filter(model -> outcome.matched()
                            && compactNamed.equals(ProductModelCandidateHelper.compactModel(model)))
                    .toList();
        }
        if (!outcome.matched())
        {
            logger.info("No EPREL smartphone reference of brand {} kept for {}: {}", supplier, product,
                    outcome.reason());
            return Optional.empty();
        }
        String compactSupplier = ProductModelCandidateHelper.compactModel(supplier);
        ReferenceMatcher.CandidateView<EprelProduct> view = candidateView(vertical);
        Long productGtin = ReferenceMatcher.numericGtin(product.gtin());
        for (String model : models)
        {
            String compactModel = ProductModelCandidateHelper.compactModel(model);
            Optional<EprelProduct> selected = eprelSearchService.searchByExactModel(model, groups).stream()
                    .filter(Objects::nonNull)
                    .filter(candidate -> compactModel.equals(
                            ProductModelCandidateHelper.compactModel(candidate.getModelIdentifier())))
                    .filter(candidate -> compactSupplier.equals(
                            ProductModelCandidateHelper.compactModel(candidate.getSupplierOrTrademark())))
                    .filter(candidate -> !ReferenceMatcher.hasConflictingGtin(productGtin, candidate, view))
                    .max(candidatePreference(vertical));
            if (selected.isPresent())
            {
                logger.info("EPREL {} ({}) matched {} by its smartphone reference {}: {}",
                        selected.get().getEprelRegistrationNumber(), selected.get().getModelIdentifier(), product,
                        outcome.model(), outcome.reason());
                return selected;
            }
        }
        logger.info("No EPREL record left for smartphone reference {} of brand {} of {}", outcome.model(), supplier,
                product);
        return Optional.empty();
    }

    /**
     * Returns the EPREL records of another model whose exact model is another code of the product (GOU-4178).
     * A merchant code of the previous generation ({@code 24115RA8EG}, Redmi Note 14 Pro+) beside the code of the
     * product ({@code 2510ERA8BG}, Note 15 Pro+) must not give whichever record the search finds first. A record
     * whose model starts with the selected model, or the other way round ({@code /DS}, {@code -FR}), or of the same
     * model core is the same model; a record of an incompatible brand does not conflict. A unit of the selected
     * record ({@code 1U25S2SM1FA} of {@code AS25S2SF1FA-BH / 1U25S2SM1FA}, also registered alone) is the product
     * itself, not another model (GOU-4229).
     *
     * @param product product being completed
     * @param selected record found by a model reference
     * @param vertical vertical giving the EPREL groups
     * @return the records of other models the codes of the product name, empty without conflict
     */
    private List<EprelProduct> conflictingRecords(Product product, EprelProduct selected, VerticalConfig vertical)
    {
        String selectedModel = ProductModelCandidateHelper.compactModel(selected.getModelIdentifier());
        if (selectedModel == null)
        {
            return List.of();
        }
        List<EprelProduct> conflicting = new ArrayList<>();
        List<String> selectedUnits = selectedUnits(selected);
        String brand = product.isBrandOnlyFromEprel() ? null : product.brand();
        for (String code : productCodes(product))
        {
            String compact = ProductModelCandidateHelper.compactModel(code);
            if (isSameModel(compact, selectedModel)
                    || selectedUnits.stream().anyMatch(unit -> isSameModel(compact, unit)))
            {
                continue;
            }
            for (EprelProduct other : eprelSearchService.searchByExactModel(code, vertical.getEprelGroupNames()))
            {
                String otherModel = ProductModelCandidateHelper.compactModel(other.getModelIdentifier());
                boolean sameCore = other.getProductModelCoreId() != null
                        && other.getProductModelCoreId().equals(selected.getProductModelCoreId());
                if (otherModel != null && !isSameModel(otherModel, selectedModel) && !sameCore
                        && hasCompatibleBrand(brand, other, List.of(code), vertical))
                {
                    conflicting.add(other);
                }
            }
        }
        return conflicting;
    }

    /**
     * Settles a conflict between the codes of the product by its offer titles (GOU-5939): the record found stays when
     * more titles name its model than any model in conflict ({@code F84B15WHS}), the record of another code replaces it
     * when its model is the most named ({@code RB440N4BWE} beside {@code RB440N4BCE}). A tie, or no model named,
     * leaves no match.
     *
     * @param product product being completed
     * @param selected record found by a model reference
     * @param vertical vertical giving the EPREL groups
     * @return {@code selected} itself without conflict or when the titles confirm it, another record, or empty
     */
    private Optional<EprelProduct> settleConflictingCodes(Product product, EprelProduct selected,
            VerticalConfig vertical)
    {
        List<EprelProduct> conflicting = conflictingRecords(product, selected, vertical);
        if (conflicting.isEmpty())
        {
            return Optional.of(selected);
        }
        String selectedModel = ProductModelCandidateHelper.compactModel(selected.getModelIdentifier());
        Map<String, Set<String>> formsByModel = new LinkedHashMap<>();
        formsByModel.put(selectedModel, new HashSet<>(selectedUnits(selected)));
        Stream.concat(Stream.of(selected), conflicting.stream()).map(EprelProduct::getModelIdentifier)
                .forEach(model -> formsByModel
                        .computeIfAbsent(ProductModelCandidateHelper.compactModel(model), key -> new HashSet<>())
                        .add(ProductModelCandidateHelper.compactModel(SharedModelCodes.withoutArticleNumber(model))));
        Map<String, Integer> titles = titlesByModel(product.getOfferNames(), formsByModel);
        Optional<String> mostNamed = mostNamed(titles);
        logger.info("EPREL {} ({}) of {} in conflict with the codes of EPREL {}, offer titles by model {}: {} kept",
                selected.getEprelRegistrationNumber(), selected.getModelIdentifier(), product,
                registrationNumbers(conflicting), titles, mostNamed.orElse("none"));
        if (mostNamed.isEmpty() || mostNamed.get().equals(selectedModel))
        {
            return mostNamed.map(model -> selected);
        }
        ReferenceMatcher.CandidateView<EprelProduct> view = candidateView(vertical);
        Long productGtin = ReferenceMatcher.numericGtin(product.gtin());
        boolean unitSoldAlone = isUnitSoldAlone(product.getOfferNames());
        return conflicting.stream()
                .filter(record -> mostNamed.get().equals(
                        ProductModelCandidateHelper.compactModel(record.getModelIdentifier())))
                .filter(record -> !ReferenceMatcher.hasConflictingGtin(productGtin, record, view))
                .filter(record -> !(unitSoldAlone && isInSplitSystemGroup(record)))
                .max(candidatePreference(vertical));
    }

    /**
     * Counts the offer titles that name each model, by one of its compact forms. A form inside a longer one the title
     * also holds is not named by it: "CI 3E7L0W2" names {@code CI3E7L0W2}, not {@code CI3E7L0W}.
     */
    private static Map<String, Integer> titlesByModel(Collection<String> offerNames,
            Map<String, Set<String>> formsByModel)
    {
        Map<String, Integer> titles = new LinkedHashMap<>();
        formsByModel.keySet().forEach(model -> titles.put(model, 0));
        Stream<String> compactTitles = offerNames == null ? Stream.empty()
                : offerNames.stream().map(ProductModelCandidateHelper::compactModel).filter(Objects::nonNull);
        compactTitles.forEach(title ->
        {
            List<String> named = formsByModel.values().stream().flatMap(Set::stream).filter(title::contains).toList();
            formsByModel.forEach((model, forms) ->
            {
                if (forms.stream().anyMatch(form -> named.contains(form) && named.stream()
                        .noneMatch(other -> other.length() > form.length() && other.contains(form))))
                {
                    titles.merge(model, 1, Integer::sum);
                }
            });
        });
        return titles;
    }

    /** The model named by strictly more titles than each other one, empty on a tie or when none is named. */
    private static Optional<String> mostNamed(Map<String, Integer> titlesByModel)
    {
        int most = titlesByModel.values().stream().max(Integer::compare).orElse(0);
        List<String> models = titlesByModel.entrySet().stream().filter(entry -> entry.getValue() == most)
                .map(Map.Entry::getKey).toList();
        return most > 0 && models.size() == 1 ? Optional.of(models.getFirst()) : Optional.empty();
    }

    /**
     * Returns the compact units of a split record, its model cut at {@link #CODE_SEPARATOR}
     * ({@code AS25S2SF1FA-BH / 1U25S2SM1FA}), kept from {@value #MIN_CONFLICTING_CODE_LENGTH} characters; empty for a
     * record of one unit.
     */
    private static List<String> selectedUnits(EprelProduct selected)
    {
        String[] units = CODE_SEPARATOR.split(selected.getModelIdentifier().trim());
        if (units.length < 2)
        {
            return List.of();
        }
        return Arrays.stream(units)
                .map(ProductModelCandidateHelper::compactModel)
                .filter(unit -> unit != null && unit.length() >= MIN_CONFLICTING_CODE_LENGTH)
                .toList();
    }

    /**
     * Returns the codes of the product: model, alternate models and MPN, split at commas, semicolons and spaced
     * slashes ({@code 2510ERA8BG, MZB0MI4EU}), kept when they hold a letter and a digit in at least
     * {@value #MIN_CONFLICTING_CODE_LENGTH} compact characters. The SKU is left out: marketplaces put their offer
     * numbers there.
     */
    private List<String> productCodes(Product product)
    {
        Map<String, String> codes = new LinkedHashMap<>();
        Stream.concat(catalogueReferences(product, false),
                        product.getAkaModels() == null ? Stream.empty() : product.getAkaModels().stream())
                .filter(Objects::nonNull)
                .flatMap(reference -> Arrays.stream(CODE_SEPARATOR.split(reference)))
                .map(String::trim)
                .filter(code -> CONFLICTING_CODE.matcher(code).matches())
                .forEach(code -> codes.putIfAbsent(ProductModelCandidateHelper.compactModel(code), code));
        codes.remove(null);
        return codes.entrySet().stream()
                .filter(entry -> entry.getKey().length() >= MIN_CONFLICTING_CODE_LENGTH)
                .map(Map.Entry::getValue).toList();
    }

    /** Whether one compact model starts with the other: the same model, with or without a suffix. */
    private static boolean isSameModel(String left, String right)
    {
        return left == null || right == null || left.startsWith(right) || right.startsWith(left);
    }

    /**
     * Matches a product left without match by every other rule to the EPREL record of its curated table entry
     * (GOU-4048): the record of the registration number, in the EPREL groups of the vertical and not withdrawn.
     *
     * @param entry table entry of the product
     * @param product product being completed
     * @param vertical vertical giving the EPREL groups
     * @return the record, or empty when absent
     */
    private Optional<EprelProduct> selectCuratedMatch(EprelCuratedMatchTable.Entry entry, Product product,
            VerticalConfig vertical)
    {
        Optional<EprelProduct> selected = eprelSearchService
                .searchByRegistrationNumber(entry.eprelRegistrationNumber(), vertical.getEprelGroupNames())
                .stream().filter(Objects::nonNull).findFirst();
        if (selected.isEmpty())
        {
            logger.warn("No EPREL record {} for the curated match of {}: withdrawn or out of the groups {}",
                    entry.eprelRegistrationNumber(), product, vertical.getEprelGroupNames());
        }
        else
        {
            logger.info("EPREL {} ({}) matched {} by the curated table, verified by {} ({})",
                    selected.get().getEprelRegistrationNumber(), selected.get().getModelIdentifier(), product,
                    entry.verifier(), entry.source());
        }
        return selected;
    }

    /**
     * Returns the curated table entry of the product, when the source is on and the entry's EPREL group is one of
     * the vertical: its GTIN, else its catalogue brand with one of its model candidates.
     */
    private Optional<EprelCuratedMatchTable.Entry> curatedEntry(VerticalConfig vertical, Product product)
    {
        if (!apiProperties.getEprelMatching().isCuratedMatches() || vertical == null
                || vertical.getEprelGroupNames() == null)
        {
            return Optional.empty();
        }
        String brand = product.isBrandOnlyFromEprel() ? null : product.brand();
        return curatedTable().find(product.gtin(), brand, modelCandidates(product))
                .filter(entry -> vertical.getEprelGroupNames().contains(entry.productGroup()));
    }

    /**
     * Returns the model of the EPREL record the product holds from the curated table (GOU-4195): the record of its
     * table match (trace present), or the record its table entry gives when a rule matched it by a model learned
     * from an earlier table match. Before GOU-4195, the aggregation added the record model to the product after a
     * table match, and the rule by model found the record again before the table: turning the table off or
     * removing the entry removed nothing. The aggregation elects the record brand too, which stays once the record
     * is removed. A record naming the product's GTIN is left out: the GTIN rule proves it.
     *
     * @param vertical the vertical, giving the table entry
     * @param product the product
     * @return the record model, empty when the product holds no record from the table
     */
    private Optional<String> curatedRecordModel(VerticalConfig vertical, Product product)
    {
        EprelProduct eprel = product.getEprelDatas();
        if (eprel == null || StringUtils.isBlank(eprel.getModelIdentifier()) || hasSameGtin(product.gtin(), eprel))
        {
            return Optional.empty();
        }
        if (product.getDatasourceCodes().containsKey(CURATED_MATCH_CODE))
        {
            return Optional.of(eprel.getModelIdentifier());
        }
        return curatedEntry(vertical, product)
                .filter(entry -> entry.eprelRegistrationNumber().equals(eprel.getEprelRegistrationNumber()))
                .map(entry -> eprel.getModelIdentifier());
    }

    /**
     * Whether the model the product shows from its table entry is no longer the one of the entry (GOU-5429): entry
     * without model any more or with another one, or a product without model whose entry gives one.
     */
    private boolean isCuratedModelOutdated(VerticalConfig vertical, Product product)
    {
        String expected = curatedEntry(vertical, product).map(EprelCuratedMatchTable.Entry::displayModel).orElse(null);
        return product.provenModel() == null && !Objects.equals(product.model(), expected);
    }

    /** Whether the product holds the model, as canonical or alternate model, in its EPREL storage form. */
    private static boolean holdsModel(Product product, String model)
    {
        String stored = ProductModelCandidateHelper.cleanForStorage(model, ModelCandidateSource.EPREL);
        return stored != null && Stream.concat(Stream.ofNullable(product.provenModel()), product.getAkaModels().stream())
                .map(ProductModelCandidateHelper::cleanForStorage)
                .anyMatch(stored::equals);
    }

    /** The table at {@code eprel-matching.curated-matches-location}, loaded again when the location changes. */
    private EprelCuratedMatchTable curatedTable()
    {
        String location = apiProperties.getEprelMatching().getCuratedMatchesLocation();
        LoadedCuratedTable loaded = loadedCuratedTable;
        if (loaded == null || !Objects.equals(loaded.location(), location))
        {
            loaded = new LoadedCuratedTable(location, StringUtils.isBlank(location) ? EprelCuratedMatchTable.empty()
                    : EprelCuratedMatchTable.load(location));
            loadedCuratedTable = loaded;
        }
        return loaded.table();
    }

    private record LoadedCuratedTable(String location, EprelCuratedMatchTable table)
    {
    }

    /**
     * Returns the distinct EPREL models the brand registers in the groups, kept in memory for
     * {@code eprel-matching.title-reference-cache-hours}. A brand with more records than
     * {@code eprel-matching.title-reference-brand-model-limit} gives no model, as a failed read, which is not kept.
     */
    private List<String> brandModels(String brand, String compactBrand, List<String> groups)
    {
        return brandModelsAndCodes(brand, compactBrand, groups).models();
    }

    private BrandModels brandModelsAndCodes(String brand, String compactBrand, List<String> groups)
    {
        EprelMatchingProperties matching = apiProperties.getEprelMatching();
        BrandModelsKey key = new BrandModelsKey(compactBrand, groups == null ? List.of() : List.copyOf(groups));
        long now = clock.millis();
        long maxAge = matching.getTitleReferenceCacheHours() * HOUR_MS;
        BrandModels cached = brandModelCache.get(key);
        if (cached != null && now - cached.loadedAt() <= maxAge)
        {
            return cached;
        }
        if (brandModelCache.size() >= BRAND_MODEL_CACHE_SWEEP_SIZE)
        {
            brandModelCache.values().removeIf(entry -> now - entry.loadedAt() > maxAge);
        }
        List<String> spellings = Stream.concat(Stream.of(brand.trim(), ProductModelCandidateHelper.normalizePhrase(brand),
                compactBrand), brandSupplierNames(compactBrand).stream()).filter(Objects::nonNull).distinct().toList();
        Set<String> suppliers = brandSupplierForms(brand, compactBrand);
        Optional<List<EprelProduct>> records;
        try
        {
            records = eprelSearchService.searchModelsBySupplier(spellings, key.groups(),
                    matching.getTitleReferenceBrandModelLimit());
        }
        catch (RuntimeException e)
        {
            // A fallback rule: a failed read leaves the product to the other rules and is retried next time.
            failedBrandModelReads.increment();
            logger.warn("EPREL models of brand {} in {} not read: {}", brand, key.groups(), e.getMessage());
            return new BrandModels(List.of(), SharedModelCodes.NONE, now);
        }
        List<String> models = records
                .map(list -> list.stream()
                        .filter(Objects::nonNull)
                        .filter(record -> suppliers.contains(
                                ProductModelCandidateHelper.compactModel(record.getSupplierOrTrademark())))
                        .map(EprelProduct::getModelIdentifier)
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList())
                .orElse(List.of());
        BrandModels loaded = new BrandModels(models, SharedModelCodes.of(models), now);
        brandModelCache.put(key, loaded);
        return loaded;
    }

    /**
     * Returns the codes that several EPREL models of the brand share in the groups of the vertical
     * (GOU-4943), see {@link SharedModelCodes}. None without brand, when the rule is off, or for a vertical of split
     * systems: a unit belongs to several systems there, which {@link #narrowSplitSystems} settles. A brand borrowed
     * from the EPREL record counts: these codes only remove evidence.
     */
    private SharedModelCodes sharedCodes(String brand, VerticalConfig vertical)
    {
        EprelMatchingProperties matching = apiProperties.getEprelMatching();
        String compactBrand = ProductModelCandidateHelper.compactModel(brand);
        List<String> groups = vertical == null ? null : vertical.getEprelGroupNames();
        if (!matching.isSharedCodeGuard() || compactBrand == null || groups == null || groups.isEmpty()
                || groups.stream().anyMatch(matching.getSplitSystemGroups()::contains))
        {
            return SharedModelCodes.NONE;
        }
        return brandModelsAndCodes(brand, compactBrand, groups).sharedCodes();
    }

    /** The EPREL models that carry a shared code of the product, in any of its references. */
    private Set<String> sharedCodeModels(Product product, SharedModelCodes codes)
    {
        return catalogueReferences(product, true).flatMap(reference -> codes.models(reference).stream())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * Returns the only model, among those that carry a shared code of the product, that its offer titles name in full,
     * article number left out: "Valberg Wd 12814 A/e W566c" names {@code 10012651 WD 12814 A/E W566C}. Empty when the
     * titles name none, or several (the same model under two article numbers included).
     */
    private Optional<String> titledSharedCodeModel(Product product, String brand, VerticalConfig vertical,
            Set<String> models)
    {
        EprelMatchingProperties matching = apiProperties.getEprelMatching();
        Map<String, String> byCompactModel = new LinkedHashMap<>();
        models.forEach(model -> byCompactModel.putIfAbsent(ProductModelCandidateHelper.compactModel(model), model));
        TitleReferenceMatcher matcher = new TitleReferenceMatcher(matching.getTitleReferenceShortModelLength(),
                vertical.getEprelGroupNames().contains(matching.getSmartphoneReferenceGroup()));
        String named = matcher.onlyNamed(brand, product.getOfferNames(),
                byCompactModel.values().stream().map(SharedModelCodes::withoutArticleNumber).toList())
                .map(ProductModelCandidateHelper::compactModel).orElse(null);
        List<String> titled = byCompactModel.values().stream()
                .filter(model -> named != null && named.equals(ProductModelCandidateHelper.compactModel(
                        SharedModelCodes.withoutArticleNumber(model))))
                .toList();
        if (titled.size() > 1)
        {
            logger.info("Titles of {} name several EPREL models {}", product, titled);
        }
        return titled.size() == 1 ? Optional.of(titled.getFirst()) : Optional.empty();
    }

    /**
     * Returns the canonical and alternate models of the product that are the EPREL model of its brand carrying one of
     * its shared codes, when nothing else proves them (GOU-4943): the offer titles do not name that model alone, and
     * no other reference of the product holds it without its article number. Such a model was learned from an earlier
     * match. None when the GTIN proves the EPREL record of the product.
     */
    private List<String> unprovenModels(VerticalConfig vertical, Product product)
    {
        if (product.getEprelDatas() != null && hasSameGtin(product.gtin(), product.getEprelDatas()))
        {
            return List.of();
        }
        Set<String> models = sharedCodeModels(product, sharedCodes(product.brand(), vertical));
        if (models.isEmpty())
        {
            return List.of();
        }
        Map<String, String> byCompactModel = new LinkedHashMap<>();
        models.forEach(model -> byCompactModel.putIfAbsent(ProductModelCandidateHelper.compactModel(model), model));
        String titled = titledSharedCodeModel(product, product.brand(), vertical, models)
                .map(ProductModelCandidateHelper::compactModel).orElse(null);
        return Stream.concat(Stream.ofNullable(product.provenModel()),
                product.getAkaModels() == null ? Stream.empty() : product.getAkaModels().stream())
                .filter(held -> {
                    String compact = ProductModelCandidateHelper.compactModel(held);
                    return byCompactModel.containsKey(compact) && !compact.equals(titled)
                            && !hasOtherReferenceOf(product, held, byCompactModel);
                })
                .distinct().toList();
    }

    /**
     * Whether a reference of the product holds the model without its article number, and a source gave it, not the EPREL
     * record: an MPN, which no EPREL match writes (GOU-4964), or another reference written otherwise ({@code CH3E7F0S}
     * for {@code CH 3E7F0S}). Another EPREL model of the shared codes is no such reference.
     */
    private boolean hasOtherReferenceOf(Product product, String held, Map<String, String> modelsByCompactModel)
    {
        String compactHeld = ProductModelCandidateHelper.compactModel(held);
        String model = ProductModelCandidateHelper.compactModel(
                SharedModelCodes.withoutArticleNumber(modelsByCompactModel.get(compactHeld)));
        String spelling = StringUtils.normalizeSpace(held);
        Set<String> mpns = product.getExternalIds() == null || product.getExternalIds().getMpn() == null ? Set.of()
                : product.getExternalIds().getMpn();
        return Stream.concat(mpns.stream(), catalogueReferences(product, true)
                .filter(reference -> !StringUtils.normalizeSpace(reference).equalsIgnoreCase(spelling)))
                .map(ProductModelCandidateHelper::compactModel)
                .filter(Objects::nonNull)
                .anyMatch(reference -> reference.contains(model)
                        && (reference.equals(compactHeld) || !modelsByCompactModel.containsKey(reference)));
    }

    /**
     * Matches a product whose references hold a code shared by several EPREL models of its brand to the only one its
     * offer titles name (GOU-4943), see {@link #titledSharedCodeModel}. The records of that model must name no other
     * GTIN; among them, {@link #candidatePreference} decides. A brand no catalogue source gives must be named by a
     * title.
     *
     * @param product product being completed
     * @param brand brand of the product, or EPREL supplier for a product without brand
     * @param vertical vertical giving the EPREL groups
     * @return the record, or empty without shared code, without model named or when several are
     */
    private Optional<EprelProduct> selectSharedCodeReference(Product product, String brand, VerticalConfig vertical)
    {
        Set<String> models = sharedCodeModels(product, sharedCodes(brand, vertical));
        boolean catalogueBrand = StringUtils.isNotBlank(product.brand()) && !product.isBrandOnlyFromEprel();
        Optional<String> titled = models.isEmpty() || !(catalogueBrand || titlesName(product, brand)) ? Optional.empty()
                : titledSharedCodeModel(product, brand, vertical, models);
        if (titled.isEmpty())
        {
            return Optional.empty();
        }
        String compactBrand = ProductModelCandidateHelper.compactModel(brand);
        ReferenceMatcher.CandidateView<EprelProduct> view = candidateView(vertical);
        Long productGtin = ReferenceMatcher.numericGtin(product.gtin());
        String compactModel = ProductModelCandidateHelper.compactModel(titled.get());
        // By prefix: EPREL keeps the trailing spaces of some models ("10001405 12S47 D KAD929C ").
        Optional<EprelProduct> selected = eprelSearchService
                .searchByModelPrefix(titled.get(), vertical.getEprelGroupNames()).stream()
                .filter(Objects::nonNull)
                .filter(candidate -> compactModel.equals(
                        ProductModelCandidateHelper.compactModel(candidate.getModelIdentifier())))
                .filter(candidate -> compactBrand.equals(
                        ProductModelCandidateHelper.compactModel(candidate.getSupplierOrTrademark())))
                .filter(candidate -> !ReferenceMatcher.hasConflictingGtin(productGtin, candidate, view))
                .max(candidatePreference(vertical));
        selected.ifPresent(record -> logger.info("EPREL {} ({}) matched {}: the only model of its shared codes its "
                + "titles name", record.getEprelRegistrationNumber(), record.getModelIdentifier(), product));
        return selected;
    }

    /**
     * Whether more offer titles name the model of the titled record, article number left out, than the model of the
     * record found. A title naming the record found does not count for the other ({@code CI 3E7L0W2}, {@code CI 3E7L0W}).
     */
    private boolean namedMore(Product product, EprelProduct titled, EprelProduct found)
    {
        String titledModel = ProductModelCandidateHelper.compactModel(
                SharedModelCodes.withoutArticleNumber(titled.getModelIdentifier()));
        String foundModel = ProductModelCandidateHelper.compactModel(
                SharedModelCodes.withoutArticleNumber(found.getModelIdentifier()));
        List<String> others = product.getOfferNames().stream().map(ProductModelCandidateHelper::compactModel)
                .filter(title -> title != null && !title.contains(foundModel)).toList();
        return others.stream().filter(title -> title.contains(titledModel)).count()
                > product.getOfferNames().size() - others.size();
    }

    /**
     * Brand the title rules read: the catalogue brand, or the one of the attached record when a title names it
     * (GOU-4964). The brand of a product sold by one merchant leaves no trace in {@code akaBrands}: once a record of
     * that brand is attached, it looks borrowed from EPREL. Without this, the title rule that found the record no longer
     * ran at the next search, and the product lost it.
     */
    private String titleRuleBrand(Product product)
    {
        return product.isBrandOnlyFromEprel() && !titlesName(product, product.brand()) ? null : product.brand();
    }

    private boolean titlesName(Product product, String brand)
    {
        String normalizedBrand = ProductModelCandidateHelper.normalizePhrase(brand);
        return normalizedBrand != null && product.getOfferNames() != null && product.getOfferNames().stream()
                .map(ProductModelCandidateHelper::normalizePhrase)
                .anyMatch(title -> title != null && containsWholePhrase(title, normalizedBrand));
    }

    /**
     * Checks the record found for a product without brand, whose shared codes are not known before the record gives
     * its supplier (GOU-4943): a record that only such a code proves is replaced by the one the titles name, or left.
     */
    private Optional<EprelProduct> withoutSharedCodeEvidence(EprelProduct selected, Product product,
            List<String> modelCandidates, VerticalConfig vertical)
    {
        String supplier = selected.getSupplierOrTrademark();
        SharedModelCodes codes = sharedCodes(supplier, vertical);
        List<String> proofs = codes.withoutSharedCodes(modelCandidates);
        if (proofs.size() == modelCandidates.size() || getModelEvidenceScore(selected, proofs) > 0)
        {
            return Optional.of(selected);
        }
        logger.info("Leaving EPREL {} ({}) of {}: only a code shared by several models proves it",
                selected.getEprelRegistrationNumber(), selected.getModelIdentifier(), product);
        return selectSharedCodeReference(product, supplier, vertical);
    }

    private record BrandModelsKey(String compactBrand, List<String> groups)
    {
    }

    private record BrandModels(List<String> models, SharedModelCodes sharedCodes, long loadedAt)
    {
    }

    /**
     * Returns the canonical and alternate models of the product that are the code of another model than the one its
     * offer titles all name (GOU-4854), see {@link EprelModelAliasTable#contradictedCodes}. None when the GTIN proves
     * the EPREL record of the product: titles do not outweigh it.
     */
    private List<String> contradictedModels(VerticalConfig vertical, Product product)
    {
        if (vertical == null || vertical.getEprelModelAliases().isEmpty()
                || (product.getEprelDatas() != null && hasSameGtin(product.gtin(), product.getEprelDatas())))
        {
            return List.of();
        }
        List<String> codes = new ArrayList<>();
        codes.add(product.provenModel());
        codes.addAll(product.getAkaModels() == null ? Set.of() : product.getAkaModels());
        return vertical.getEprelModelAliases().stream()
                .flatMap(table -> table.contradictedCodes(product.brand(), product.getOfferNames(), codes).stream())
                .distinct()
                .toList();
    }

    /**
     * Appends the EPREL model resolved by the vertical's model alias tables (Apple: "iPhone 15 Plus" gives
     * {@code A3094}) to the model candidates.
     *
     * <p>The resolved model goes last, so a model code supplied by a feed keeps priority; the EPREL search still
     * tries every exact candidate before any prefix or contains strategy.
     *
     * @param vertical vertical holding the alias tables
     * @param product product being completed
     * @param models product model candidates
     * @return the candidates, with the resolved EPREL model appended when it is new
     */
    private List<String> withEprelModelAlias(VerticalConfig vertical, Product product, List<String> models)
    {
        if (vertical == null || vertical.getEprelModelAliases().isEmpty())
        {
            return models;
        }
        List<String> labels = new ArrayList<>(product.getOfferNames() == null ? Set.of() : product.getOfferNames());
        labels.add(product.provenModel());
        labels.addAll(product.getAkaModels() == null ? Set.of() : product.getAkaModels());
        if (product.getExternalIds() != null && product.getExternalIds().getMpn() != null)
        {
            labels.addAll(product.getExternalIds().getMpn());
        }
        for (EprelModelAliasTable table : vertical.getEprelModelAliases())
        {
            Optional<String> resolved = table.excludes(product.gtin()) ? Optional.empty()
                    : table.resolveEprelModel(product.brand(), labels);
            if (resolved.isEmpty())
            {
                continue;
            }
            String compactResolved = ProductModelCandidateHelper.compactModel(resolved.get());
            if (models.stream()
                    .anyMatch(model -> Objects.equals(ProductModelCandidateHelper.compactModel(model), compactResolved)))
            {
                return models;
            }
            logger.info("EPREL model alias {} ({}) resolved for {}", resolved.get(), table.getBrand(), product);
            List<String> extended = new ArrayList<>(models);
            extended.add(resolved.get());
            return extended;
        }
        return models;
    }

    /**
     * Checks whether EPREL and product GTINs are the same numeric value.
     *
     * @param productGtin product GTIN
     * @param candidate EPREL candidate
     * @return true when both sides expose the same GTIN
     */
    private boolean hasSameGtin(String productGtin, EprelProduct candidate) {
        Long productNumericGtin = numericValue(productGtin);
        if (productNumericGtin == null || candidate == null) {
            return false;
        }
        if (productNumericGtin.equals(candidate.getNumericGtin())) {
            return true;
        }
        return productNumericGtin.equals(numericValue(candidate.getGtinIdentifier()));
    }

    /**
     * Checks whether the catalogue brand is compatible with the EPREL supplier, or equivalent to it on an equal
     * model (GOU-3280).
     *
     * <p>EPREL registers a product under the brand printed on it ({@code AEG}, {@code Balay}, {@code Rosieres}),
     * while the catalogue brand is often the one of its group, rewritten by the vertical {@code brandsAlias}
     * ({@code Electrolux}, {@code Bosch}, {@code Candy}), or the one of a marketplace seller. Such a brand is
     * accepted only when the EPREL model equals a product model (evidence score 3): an identical reference, not
     * the brand, proves the product. See {@link #isEquivalentBrand}.
     *
     * @param brand catalogue brand
     * @param candidate EPREL candidate
     * @param modelCandidates product model labels
     * @param vertical vertical giving the brand aliases
     * @return true when the brands are compatible, or equivalent with an equal model
     */
    private boolean hasCompatibleBrand(String brand, EprelProduct candidate, List<String> modelCandidates,
            VerticalConfig vertical) {
        if (hasCompatibleBrand(brand, candidate)) {
            return true;
        }
        if (!apiProperties.getEprelMatching().isBrandEquivalenceOnEqualModel()
                || getModelEvidenceScore(candidate, modelCandidates) < EQUAL_MODEL_SCORE
                || !isEquivalentBrand(brand, candidate.getSupplierOrTrademark(), vertical)) {
            return false;
        }
        BRAND_EQUIVALENCE_LOGGER.info("EPREL supplier {} of {} accepted for brand {} on an equal model, vertical {}",
                candidate.getSupplierOrTrademark(), candidate.getEprelRegistrationNumber(), brand,
                vertical == null ? null : vertical.getId());
        return true;
    }

    /**
     * Checks whether a catalogue brand and an EPREL supplier name the same manufacturer (GOU-3280): equal in compact
     * form ({@code De'Longhi} / {@code DELONGHI}), equal once the vertical {@code brandsAlias} applied
     * ({@code AEG} → {@code Electrolux}), in the same {@code eprel-matching.brand-groups} entry (a supplier such as
     * {@code HOTPOINT/ARISTON} counts each of its brands), or a catalogue brand listed in
     * {@code eprel-matching.placeholder-brands}.
     *
     * @param brand catalogue brand
     * @param supplier EPREL supplier or trademark
     * @param vertical vertical giving the brand aliases
     * @return true when both name the same manufacturer
     */
    boolean isEquivalentBrand(String brand, String supplier, VerticalConfig vertical) {
        String compactBrand = ProductModelCandidateHelper.compactModel(brand);
        if (compactBrand == null || StringUtils.isBlank(supplier)) {
            return false;
        }
        EprelMatchingProperties matching = apiProperties.getEprelMatching();
        if (matching.getPlaceholderBrands().stream().anyMatch(placeholder -> matchesBrandPattern(compactBrand, placeholder))) {
            return true;
        }
        Map<String, String> aliases = vertical == null ? Map.of() : vertical.getBrandsAlias();
        Set<String> brandKeys = brandKeys(brand, aliases);
        Set<String> supplierKeys = brandKeys(supplier, aliases);
        if (supplierKeys.stream().anyMatch(brandKeys::contains)) {
            return true;
        }
        return matching.getBrandGroups().stream()
                .map(group -> group.stream().map(ProductModelCandidateHelper::compactModel)
                        .filter(Objects::nonNull).toList())
                .anyMatch(group -> brandKeys.stream().anyMatch(group::contains)
                        && supplierKeys.stream().anyMatch(group::contains));
    }

    /**
     * Compact forms of a brand: the brand, each brand of a composite name ({@code HOTPOINT/ARISTON}), and their
     * canonical brand through the vertical aliases.
     */
    private static Set<String> brandKeys(String brand, Map<String, String> aliases) {
        Set<String> keys = new HashSet<>();
        List<String> names = new ArrayList<>();
        names.add(brand);
        names.addAll(List.of(brand.split("/")));
        for (String name : names) {
            String trimmed = name.trim();
            Optional.ofNullable(ProductModelCandidateHelper.compactModel(trimmed)).ifPresent(keys::add);
            String canonical = aliases == null ? null : aliases.get(trimmed.toUpperCase());
            Optional.ofNullable(ProductModelCandidateHelper.compactModel(canonical)).ifPresent(keys::add);
        }
        return keys;
    }

    private static boolean matchesBrandPattern(String compactBrand, String pattern) {
        boolean prefix = pattern.endsWith("*");
        String compactPattern = ProductModelCandidateHelper.compactModel(prefix ? pattern.substring(0, pattern.length() - 1) : pattern);
        if (compactPattern == null) {
            return false;
        }
        return prefix ? compactBrand.startsWith(compactPattern) : compactBrand.equals(compactPattern);
    }

    /**
     * Checks whether the catalogue brand is compatible with the EPREL supplier.
     *
     * @param brand catalogue brand
     * @param candidate EPREL candidate
     * @return true when the brand is blank or matches the EPREL supplier
     */
    private boolean hasCompatibleBrand(String brand, EprelProduct candidate) {
        return namesSupplier(brand, candidate == null ? null : candidate.getSupplierOrTrademark());
    }

    /**
     * Checks whether the catalogue brand and the EPREL supplier contain one another as whole words
     * ({@code DOOGEE OFFICIAL STORE} names {@code DOOGEE}).
     *
     * @param brand catalogue brand
     * @param supplier EPREL supplier or trademark
     * @return true when the brand is blank or names the supplier
     */
    private boolean namesSupplier(String brand, String supplier) {
        String normalizedBrand = ProductModelCandidateHelper.normalizePhrase(brand);
        String normalizedSupplier = ProductModelCandidateHelper.normalizePhrase(supplier);
        if (normalizedBrand == null) {
            return true;
        }
        if (normalizedSupplier == null) {
            return false;
        }
        return containsWholePhrase(normalizedSupplier, normalizedBrand)
                || containsWholePhrase(normalizedBrand, normalizedSupplier);
    }

    /**
     * Scores how explicitly the product model labels name an EPREL model, see
     * {@link ReferenceMatcher#modelEvidenceScore}.
     *
     * @param candidate EPREL candidate
     * @param modelCandidates product model labels
     * @return the score, 0 without evidence
     */
    private int getModelEvidenceScore(EprelProduct candidate, List<String> modelCandidates)
    {
        return ReferenceMatcher.modelEvidenceScore(candidate == null ? null : candidate.getModelIdentifier(),
                modelCandidates, apiProperties.getEprelMatching().isShortWordEvidenceGuard());
    }

    private boolean containsWholePhrase(String container, String contained) {
        return (" " + container + " ").contains(" " + contained + " ");
    }

    private Long numericValue(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Long.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Resolves the most recent EPREL version when the current entry is not the latest.
     *
     * @param eprelData current EPREL payload
     * @param vertical vertical configuration used to filter EPREL categories
     * @return most recent EPREL payload when available
     */
    private EprelProduct resolveLatestVersion(EprelProduct eprelData, VerticalConfig vertical) {
        if (eprelData == null || Boolean.TRUE.equals(eprelData.getLastVersion())) {
            return eprelData;
        }
        Long modelCoreId = eprelData.getProductModelCoreId();
        if (modelCoreId == null) {
            logger.info("EPREL model {} flagged as non-latest without model core id", eprelData.getEprelRegistrationNumber());
            return eprelData;
        }
        List<EprelProduct> versions = eprelSearchService.searchByProductModelCoreId(
                modelCoreId, vertical.getEprelGroupNames());
        Optional<EprelProduct> latest = versions.stream()
                .filter(Objects::nonNull)
                .max((left, right) -> compareVersionId(left, right));
        if (latest.isPresent() && latest.get() != eprelData) {
            logger.info("Using EPREL latest version {} instead of {}", latest.get().getEprelRegistrationNumber(),
                    eprelData.getEprelRegistrationNumber());
            return latest.get();
        }
        return eprelData;
    }

    /**
     * Compares EPREL versions using version identifiers when available.
     *
     * @param left first EPREL product
     * @param right second EPREL product
     * @return comparison result
     */
    private int compareVersionId(EprelProduct left, EprelProduct right) {
        Long leftVersion = left == null ? null : left.getVersionId();
        Long rightVersion = right == null ? null : right.getVersionId();
        if (leftVersion == null && rightVersion == null) {
            return 0;
        }
        if (leftVersion == null) {
            return -1;
        }
        if (rightVersion == null) {
            return 1;
        }
        return leftVersion.compareTo(rightVersion);
    }

	private Set<DataFragment> getEprelAttributesFragments(Product data, VerticalConfig vertical) {
		Set<DataFragment> fragment = new HashSet<>();

		if (null != data.getEprelDatas()) {

			Map<String, Object> chars = data.getEprelDatas().getCategorySpecificAttributes();

			DataFragment df = initDataFragment(data);
			addCategoryAttributes(df, chars, "");
			addCoreEprelAttributes(df, data.getEprelDatas());
			addOvenEnergyConsumption(df, data, chars);
			fragment.add(df);

		}

		return fragment;
	}

	private void addCategoryAttributes(DataFragment df, Map<String, Object> attributes, String prefix) {
		if (attributes == null) {
			return;
		}
		for (Entry<String, Object> caracteristic : attributes.entrySet()) {
			String attributeKey = prefix.isEmpty() ? caracteristic.getKey() : prefix + "-" + caracteristic.getKey();
			addAttributeValue(df, attributeKey, caracteristic.getValue());
		}
	}

	private void addAttributeValue(DataFragment df, String attributeKey, Object value) {
		if (value == null) {
			return;
		}
		if (value instanceof Map<?, ?> mapValue) {
			for (Entry<?, ?> entry : mapValue.entrySet()) {
				Object entryKey = entry.getKey();
				if (entryKey != null) {
					String childKey = attributeKey + "-" + entryKey.toString();
					addAttributeValue(df, childKey, entry.getValue());
				}
			}
		} else if (value instanceof Collection<?> collectionValue) {
			int index = 0;
			for (Object element : collectionValue) {
				addAttributeValue(df, attributeKey + "[" + index + "]", element);
				index++;
			}
		} else if (value.getClass().isArray()) {
			int length = Array.getLength(value);
			for (int index = 0; index < length; index++) {
				addAttributeValue(df, attributeKey + "[" + index + "]", Array.get(value, index));
			}
		} else {
			// EPREL publishes language-neutral parameter values under a stable parameter
			// identifier. Stamping them with a serving-domain language would be a
			// fabrication, and the Icecat feature id slot is left null because EPREL
			// identifiers are not Icecat identifiers.
			df.addAttribute(attributeKey, value.toString(), SourcedAttribute.UNDETERMINED_LANGUAGE, null);
		}
	}

	private void addCoreEprelAttributes(DataFragment dataFragment, EprelProduct eprelProduct) {
		addAttributeValue(dataFragment, "energyClass", eprelProduct.getEnergyClass());
		addAttributeValue(dataFragment, "energyClassImage", eprelProduct.getEnergyClassImage());
		addBatteryEnduranceCycles(dataFragment, eprelProduct.getCategorySpecificAttributes());
	}

	/**
	 * EPREL publishes {@code batteryEnduranceInCycles} in hundreds of cycles (20 stands for the 2,000 cycles of
	 * the information sheet). Emits the real number of cycles under {@code batteryEnduranceCycles}; the raw key
	 * stays unmapped. An absent or unreadable value emits nothing (absence is not zero).
	 */
	void addBatteryEnduranceCycles(DataFragment dataFragment, Map<String, Object> attributes) {
		if (attributes == null || attributes.get("batteryEnduranceInCycles") == null) {
			return;
		}
		try {
			BigDecimal hundreds = new BigDecimal(attributes.get("batteryEnduranceInCycles").toString().trim());
			if (hundreds.signum() > 0) {
				addAttributeValue(dataFragment, "batteryEnduranceCycles",
						hundreds.multiply(BigDecimal.valueOf(100)).stripTrailingZeros().toPlainString());
			}
		} catch (NumberFormatException e) {
			// unreadable value: left missing
		}
	}

	/**
	 * Emits the consumption kept from the first cavity of an oven record ({@link OvenCavityEnergy#keptConsumptionKwh})
	 * under {@link #OVEN_CONSUMPTION_ATTRIBUTE}. Without a kept value, the attribute an earlier record left on the
	 * product is removed: no stale consumption survives an inconsistent declaration. The product stores it under its
	 * normalized name ({@link IdHelper#normalizeAttributeName}), as {@link DataFragment#addAttribute} names it.
	 */
	void addOvenEnergyConsumption(DataFragment dataFragment, Product data, Map<String, Object> attributes) {
		if (!hasOvenCavities(attributes)) {
			return;
		}
		Double kwh = ((List<?>) attributes.get("cavities")).getFirst() instanceof Map<?, ?> cavity
				? OvenCavityEnergy.keptConsumptionKwh(cavity)
				: null;
		if (kwh == null) {
			data.getAttributes().getAll().remove(IdHelper.normalizeAttributeName(OVEN_CONSUMPTION_ATTRIBUTE));
			return;
		}
		addAttributeValue(dataFragment, OVEN_CONSUMPTION_ATTRIBUTE, BigDecimal.valueOf(kwh).toPlainString());
	}

	private static boolean hasOvenCavities(Map<String, Object> attributes) {
		return attributes != null && attributes.get("cavities") instanceof List<?> cavities && !cavities.isEmpty();
	}

	private DataFragment initDataFragment(Product data) {
		DataFragment df = new DataFragment();
		df.setDatasourceName(EPREL_DS_NAME);
		df.setDatasourceConfigName(EPREL_DS_NAME);
		df.setLastIndexationDate(System.currentTimeMillis());
		df.addReferentielAttribute(ReferentielKey.GTIN, String.valueOf(data.getId()));
		return df;
	}

}
