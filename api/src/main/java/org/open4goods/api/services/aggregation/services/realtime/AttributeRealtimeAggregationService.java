package org.open4goods.api.services.aggregation.services.realtime;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Predicate;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.services.aggregation.AbstractAggregationService;
import org.open4goods.api.services.aggregation.services.realtime.parser.EmptyValuePlaceholders;
import org.open4goods.api.services.completion.EprelCompletionService;
import org.open4goods.api.services.reference.ModelFamilyResolution;
import org.open4goods.api.services.reference.ModelFamilyResolver;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.commons.exceptions.AggregationSkipException;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.icecat.util.IcecatConstants;
import org.open4goods.model.attribute.Attribute;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.attribute.SourcableAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.exceptions.ResourceNotFoundException;
import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.Product;
import org.open4goods.model.util.ManufacturerPartNumbers;
import org.open4goods.model.util.ProductModelCandidateHelper;
import org.open4goods.model.util.ProductModelCandidateHelper.ModelCandidateSource;
import org.open4goods.model.util.ProductModelCandidateHelper.TitleModelExtraction;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.matrix.AttributeGovernance;
import org.open4goods.model.vertical.matrix.MatrixStatus;
import org.open4goods.model.vertical.matrix.SourceClass;
import org.open4goods.model.vertical.matrix.SourceKind;
import org.open4goods.model.vertical.AttributeParser;
import org.open4goods.model.vertical.AttributeTitleExtractionConfig;
import org.open4goods.model.vertical.AttributeTitleExtractionConfig.TitleValueSelection;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalConfig.NumericBoundsConfig;
import org.open4goods.model.vertical.referential.IcecatFeatureReferential;
import org.open4goods.verticals.SourceClassResolver;
import org.slf4j.Logger;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Metrics;

/**
 * Merges, parses, and normalises product attributes from incoming
 * {@link DataFragment}s and from Icecat taxonomy data.
 *
 * <p>Responsibilities:
 * <ul>
 *   <li>Applies attribute exclusions defined in the vertical configuration.</li>
 *   <li>Resolves and deduplicates brand names using alias/exclusion rules.</li>
 *   <li>Extracts manufacturer model numbers from offer titles when no explicit
 *       model attribute is present.</li>
 *   <li>Classifies raw attributes as features or indexed numeric attributes.</li>
 *   <li>Parses numeric attribute values (with unit conversion) and stores them
 *       in the product's {@code indexed} map for downstream scoring.</li>
 *   <li>Reads a numeric attribute that no datasource gave from the offer titles,
 *       when its configuration has a {@code titleExtraction} block.</li>
 *   <li>Derives the value of an attribute that no datasource gave from other
 *       attributes, merchant categories and offer titles, when its configuration
 *       has a {@code valueDerivation} block or {@code valueDerivations}; a value
 *       read in a merchant category or a numeric range replaces the value of the
 *       datasources its entry lists in {@code overridesSources} or
 *       {@code overridesSourceClasses}.</li>
 *   <li>Merges descriptions from all datasources into the product.</li>
 * </ul>
 *
 * <p>Attribute exclusions in {@code onProduct} scan the product attribute map on
 * every sanitisation pass, even when neither the attributes nor the vertical
 * exclusion set changed: an indexed product may still carry an attribute that was
 * excluded after its ingestion. Skipping this pass needs a marker stamped on the
 * product (version or hash of the vertical exclusions) and a cleanup of the
 * existing products; without it, stale excluded attributes would stay.
 */
public class AttributeRealtimeAggregationService extends AbstractAggregationService {

	private static final String WARRANTY_KEY = "WARRANTY";

	/** Durations, in years, an EPREL warranty is compared with (GOU-5122). */
	public static final Set<String> SUPPORT_DURATION_KEYS = Set.of("MINGUARANTEEDSUPPORTYEARS",
			"MINAVAILABILITYSOFTWAREUPDATESYEARS", "MINAVAILABILITYSPAREPARTSYEARS");

	private static final Pattern NUMERIC_EXTRACT_PATTERN =
			Pattern.compile("[-+]?\\d+(?:[.,]\\d+)?");
	/**
	 * Space-grouped thousands as written in the raw value: a group of 1 to 3 digits, not preceded by a digit or a
	 * decimal separator, followed by groups of exactly 3 digits, each after a space, a no-break space, a thin space
	 * or a narrow no-break space. Same rule as {@code WeightParser}.
	 */
	private static final Pattern THOUSANDS_PATTERN =
			Pattern.compile("(?<![\\d.,])\\d{1,3}(?:[ \u00a0\u2009\u202f]\\d{3})+(?!\\d)");
	private static final Pattern NUMBER_WITH_UNIT_PATTERN =
			Pattern.compile("\\s*([-+]?\\d+(?:[.,]\\d+)?)\\s*(\\p{L}+)\\s*");
	private static final Pattern THOUSANDS_SEPARATOR_PATTERN = Pattern.compile("[ \u00a0\u2009\u202f]");
	/**
	 * Order in which merged sources are handed to a custom parser: trusted datasources first, as in
	 * {@link SourcableAttribute#bestValue()}, then by datasource name and value, so that a parser breaking ties by
	 * iteration order elects the same value whatever the order the raw attributes were visited in.
	 */
	private static Comparator<SourcedAttribute> mergedSourceOrder(List<String> priority) {
		return Comparator
				.comparingInt((SourcedAttribute source) -> SourcableAttribute.trustedSourcePriority(source.getDataSourcename(), priority))
				.thenComparing(SourcedAttribute::getDataSourcename, Comparator.nullsLast(Comparator.naturalOrder()))
				.thenComparing(SourcedAttribute::getValue, Comparator.nullsLast(Comparator.naturalOrder()));
	}
	/**
	 * A power written with its unit: number (space-grouped thousands such as "1 200", comma or point decimal,
	 * optionally spaced as in "0, 3") followed by W, kW or mW, or by an energy per hour (kWh/h, kWh/60 min, Wh/h),
	 * which is a power: 0.85 kWh/h is 850 W.
	 */
	private static final Pattern POWER_PATTERN = Pattern.compile(
			"(?i)([-+]?\\d+(?:[\\s\u00a0\u202f]\\d{3}(?!\\d))*(?:\\s*[.,]\\s*\\d+)?)\\s*"
					+ "(k?wh\\s*/\\s*(?:60\\s*min|heure|h)|kilowatts?|kw|milliwatts?|mw|watts?|w)(?![\\p{L}\\d])");
	/** An energy (Wh, kWh, MWh, per year or per cycle included), which is not a power. */
	private static final Pattern ENERGY_PATTERN = Pattern.compile("(?i)\\d\\s*[km]?wh(?!\\p{L})");
	/** A number alone, without a unit. */
	private static final Pattern BARE_NUMBER_PATTERN = Pattern.compile("\\s*[-+]?\\d+(?:[.,]\\d+)?\\s*");
	private static final Pattern EMPTY_VALUE_SEPARATOR_PATTERN =
			Pattern.compile("[()_./-]+");
	/** Values meaning that the attribute is absent, compared after {@link #EMPTY_VALUE_SEPARATOR_PATTERN}. */
	private static final Set<String> EMPTY_VALUES = EmptyValuePlaceholders.with("false", "null");
	private static final Pattern PARENTHESIS_CONTENT_PATTERN =
			Pattern.compile("\\(.*?\\)");
	private static final Pattern QUOTE_MARK_PATTERN =
			Pattern.compile("[\u201c\u201d\"\u00b4\u2019]|\u2019\u2019|\u00b4\u00b4");

	/** Datasource name of an indexed value read from the offer titles. */
	public static final String OFFER_NAMES_DATASOURCE = "offerNames";
	/** A word of a title, for the ignored words of a title extraction. */
	private static final Pattern TITLE_WORD_PATTERN = Pattern.compile("[\\p{L}\\d]+");
	/** What separates two values offered as alternatives in a title: a slash, with optional spaces ("256 Go/512 Go"). */
	private static final Pattern TITLE_ALTERNATIVE_SEPARATOR = Pattern
			.compile("[\\s\\u00a0\\u202f]*/[\\s\\u00a0\\u202f]*");
	/** Compiled {@code titleExtraction.patterns}, by expression. */
	private static final Map<String, Pattern> TITLE_PATTERNS = new ConcurrentHashMap<>();

	private final BrandService brandService;
	private final IcecatFeatureResolver featureResolver;

	/** Laptop families of the titles, model of a product without reference (GOU-4688). */
	private final ModelFamilyResolver familyResolver = new ModelFamilyResolver();

	/** Micrometer counter of the values outside {@code range} or {@code allowedValues} of a matrix (ADR 0024). */
	public static final String REJECTED_METRIC = "nudger.attributes.rejected";
	/** {@code reason} tag of a value outside {@code range}. */
	static final String RANGE_REASON = "range";
	/** {@code reason} tag of a value outside {@code allowedValues}. */
	static final String ALLOWED_VALUES_REASON = "allowedValues";

	/** Values rejected by the matrix of their vertical (ADR 0024), by source class. */
	private final Map<String, LongAdder> rejectedValuesBySource = new ConcurrentHashMap<>();

	private final MeterRegistry meterRegistry;

	private final SourceClassResolver sourceClassResolver;

	/**
	 * Builds the realtime attribute aggregation service.
	 *
	 * @param brandService    brand alias/exclusion service
	 * @param logger          logger dedicated to aggregation diagnostics
	 * @param featureResolver Icecat feature-name resolver
	 * @param sourceClassResolver source class of a datasource, the declared reference datasets included
	 */
	public AttributeRealtimeAggregationService(final BrandService brandService, final Logger logger,
			final IcecatFeatureResolver featureResolver, final SourceClassResolver sourceClassResolver) {
		this(brandService, logger, featureResolver, sourceClassResolver, Metrics.globalRegistry);
	}

	/**
	 * Builds the realtime attribute aggregation service.
	 *
	 * @param brandService    brand alias/exclusion service
	 * @param logger          logger dedicated to aggregation diagnostics
	 * @param featureResolver Icecat feature-name resolver
	 * @param sourceClassResolver source class of a datasource, the declared reference datasets included
	 * @param meterRegistry   registry of {@link #REJECTED_METRIC}; the global one, which Spring Boot feeds, by default
	 */
	public AttributeRealtimeAggregationService(final BrandService brandService, final Logger logger,
			final IcecatFeatureResolver featureResolver, final SourceClassResolver sourceClassResolver,
			final MeterRegistry meterRegistry) {
		super(logger);
		this.brandService = brandService;
		this.featureResolver = featureResolver;
		this.sourceClassResolver = sourceClassResolver;
		this.meterRegistry = meterRegistry;
	}

	@Override
	public void onProduct(Product data, VerticalConfig vConf) throws AggregationSkipException {

		//////////////////////////////////////////
		// Cleaning attributes that must be discarded
		//////////////////////////////////////////

		// Remove excluded attributes. This is intentionally repeated until product
		// sanitisation can be tied to a vertical-config version/hash; otherwise old
		// products can retain attributes excluded after their first ingestion.
		Set<String> exclusions = vConf.getAttributesConfig().getExclusions();
		if (exclusions != null && !exclusions.isEmpty()) {
			data.getAttributes().getAll().keySet().removeAll(exclusions);
		}

		// Drops the categories, titles and seller names stored as MPN before GOU-3843
		if (data.getExternalIds() != null && data.getExternalIds().getMpn() != null) {
			data.getExternalIds().getMpn().removeIf(mpn -> !ManufacturerPartNumbers.isPlausible(mpn));
		}

		/////////////////////////////////////////////////
		// Cleaning brands
		// NOTE : Should be disabled after recovery batch, but need to be run each time
		///////////////////////////////////////////////// to
		// take in account modifications of configurable brandAlias() and
		///////////////////////////////////////////////// brandExclusions()
		/////////////////////////////////////////////////

		String actualBrand = data.brand();
		Map<String, String> akaBrands = new HashMap<>(data.getAkaBrands());

		// The stored map is cleared, not Product.akaBrands() which is a filtered copy: every alternate
		// brand is then re-offered below with the current exclusions and aliases.
		data.getAttributes().getReferentielAttributes().remove(ReferentielKey.BRAND);
		data.getAkaBrands().clear();

		// EPREL is the most trusted brand evidence, so it is offered first and takes the
		// referentiel slot when present. It is contributed through addBrand like every
		// other source: exclusions and aliases still apply and no write bypasses election.
		// A record naming another GTIN does not name the brand (GOU-3106): it was found by
		// model label and may belong to a reseller (Telcos s. r. o. registers "iPhone 15 128 GB").
		if (data.getEprelDatas() != null && !data.isEprelGtinConflicting()) {
			data.addBrand(EprelCompletionService.EPREL_DS_NAME,
					resolveBrandName(data.getEprelDatas().getSupplierOrTrademark(), vConf), vConf.getBrandsExclusion(),
					vConf.getBrandsAlias());
		}
		String eprelBrand = data.brand();

		// NOTE : No datasource for first, cause first will be set as referentiel brand
		data.addBrand(null, resolveBrandName(actualBrand, vConf), vConf.getBrandsExclusion(), vConf.getBrandsAlias());

		// The EPREL entry is derived from the current EPREL record above, never carried over.
		akaBrands.entrySet().stream()
				.filter(e -> !EprelCompletionService.EPREL_DS_NAME.equals(e.getKey()))
				.forEach(e -> {
			data.addBrand(e.getKey(), resolveBrandName(e.getValue(), vConf), vConf.getBrandsExclusion(), vConf.getBrandsAlias());
		});

		// The EPREL brand keeps its precedence; any other elected brand gives way to a reviewed one (GOU-4052).
		if (StringUtils.isBlank(eprelBrand)) {
			preferReviewedBrand(data);
		}

		// The model the curated table gives a product without model competes with no other (GOU-5429): it is written again
		// below, while its match stays and no other model is found.
		String curatedModel = data.forgetCuratedModel();

		// A brand that publishes no model reference: the stored model and the alternate ones are fragments of titles or
		// merchant fields, the model just declared by a fragment included. Only the EPREL record and the laptop family
		// below give a model (GOU-5187).
		boolean noModelReference = vConf.publishesNoModelReference(data.brand());
		if (noModelReference && data.forgetAllModels()) {
			dedicatedLogger.info("Models removed from {}: {} publishes no model reference", data, data.brand());
		}

		// A family written as model by an earlier pass gives way to the model rules, and to a reference found since
		// (GOU-4688): it is written again below when the product still has no model.
		if (data.forgetModelFamily()) {
			dedicatedLogger.info("Model family removed from the model of {}", data);
		}

		// A technical token stored as model by an earlier pass (DDR5-SDRAM, 802.11AX, I5-6300U) gives way to the
		// best alternate model, or leaves the product without model (GOU-4316).
		if (data.forgetTechnicalModel()) {
			dedicatedLogger.info("Technical token removed from the model of {}", data);
		}

		// The EPREL model identifier is a strong candidate, but it is elected by
		// addModel rather than written straight into the referentiel attributes.
		// The record of a curated table match gives no model (GOU-4195): the rule by
		// model would find it again before the table, and the match could no longer be
		// removed by turning the table off or removing its entry. Same for the record a
		// merchant reference names (GOU-5915).
		if (data.getEprelDatas() != null && !data.getDatasourceCodes().containsKey(Product.EPREL_CURATED_MATCH_CODE)
				&& !data.getDatasourceCodes().containsKey(Product.EPREL_MERCHANT_REFERENCE_CODE)) {
			data.addModel(data.getEprelDatas().getModelIdentifier(), ModelCandidateSource.EPREL);
			// The record attached to the product may register a model the storage rules reject (C69, 02428): taken
			// as is, before the titles, when the vertical allows it (GOU-4248).
			if (vConf.isEprelRecordModelAsIs() && data.adoptEprelRecordModel()) {
				dedicatedLogger.info("Model {} of {} taken as is from its EPREL record", data.model(), data);
			}
		}

		// Adding model from title
		if (!noModelReference) {
			extractModelFromTitles(data);
		}

		// No reference: the laptop family of the titles, when the vertical allows it (GOU-4688)
		if (vConf.isModelFamilyAsModelFallback()) {
			adoptModelFamily(data);
		}

		if (data.getEprelDatas() != null && data.getDatasourceCodes().containsKey(Product.EPREL_CURATED_MATCH_CODE)
				&& data.adoptCuratedModel(curatedModel)) {
			dedicatedLogger.info("Model {} of {} kept from its curated EPREL match", data.model(), data);
		}

		// The Icecat resolver matches on the attribute label alone, so it is only asked
		// about attributes Icecat actually asserted. An EPREL or merchant field whose
		// label happens to look like an Icecat feature keeps its own identifiers, and a
		// non-Icecat attribute that acquired taxonomy ids in an earlier pass loses them.
		// Attribute names often repeat across products; avoid resolving the same name
		// twice in this product pass when aliases point to the same raw attribute.
		Map<String, Set<Integer>> taxonomyByAttributeName = new HashMap<>();
		data.getAttributes().getAll().values().forEach(a -> {
			if (!hasIcecatSource(a)) {
				a.setIcecatTaxonomyIds(new HashSet<>());
				return;
			}
			Set<Integer> icecatTaxonomyIds = taxonomyByAttributeName.computeIfAbsent(a.getName(),
					featureResolver::resolveFeatureName);
			if (!icecatTaxonomyIds.isEmpty()) {
				dedicatedLogger.info("Found icecat taxonomy for {} : {}", a.getName(), icecatTaxonomyIds);
				a.setIcecatTaxonomyIds(icecatTaxonomyIds);
			}
		});

		///////////////////////////////////////////////////
		// Extracting indexed attributes
		//////////////////////////////////////////////////
		AttributesConfig attributesConfig = vConf.getAttributesConfig();

		Map<String, IndexedAttribute> indexed = new HashMap<>();
		long electedAt = System.currentTimeMillis();

		for (RawCandidate candidate : withCombinedFlags(data.getAttributes().getAll().values(), attributesConfig)) {

			AttributeConfig attrConfig = candidate.config();
			ProductAttribute attr = withoutRejectedSources(
					withoutExcludedSources(candidate.attr(), attrConfig), attrConfig, vConf, data.getId());
			if (attr != null) {
				attr = withoutLowEprelWarranty(attr, attrConfig, vConf);
			}
			if (attr != null && checksEprelWarranty(attrConfig, vConf)) {
				attr = withoutEprelWarrantyEqualToSupport(attr, attrConfig, vConf,
						eprelSupportYears(data, attributesConfig, vConf));
			}

			// We have a "raw" attribute that matches an aggregationconfig
			if (attrConfig != null && attr != null) {

				try {

					// Applying parsing rule
					String cleanedValue = parseAttributeValue(attr, attrConfig, vConf);

					if (StringUtils.isEmpty(cleanedValue)) {
						if (isKnownEmptyAttributeValue(attr.getValue())) {
							dedicatedLogger.debug("Ignoring empty indexed attribute value {}:{}", attrConfig.getKey(),
									attr.getValue());
						} else {
							dedicatedLogger.warn("Empty indexed attribute value {}:{}", attrConfig.getKey(),
									attr.getValue());
						}
						continue;
					}

					IndexedAttribute indexedAttr = indexed.get(attrConfig.getKey());
					if (indexedAttr != null) {
						dedicatedLogger.info("Duplicate attribute candidate for indexation, for GTIN : {} and attrs {}",
								data.getId(), attrConfig.getKey());
						if (!cleanedValue.equals(indexedAttr.getValue())) {
							dedicatedLogger.debug("Value mismatch for attribute {} : {}<>{}", attr.getName(),
									cleanedValue, indexedAttr.getValue());
						}
					} else {
						indexedAttr = new IndexedAttribute(attrConfig.getKey(), cleanedValue);
					}

					mergeSourcesAndRefreshValue(indexedAttr, attr, attrConfig, vConf);
					indexedAttr.setProvenance(AttributeProvenance.of(indexedAttr, attrConfig, data,
							sourceClassResolver, null, electedAt));
					indexed.put(attrConfig.getKey(), indexedAttr);

				} catch (ValidationException e) {
					dedicatedLogger.warn("Attribute parsing fail for matched attribute {} of {}: {}", attrConfig.getKey(),
							data.getId(), e.getMessage());
				} catch (Exception e) {
					dedicatedLogger.error("Unexpected attribute parsing fail for matched attribute {}", attrConfig.getKey(), e);
				}
			}
		}

		// An attribute that no datasource gave can be read from the offer titles (GOU-3033), one vote per merchant of
		// the current offers (GOU-4036)
		if (attributesConfig.getConfigs() != null) {
			for (AttributeConfig attrConfig : attributesConfig.getConfigs()) {
				if (attrConfig.getTitleExtraction() == null || indexed.containsKey(attrConfig.getKey())
						|| !admitsProducer(attrConfig, SourceKind.TITLE_RULES)) {
					continue;
				}
				IndexedAttribute fromTitles = admittedProduced(
						extractFromTitles(data, attrConfig, vConf),
						SourceClass.of(SourceKind.TITLE_RULES), attrConfig, vConf, data.getId());
				if (fromTitles != null) {
					dedicatedLogger.info("{} of {} read from offer titles: {}", attrConfig.getKey(), data.getId(),
							fromTitles.getValue());
					fromTitles.setProvenance(AttributeProvenance.of(fromTitles, attrConfig, data, sourceClassResolver,
							SourceClass.of(SourceKind.TITLE_RULES), electedAt));
					indexed.put(attrConfig.getKey(), fromTitles);
				}
			}
			// Or derived from other attributes, merchant categories and offer titles (GOU-3349)
			for (AttributeConfig attrConfig : attributesConfig.getConfigs()) {
				if (attrConfig.valueDerivationEntries().isEmpty() || indexed.containsKey(attrConfig.getKey())
						|| !admitsProducer(attrConfig, SourceKind.COMPUTED)) {
					continue;
				}
				IndexedAttribute derived = admittedProduced(
						AttributeValueDerivation.derive(data, attrConfig, attributesConfig, indexed),
						SourceClass.of(SourceKind.COMPUTED), attrConfig, vConf, data.getId());
				if (derived != null) {
					dedicatedLogger.info("{} of {} derived: {} from {}", attrConfig.getKey(), data.getId(),
							derived.getValue(), derived.getSource());
					derived.setProvenance(AttributeProvenance.of(derived, attrConfig, data, sourceClassResolver,
							SourceClass.of(SourceKind.COMPUTED), electedAt));
					indexed.put(attrConfig.getKey(), derived);
				}
			}
			// A derived value read in a merchant category or a numeric range replaces the value of the datasources its
			// entry overrides (GOU-4448, GOU-4505), never one also carried by another datasource
			for (AttributeConfig attrConfig : attributesConfig.getConfigs()) {
				if (!AttributeValueDerivation.hasOverriddenSources(attrConfig) || !indexed.containsKey(attrConfig.getKey())
						|| !admitsProducer(attrConfig, SourceKind.COMPUTED)) {
					continue;
				}
				IndexedAttribute replaced = indexed.get(attrConfig.getKey());
				IndexedAttribute derived = admittedProduced(
						AttributeValueDerivation.overriding(data, attrConfig, attributesConfig, indexed,
								sourceClassResolver),
						SourceClass.of(SourceKind.COMPUTED), attrConfig, vConf, data.getId());
				if (derived != null) {
					dedicatedLogger.info("{} of {} overrides {} from {}: {} from {}", attrConfig.getKey(), data.getId(),
							replaced.getValue(), replaced.getSource().stream()
									.map(source -> source.getDataSourcename() + "=" + source.getValue()).toList(),
							derived.getValue(), derived.getSource());
					derived.setProvenance(AttributeProvenance.of(derived, attrConfig, data, sourceClassResolver,
							SourceClass.of(SourceKind.COMPUTED), electedAt));
					indexed.put(attrConfig.getKey(), derived);
				}
			}
		}

		removeValuesNotAboveTheirReference(indexed, vConf, data.getId());

		// Replacing all previously indexed
		data.getAttributes().setIndexed(indexed);

		///////////////////////////////////////////
		// Setting excluded state
		//////////////////////////////////////////

		updateExcludeStatus(data, vConf);

	}

	/**
	 * Leaves out the values below or equal to the one of their reference attribute
	 * ({@code parsers.ignoredUnlessAbove}, GOU-5744).
	 * Runs once every attribute is elected, so that the result does not depend on the order they are read in. The raw
	 * attributes are not modified.
	 */
	private void removeValuesNotAboveTheirReference(Map<String, IndexedAttribute> indexed, VerticalConfig vConf,
			Long productId) {
		if (vConf.getParsers() == null) {
			return;
		}
		vConf.getParsers().getIgnoredUnlessAbove().forEach((key, referenceKey) -> {
			IndexedAttribute attribute = indexed.get(key);
			IndexedAttribute reference = indexed.get(referenceKey);
			if (attribute != null && attribute.getNumericValue() != null && reference != null
					&& reference.getNumericValue() != null
					&& attribute.getNumericValue() <= reference.getNumericValue()) {
				indexed.remove(key);
				dedicatedLogger.info("{} of {} left out: {} is not above {} {}", key, productId, attribute.getValue(),
						referenceKey, reference.getValue());
			}
		});
	}

	/**
	 * Resolves the configurations of each raw attribute, then replaces the yes/no flags listed in the
	 * {@code parser.flagValues} of their configuration by one attribute per configuration (GOU-3031). Without it, each
	 * flag of EPREL ({@code CLIMATECLASSN}, {@code CLIMATECLASSST}...) is parsed alone, "true" is rejected and the
	 * indexed attribute keeps a single source per datasource, so one flag hides the others.
	 * <p>
	 * An Icecat feature listed by several configurations gives one candidate to each (GOU-3950). In a {@code governed}
	 * matrix, the Icecat
	 * features of a key come in the order of its {@code sources}: the first one that gives a value wins, the next
	 * ones share its datasource and are not added. The other candidates keep their order.
	 * <p>
	 * The value of a brand site (ADR 0028) is a candidate of its own, even under a name another source uses: a value
	 * that does not parse then drops neither the other sources nor the brand.
	 *
	 * @param rawAttributes    raw attributes of the product
	 * @param attributesConfig attribute configurations of the vertical
	 * @return each attribute to aggregate with a configuration it resolves to
	 */
	private static List<RawCandidate> withCombinedFlags(Collection<ProductAttribute> rawAttributes,
			AttributesConfig attributesConfig) {
		List<RawCandidate> candidates = new ArrayList<>();
		Map<AttributeConfig, List<ProductAttribute>> flagsByConfig = new LinkedHashMap<>();
		for (ProductAttribute raw : rawAttributes) {
			ProductAttribute brandValue = brandValue(raw);
			if (brandValue != null) {
				for (AttributeConfig attrConfig : brandConfigs(brandValue, attributesConfig)) {
					candidates.add(new RawCandidate(brandValue, attrConfig, Integer.MAX_VALUE));
				}
			}
			ProductAttribute attr = brandValue == null ? raw : withoutBrandValue(raw);
			if (attr == null) {
				continue;
			}
			for (AttributeConfig attrConfig : attributesConfig.resolveAllFromProductAttribute(attr)) {
				if (flagValue(attrConfig, attr.getName()) != null) {
					flagsByConfig.computeIfAbsent(attrConfig, ignored -> new ArrayList<>()).add(attr);
				} else {
					candidates.add(new RawCandidate(attr, attrConfig, icecatRank(icecatFeature(attr, attrConfig), attrConfig)));
				}
			}
		}
		flagsByConfig.forEach((attrConfig, flags) -> {
			ProductAttribute combined = combinedFlags(flags, attrConfig);
			if (combined != null) {
				candidates.add(new RawCandidate(combined, attrConfig, Integer.MAX_VALUE));
			}
		});
		candidates.sort(Comparator.comparingInt(RawCandidate::rank));
		return candidates;
	}

	/** @return the part of a raw attribute read on a brand site, {@code null} without any */
	private static ProductAttribute brandValue(ProductAttribute raw) {
		return raw.getSource().stream().anyMatch(AttributeRealtimeAggregationService::isBrandSite)
				? copyKeeping(raw, null, AttributeRealtimeAggregationService::isBrandSite)
				: null;
	}

	/** @return the part of a raw attribute given by the other sources, {@code null} without any */
	private static ProductAttribute withoutBrandValue(ProductAttribute raw) {
		return copyKeeping(raw, null, source -> !isBrandSite(source));
	}

	private static boolean isBrandSite(SourcedAttribute source) {
		return SourceClassResolver.MANUFACTURER_DATASOURCE.equals(source.getDataSourcename());
	}

	/**
	 * The brand files name the catalogue key itself (ADR 0028, section 2), which is not always one of its synonyms;
	 * a value without a key has a display name, resolved as the name of any other source.
	 */
	private static List<AttributeConfig> brandConfigs(ProductAttribute brandValue, AttributesConfig attributesConfig) {
		AttributeConfig byKey = attributesConfig.getAttributeConfigByKey(brandValue.getName());
		return byKey != null ? List.of(byKey) : attributesConfig.resolveAllFromProductAttribute(brandValue);
	}

	/** @return the Icecat feature of the configuration that the raw attribute carries, or {@code null} */
	private static IcecatFeatureReferential icecatFeature(ProductAttribute attr, AttributeConfig attrConfig) {
		for (SourcedAttribute source : attr.getSource()) {
			for (IcecatFeatureReferential feature : attrConfig.getReferentials().getIcecat()) {
				if (source.getIcecatTaxonomyId() != null && source.getIcecatTaxonomyId().equals(feature.getFeatureId())) {
					return feature;
				}
			}
		}
		return null;
	}

	/**
	 * @return the rank of the Icecat feature among the {@code sources} of a {@code governed} configuration, else
	 *         {@link Integer#MAX_VALUE}, which keeps the order of the raw attributes
	 */
	private static int icecatRank(IcecatFeatureReferential feature, AttributeConfig attrConfig) {
		if (feature == null || attrConfig.getGovernance() == null
				|| attrConfig.getGovernance().status() != MatrixStatus.GOVERNED) {
			return Integer.MAX_VALUE;
		}
		return attrConfig.getReferentials().getIcecat().indexOf(feature);
	}

	/**
	 * Builds one attribute, named after the key, from the yes/no flags of a configuration: for each datasource, the
	 * values of its flags set to "true" joined with "-" in the order of {@code parser.flagValues} ("N-ST"), which the
	 * parser of the attribute then reads like a value of another datasource. Each flag source gets its own value as
	 * cleaned value ("" for a false flag), which replaces the one left by an earlier aggregation.
	 *
	 * @param flags    raw flag attributes resolved to the configuration
	 * @param attrConf configuration whose {@code parser.flagValues} list the flags
	 * @return the combined attribute, or {@code null} when no datasource set a flag to "true"
	 */
	private static ProductAttribute combinedFlags(List<ProductAttribute> flags, AttributeConfig attrConf) {
		Map<String, Map<String, SourcedAttribute>> trueFlagsByDatasource = new TreeMap<>();
		for (ProductAttribute flag : flags) {
			String flagValue = flagValue(attrConf, flag.getName());
			for (SourcedAttribute source : flag.getSource()) {
				boolean set = source.getValue() != null && "true".equalsIgnoreCase(source.getValue().trim());
				source.setCleanedValue(set ? flagValue : "");
				if (set && source.getDataSourcename() != null) {
					trueFlagsByDatasource.computeIfAbsent(source.getDataSourcename(), ignored -> new HashMap<>())
							.put(flagValue, source);
				}
			}
		}
		if (trueFlagsByDatasource.isEmpty()) {
			return null;
		}

		Set<SourcedAttribute> sources = new LinkedHashSet<>();
		trueFlagsByDatasource.forEach((datasource, trueFlags) -> {
			SourcedAttribute source = new SourcedAttribute();
			source.setDataSourcename(datasource);
			source.setName(attrConf.getKey());
			source.setValue(attrConf.getParser().getFlagValues().values().stream().distinct()
					.filter(trueFlags::containsKey).collect(Collectors.joining("-")));
			source.setLanguage(trueFlags.values().iterator().next().getLanguage());
			sources.add(source);
		});

		ProductAttribute combined = new ProductAttribute();
		combined.setName(attrConf.getKey());
		combined.setSource(sources);
		combined.setValue(combined.bestValue(attrConf.getPreferredSources()));
		return combined;
	}

	/**
	 * Leaves out the sources listed in the {@code excludedSources} of the configuration (GOU-3830), so that they
	 * neither vote nor provide a value. The raw attribute is not modified: a detached copy keeps the other sources and
	 * the value they elect. Indexed attributes are rebuilt from the raw ones on each aggregation, so a value an excluded
	 * source gave earlier disappears at the next one.
	 *
	 * @param attr     raw attribute, or flags combined into one
	 * @param attrConf configuration it resolves to, possibly {@code null}
	 * @return {@code attr} itself when no source is excluded, the copy without the excluded sources, or {@code null}
	 *         when every source is excluded
	 */
	public static ProductAttribute withoutExcludedSources(ProductAttribute attr, AttributeConfig attrConf) {
		if (attrConf == null || attrConf.getExcludedSources() == null || attrConf.getExcludedSources().isEmpty()) {
			return attr;
		}
		return keepingSources(attr, attrConf, source -> !attrConf.isExcludedSource(source.getDataSourcename()));
	}

	/**
	 * @return {@code attr} itself when every source is kept, a detached copy with the kept sources and the value they
	 *         elect, or {@code null} when none is kept
	 */
	private static ProductAttribute keepingSources(ProductAttribute attr, AttributeConfig attrConf,
			Predicate<SourcedAttribute> keeps) {
		return attr.getSource().stream().allMatch(keeps) ? attr
				: copyKeeping(attr, attrConf.getPreferredSources(), keeps);
	}

	/**
	 * @param priority trusted order electing the value of the copy, {@code null} for the default one
	 * @return a detached copy with the kept sources and the value they elect, or {@code null} when none is kept
	 */
	private static ProductAttribute copyKeeping(ProductAttribute attr, List<String> priority,
			Predicate<SourcedAttribute> keeps) {
		Set<SourcedAttribute> kept = attr.getSource().stream().filter(keeps)
				.collect(Collectors.toCollection(LinkedHashSet::new));
		if (kept.isEmpty()) {
			return null;
		}
		ProductAttribute filtered = new ProductAttribute();
		filtered.setName(attr.getName());
		filtered.setSource(kept);
		filtered.setIcecatTaxonomyIds(attr.getIcecatTaxonomyIds());
		filtered.setValue(filtered.bestValue(priority));
		return filtered;
	}

	/**
	 * Leaves out the sources the matrix of the vertical does not admit for the attribute (ADR 0024): a source whose
	 * class is not listed in its {@code sources}, or whose parsed value lies outside {@code range} or
	 * {@code allowedValues}. A class not listed is the choice of the matrix: it is only logged at DEBUG. A value
	 * outside {@code range} or {@code allowedValues} is counted by source class ({@link #countRejection}).
	 * A {@code legacy} matrix declares no admitted values and admits every source ({@code ANY}): nothing is rejected,
	 * but the unlisted sources of a key without {@code ANY} (GOU-5523).
	 * Like {@link #withoutExcludedSources(ProductAttribute, AttributeConfig)}, the raw attribute is not modified.
	 *
	 * @param attr      raw attribute, or flags combined into one, possibly {@code null}
	 * @param attrConf  configuration it resolves to, possibly {@code null}
	 * @param vConf     vertical configuration, for the parser
	 * @param productId GTIN, for the log
	 * @return {@code attr} itself when every source is admitted, the copy without the rejected sources, or
	 *         {@code null} when every source is rejected
	 */
	ProductAttribute withoutRejectedSources(ProductAttribute attr, AttributeConfig attrConf, VerticalConfig vConf,
			Long productId) {
		AttributeGovernance governance = attrConf == null ? null : attrConf.getGovernance();
		if (attr == null || governance == null) {
			return attr;
		}
		boolean checksValues = governance.range() != null || !governance.allowedValues().isEmpty();
		Set<SourcedAttribute> kept = new LinkedHashSet<>();
		for (SourcedAttribute source : attr.getSource()) {
			SourceClass sourceClass = sourceClassResolver.resolve(source.getDataSourcename());
			if (!governance.admits(sourceClass)) {
				dedicatedLogger.debug("Left out {} value {} of {} for {}: source class {} not admitted", attrConf.getKey(),
						source.getValue(), source.getDataSourcename(), productId, sourceClass);
				continue;
			}
			String rejection = checksValues ? valueRejection(source, attr, attrConf, vConf, governance) : null;
			if (rejection == null) {
				kept.add(source);
			} else {
				countRejection(sourceClass, attrConf, rejection);
				dedicatedLogger.debug("Rejected {} value {} of {} for {} in {}: {}", attrConf.getKey(), source.getValue(),
						source.getDataSourcename(), productId, vConf == null ? null : vConf.getId(), rejection);
			}
		}
		if (kept.size() == attr.getSource().size()) {
			return attr;
		}
		if (kept.isEmpty()) {
			return null;
		}
		ProductAttribute filtered = new ProductAttribute();
		filtered.setName(attr.getName());
		filtered.setSource(kept);
		filtered.setIcecatTaxonomyIds(attr.getIcecatTaxonomyIds());
		filtered.setValue(filtered.bestValue(attrConf.getPreferredSources()));
		return filtered;
	}

	/**
	 * @return whether the vertical leaves out an EPREL warranty equal to a support duration (GOU-5122), and
	 *         {@code attrConf} is the warranty
	 */
	private static boolean checksEprelWarranty(AttributeConfig attrConf, VerticalConfig vConf) {
		return attrConf != null && WARRANTY_KEY.equals(attrConf.getKey()) && vConf != null && vConf.getParsers() != null
				&& vConf.getParsers().getWarranty() != null
				&& vConf.getParsers().getWarranty().getEprelIgnoredFromYearsWhenEqualToSupport() != null;
	}

	/**
	 * Reads the support, software update and spare part durations EPREL gives for the product, from its raw
	 * attributes: the result does not depend on the order in which the attributes are aggregated.
	 *
	 * @return the durations in years, empty when EPREL gives none
	 */
	private Set<Double> eprelSupportYears(Product data, AttributesConfig attributesConfig, VerticalConfig vConf) {
		Set<Double> years = new HashSet<>();
		for (ProductAttribute raw : data.getAttributes().getAll().values()) {
			for (AttributeConfig attrConf : attributesConfig.resolveAllFromProductAttribute(raw)) {
				if (SUPPORT_DURATION_KEYS.contains(attrConf.getKey())) {
					raw.getSource().stream().filter(AttributeRealtimeAggregationService::isEprel)
							.map(source -> yearsOf(source, raw.getName(), attrConf, vConf))
							.filter(Objects::nonNull).forEach(years::add);
				}
			}
		}
		return years;
	}

	/**
	 * Leaves out an EPREL warranty that repeats a support duration (GOU-5122): some suppliers type the support
	 * duration in the warranty field. The values are compared as read, in years. A shorter warranty than
	 * {@code parsers.warranty.eprelIgnoredFromYearsWhenEqualToSupport} is kept, as are the other sources. Like
	 * {@link #withoutExcludedSources(ProductAttribute, AttributeConfig)}, the raw attribute is not modified.
	 *
	 * @param attr         raw warranty attribute
	 * @param attrConf     configuration of the warranty
	 * @param vConf        vertical configuration, which holds the threshold
	 * @param supportYears durations EPREL gives for the product, in years
	 * @return {@code attr} itself when nothing is left out, the copy without the EPREL warranty, or {@code null}
	 *         when no source remains
	 */
	public ProductAttribute withoutEprelWarrantyEqualToSupport(ProductAttribute attr, AttributeConfig attrConf,
			VerticalConfig vConf, Set<Double> supportYears) {
		if (supportYears.isEmpty() || !checksEprelWarranty(attrConf, vConf)) {
			return attr;
		}
		double threshold = vConf.getParsers().getWarranty().getEprelIgnoredFromYearsWhenEqualToSupport();
		return keepingSources(attr, attrConf, source -> {
			Double years = isEprel(source) ? yearsOf(source, attr.getName(), attrConf, vConf) : null;
			return years == null || years < threshold || !supportYears.contains(years);
		});
	}

	/**
	 * Leaves out an EPREL warranty whose raw value is below {@code parsers.warranty.eprelIgnoredBelowRawValue}
	 * (GOU-5666): the field is in months, and nothing says whether a supplier who typed 6 meant months or years. The
	 * other sources stay, as does a value that is not a bare number. Like
	 * {@link #withoutExcludedSources(ProductAttribute, AttributeConfig)}, the raw attribute is not modified.
	 *
	 * @param attr     raw attribute
	 * @param attrConf configuration it resolves to, possibly {@code null}
	 * @param vConf    vertical configuration, which holds the threshold
	 * @return {@code attr} itself when nothing is left out, the copy without the EPREL warranty, or {@code null}
	 *         when no source remains
	 */
	public static ProductAttribute withoutLowEprelWarranty(ProductAttribute attr, AttributeConfig attrConf,
			VerticalConfig vConf) {
		if (attrConf == null || !WARRANTY_KEY.equals(attrConf.getKey()) || vConf == null || vConf.getParsers() == null
				|| vConf.getParsers().getWarranty() == null
				|| vConf.getParsers().getWarranty().getEprelIgnoredBelowRawValue() == null) {
			return attr;
		}
		double threshold = vConf.getParsers().getWarranty().getEprelIgnoredBelowRawValue();
		return keepingSources(attr, attrConf, source -> {
			String raw = StringUtils.trimToEmpty(source.getValue());
			return !isEprel(source) || !IdHelper.isPureDouble(raw) || Double.parseDouble(raw) >= threshold;
		});
	}

	private static boolean isEprel(SourcedAttribute source) {
		return EprelCompletionService.EPREL_DS_NAME.equalsIgnoreCase(source.getDataSourcename());
	}

	/** @return the duration read from the source, or {@code null} when it gives none */
	private Double yearsOf(SourcedAttribute source, String rawName, AttributeConfig attrConf, VerticalConfig vConf) {
		try {
			String parsed = parseValue(source.getValue(), rawName, attrConf, vConf);
			return parsed == null || parsed.isBlank() ? null : Double.valueOf(parsed);
		} catch (ValidationException | NumberFormatException e) {
			return null;
		}
	}

	/**
	 * Applies the matrix of the vertical to a value the aggregation produced itself (ADR 0024): read from the offer
	 * titles ({@code TITLE_RULES}) or derived ({@code COMPUTED}). The value is rejected when the matrix does not list
	 * that class for the attribute (no producer is called then: {@link #admitsProducer}), or when it lies outside
	 * {@code range} or {@code allowedValues}; that rejection is counted under its own class, as in
	 * {@link #withoutRejectedSources(ProductAttribute, AttributeConfig, VerticalConfig, Long)}.
	 *
	 * @param produced    the produced attribute, possibly {@code null}
	 * @param sourceClass class of the producer
	 * @param attrConf    configuration of the attribute
	 * @param vConf       vertical configuration, for the log
	 * @param productId   GTIN, for the log
	 * @return {@code produced}, or {@code null} when the matrix rejects it
	 */
	IndexedAttribute admittedProduced(IndexedAttribute produced, SourceClass sourceClass, AttributeConfig attrConf,
			VerticalConfig vConf, Long productId) {
		AttributeGovernance governance = attrConf.getGovernance();
		if (produced == null || governance == null) {
			return produced;
		}
		if (!governance.admits(sourceClass)) {
			return null;
		}
		String rejection = governance.rejectionOf(produced.getValue());
		if (rejection == null) {
			return produced;
		}
		countRejection(sourceClass, attrConf, rejection);
		dedicatedLogger.debug("Rejected {} value {} of {} for {} in {}: {}", attrConf.getKey(), produced.getValue(),
				sourceClass, productId, vConf == null ? null : vConf.getId(), rejection);
		return null;
	}

	/**
	 * @return whether the matrix of the attribute admits the values the aggregation reads from the titles or
	 *         derives ({@code true} without matrix), so that a class it does not list is not even computed
	 */
	private static boolean admitsProducer(AttributeConfig attrConf, SourceKind producer) {
		AttributeGovernance governance = attrConf.getGovernance();
		return governance == null || governance.admits(SourceClass.of(producer));
	}

	/**
	 * Counts a value outside {@code range} or {@code allowedValues}, in {@link #rejectedValuesBySource()} and in
	 * {@link #REJECTED_METRIC}, tagged {@code sourceClass}, {@code key} and {@code reason}. The tags stay bounded: the
	 * keys of the matrices, the source classes, two reasons.
	 */
	private void countRejection(SourceClass sourceClass, AttributeConfig attrConf, String rejection) {
		String reason = rejection.contains(ALLOWED_VALUES_REASON) ? ALLOWED_VALUES_REASON : RANGE_REASON;
		rejectedValuesBySource.computeIfAbsent(sourceClass.toString(), ignored -> new LongAdder()).increment();
		Counter.builder(REJECTED_METRIC)
				.description("Values outside the range or allowedValues of an attribute matrix (ADR 0024)")
				.tags("sourceClass", sourceClass.toString(), "key", attrConf.getKey(), "reason", reason)
				.register(meterRegistry).increment();
	}

	/**
	 * @return why the parsed value of a source is not admitted, or {@code null}; a value the parser rejects is left
	 *         to the aggregation, which already leaves it out
	 */
	private String valueRejection(SourcedAttribute source, ProductAttribute attr, AttributeConfig attrConf,
			VerticalConfig vConf, AttributeGovernance governance) {
		try {
			String name = source.getName() != null ? source.getName() : attr.getName();
			return governance.rejectionOf(parseValue(source.getValue(), name, attrConf, vConf));
		} catch (ValidationException | RuntimeException e) {
			return null;
		}
	}

	/**
	 * @return the number of values outside {@code range} or {@code allowedValues} since the start, by source class
	 */
	public Map<String, Long> rejectedValuesBySource() {
		Map<String, Long> counts = new TreeMap<>();
		rejectedValuesBySource.forEach((datasource, count) -> counts.put(datasource, count.sum()));
		return counts;
	}

	/**
	 * A raw attribute, or flags combined into one, with a configuration it resolves to, and the aggregation rank of
	 * its Icecat feature ({@link #icecatRank}).
	 */
	private record RawCandidate(ProductAttribute attr, AttributeConfig config, int rank) {
	}

	/**
	 * @return the {@code parser.flagValues} value of the raw attribute {@code rawName}, or {@code null} when it is not
	 *         a flag of the configuration
	 */
	private static String flagValue(AttributeConfig attrConf, String rawName) {
		if (attrConf == null || attrConf.getParser() == null || rawName == null
				|| attrConf.getParser().getFlagValues().isEmpty()) {
			return null;
		}
		String name = IdHelper.normalizeAttributeName(rawName);
		return attrConf.getParser().getFlagValues().entrySet().stream()
				.filter(entry -> name.equals(IdHelper.normalizeAttributeName(entry.getKey())))
				.map(Map.Entry::getValue)
				.findFirst()
				.orElse(null);
	}

	/**
	 * Adds all sources from one raw attribute to the indexed attribute and elects a
	 * stable value from the cleaned source values.
	 *
	 * <p>Several raw attributes can resolve to the same indexed key (a merchant
	 * "POIDS" and an Icecat "WEIGHT"). A custom parser therefore elects over every
	 * source merged so far under the key, not over the raw attribute alone: the
	 * elected value does not depend on the order in which raw attributes are
	 * visited.
	 *
	 * @param indexedAttr indexed attribute being built for the product
	 * @param attr        raw product attribute whose sources should be merged
	 * @param attrConf    vertical attribute parsing configuration
	 * @param vConf       vertical configuration owning the attribute
	 * @throws ValidationException when the elected value cannot be converted to the
	 *                             configured attribute type
	 */
	private void mergeSourcesAndRefreshValue(IndexedAttribute indexedAttr, ProductAttribute attr,
			AttributeConfig attrConf, VerticalConfig vConf) throws ValidationException {

		for (SourcedAttribute source : attr.getSource()) {
			try {
				String name = source.getName() != null ? source.getName() : attr.getName();
				String parsed = parseValue(source.getValue(), name, attrConf, vConf);
				source.setCleanedValue(parsed);
			} catch (ValidationException e) {
				// A source that no longer parses does not vote, neither with its raw value nor with the cleaned value
				// left by an earlier aggregation (a "0,5 kWh" would otherwise be indexed as 0.5 W).
				source.setCleanedValue("");
				dedicatedLogger.warn("Failed to parse source value {} for attribute {} from {}: {}", source.getValue(),
						attrConf.getKey(), source.getDataSourcename(), e.getMessage());
			}
		}

		indexedAttr.getSource().addAll(attr.getSource());

		String bestValue = null;
		if (attrConf.getParser() != null && !StringUtils.isEmpty(attrConf.getParser().getClazz())) {
			try {
				bestValue = attrConf.getParserInstance().parse(mergedSources(indexedAttr, attrConf), attrConf, vConf);
			} catch (Exception e) {
				dedicatedLogger.error("Error parsing attribute with custom parser", e);
			}
		}

		if (bestValue == null) {
			bestValue = indexedAttr.bestValue(attrConf.getPreferredSources());
		}

		boolean numeric = AttributeType.NUMERIC.equals(attrConf.getFilteringType());
		if (bestValue == null) {
			// The value of the first parse stays, still subject to the plausible range of the vertical.
			if (numeric && indexedAttr.getValue() != null) {
				checkBounds(indexedAttr.getValue(), attrConf, vConf);
			}
			return;
		}

		if (numeric) {
			bestValue = sanitizeNumericValue(bestValue);
			checkBounds(bestValue, attrConf, vConf);
		}

		indexedAttr.setValue(bestValue);

		// A NUMERIC value has been through sanitizeNumericValue, so it always passes isPureDouble. The catch is
		// only reached by other types: isPureDouble accepts ".", "-." or "E5", which Double.valueOf rejects.
		String cleanVal = bestValue.trim().replace(',', '.');
		if (IdHelper.isPureDouble(cleanVal)) {
			try {
				indexedAttr.setNumericValue(indexedAttr.numericOrNull(bestValue));
			} catch (NumberFormatException e) {
				indexedAttr.setNumericValue(null);
			}
		} else {
			indexedAttr.setNumericValue(null);
		}

		attr.setValue(bestValue);
	}

	/**
	 * Builds the raw attribute handed to a custom parser: every source merged
	 * under the indexed key, in {@link #MERGED_SOURCE_ORDER}.
	 *
	 * <p>The sources are set directly because they may carry different raw names
	 * ("POIDS", "WEIGHT"), which {@link ProductAttribute#addSourceAttribute}
	 * rejects.
	 *
	 * <p>For a NUMERIC attribute, a source whose own value was rejected (cleaned value left empty, for example
	 * outside the plausible range of the vertical) is left out: it does not vote.
	 *
	 * @param indexedAttr indexed attribute holding the merged sources
	 * @param attrConf    configuration of the indexed key
	 * @return a detached attribute named after the key
	 */
	private static ProductAttribute mergedSources(IndexedAttribute indexedAttr, AttributeConfig attrConf) {
		ProductAttribute merged = new ProductAttribute();
		merged.setName(attrConf.getKey());
		boolean numeric = AttributeType.NUMERIC.equals(attrConf.getFilteringType());
		merged.setSource(indexedAttr.getSource().stream()
				.filter(source -> !numeric || !"".equals(source.getCleanedValue()))
				.sorted(mergedSourceOrder(attrConf.getPreferredSources()))
				.collect(Collectors.toCollection(LinkedHashSet::new)));
		return merged;
	}

	/**
	 * Identifies merchant placeholders that mean the attribute is absent rather
	 * than invalid.
	 *
	 * @param value raw attribute value
	 * @return {@code true} when the value is a known placeholder
	 */
	private boolean isKnownEmptyAttributeValue(String value) {
		if (StringUtils.isBlank(value)) {
			return true;
		}
		String normalized = StringUtils.stripAccents(value).toLowerCase(Locale.ROOT);
		normalized = EMPTY_VALUE_SEPARATOR_PATTERN.matcher(normalized).replaceAll(" ");
		normalized = StringUtils.normalizeSpace(normalized);
		return EMPTY_VALUES.contains(normalized);
	}

	/**
	 * Writes the family that {@link ModelFamilyResolver#resolveDeclared} reads in the brand and offer titles as
	 * model of a product left without model by the model rules (GOU-4688), in its {@link ModelFamilyResolver#displayName
	 * readable form}. The rule of the declared brand only, as P0-12 links: a family read through another brand's series
	 * names would describe another product. Nothing when the product has a model, or when the titles give no family or
	 * several ({@code AMBIGUOUS}).
	 *
	 * @param data product
	 */
	void adoptModelFamily(Product data) {
		if (StringUtils.isNotEmpty(data.model())) {
			return;
		}
		List<String> texts = new ArrayList<>();
		if (data.getOfferNames() != null) {
			texts.addAll(data.getOfferNames());
		}
		ModelFamilyResolution resolution = familyResolver.resolveDeclared(data.brand(), texts);
		if (resolution.hasFamily() && data.adoptModelFamily(ModelFamilyResolver.displayName(resolution.family()))) {
			dedicatedLogger.info("Model {} of {} read from its laptop family {}", data.model(), data, resolution.family());
		} else {
			dedicatedLogger.debug("No model family for {}: {}", data, resolution.outcome());
		}
	}

	/**
	 * Extracts manufacturer-like model candidates from offer titles and promotes the
	 * best into the product identity.
	 *
	 * <p>Delegates all extraction and validation to
	 * {@link ProductModelCandidateHelper#extractModelsFromTitles} which applies the
	 * union of alpha-digit transition-density heuristics and
	 * {@link ProductModelCandidateHelper#isPersistableModelCandidate} guards.
	 *
	 * <p>When no canonical model is set yet, the best candidate is promoted via
	 * {@link Product#forceModel}. When a model already exists, all title candidates
	 * that differ from it are added as cleaned alternates in {@code akaModels}.
	 *
	 * @param data the product from which to extract model information
	 */
	public void extractModelFromTitles(Product data) {
		if (data == null || data.getOfferNames() == null || data.getOfferNames().isEmpty()) {
			dedicatedLogger.info("No offer titles available; cannot extract model.");
			return;
		}
		TitleModelExtraction extraction =
				ProductModelCandidateHelper.extractModelsFromTitles(data.getOfferNames());
		if (extraction.isEmpty()) {
			dedicatedLogger.info("No manufacturer-like model found in offer titles.");
			return;
		}
		String currentModel = data.model();
		if (StringUtils.isEmpty(currentModel)) {
			data.forceModel(extraction.best());
			dedicatedLogger.info("Model set from offer title: '{}'.", extraction.best());
		} else {
			for (String cand : extraction.ranked()) {
				if (cand.equalsIgnoreCase(currentModel)) {
					continue;
				}
				if (!data.getAkaModels().contains(cand)) {
					data.getAkaModels().add(cand);
					dedicatedLogger.info("Added alternate model from offer title: {}", cand);
				}
			}
		}
	}

	/**
	 * Reads a {@code NUMERIC} attribute from the offer titles of a product, one vote per merchant (GOU-4036).
	 *
	 * <p>The titles of the current offers ({@code price.offers}) are grouped by datasource. A datasource votes with the
	 * value that holds a strict majority of its own titles, read as {@link #extractFromOfferNames} reads them; the
	 * value elected holds a strict majority of the datasources that voted and at least {@code minVotes} of them. A
	 * merchant that lists one product in many conditions and colours, or that gives the GTIN of one product to rows of
	 * other models (Certideal: some thirty "iPhone 17 ... 256 Go" titles on the iPhone 16 128 Go 195949821967), thus
	 * weighs as much as any other merchant, not once per title.
	 *
	 * <p>When no current offer votes (no offer, or titles without the attribute), the titles of {@code offerNames}
	 * vote, one per distinct title, as {@link #extractFromOfferNames} says.
	 *
	 * @param data     product, with its current offers and its offer titles
	 * @param attrConf configuration of the attribute, with a {@code titleExtraction} block
	 * @param vConf    vertical configuration owning the attribute
	 * @return the indexed attribute, or {@code null} when the titles elect no value
	 */
	IndexedAttribute extractFromTitles(Product data, AttributeConfig attrConf, VerticalConfig vConf) {
		AttributeTitleExtractionConfig conf = attrConf.getTitleExtraction();
		if (!readsTitles(conf, attrConf)) {
			return null;
		}
		TitleTally byDatasource = new TitleTally();
		if (data.getPrice() != null) {
			for (String[] vote : merchantVotes(data.getPrice().offersOfEveryMarket(), conf, attrConf, vConf).values()) {
				byDatasource.vote(vote[0], vote[1]);
			}
		}
		if (byDatasource.voters == 0) {
			return extractFromOfferNames(data.getOfferNames(), attrConf, vConf);
		}
		String elected = byDatasource.majority(conf.getMinVotes());
		if (elected == null) {
			dedicatedLogger.debug("No majority among the merchants of {} for {}: {} of {} merchants", data.getId(),
					attrConf.getKey(), byDatasource.votes, byDatasource.voters);
			return null;
		}
		return titleAttribute(attrConf, elected, byDatasource.matchedTexts.get(elected));
	}

	/**
	 * Tells the value that each merchant reads in the titles of its offers, as {@link #extractFromTitles} counts its
	 * vote: the value that holds a strict majority of its own titles. Used by {@code PriceAggregationService} to tell
	 * which merchants carry the value of a product (GOU-4045).
	 *
	 * @param offers   offers of a product, of any datasource
	 * @param attrConf configuration of the attribute, with a {@code titleExtraction} block
	 * @param vConf    vertical configuration owning the attribute
	 * @return the cleaned value of each datasource that votes, empty when the attribute is not read from titles
	 */
	public Map<String, String> merchantValues(Collection<AggregatedPrice> offers, AttributeConfig attrConf,
			VerticalConfig vConf) {
		AttributeTitleExtractionConfig conf = attrConf.getTitleExtraction();
		Map<String, String> values = new TreeMap<>();
		if (readsTitles(conf, attrConf)) {
			merchantVotes(offers, conf, attrConf, vConf).forEach((datasource, vote) -> values.put(datasource, vote[0]));
		}
		return values;
	}

	/**
	 * Reads the value of a {@code NUMERIC} attribute in one title, as one title votes in {@link #extractFromOfferNames}
	 * (patterns, parser, ignored words, selection). Used by {@code PriceAggregationService} to compare an offer with
	 * its product (GOU-4045).
	 *
	 * @param title    an offer title
	 * @param attrConf configuration of the attribute, with a {@code titleExtraction} block
	 * @param vConf    vertical configuration owning the attribute
	 * @return the cleaned value read, or {@code null} when the title gives none or the attribute is not read from titles
	 */
	public String titleValue(String title, AttributeConfig attrConf, VerticalConfig vConf) {
		AttributeTitleExtractionConfig conf = attrConf.getTitleExtraction();
		if (!readsTitles(conf, attrConf) || StringUtils.isBlank(title)) {
			return null;
		}
		String[] vote = titleVote(title, conf, foldWords(conf.getIgnoredWordsBefore()),
				foldWords(conf.getIgnoredWordsAfter()), foldWords(conf.getLinkingWords()), attrConf, vConf);
		return vote == null ? null : vote[0];
	}

	/**
	 * @return the vote of each datasource of {@code offers}, as {@code {cleaned value, matched text}}: the value that
	 *         holds a strict majority of its own titles; a datasource without one is absent
	 */
	private Map<String, String[]> merchantVotes(Collection<AggregatedPrice> offers,
			AttributeTitleExtractionConfig conf, AttributeConfig attrConf, VerticalConfig vConf) {
		Map<String, List<String>> titlesByDatasource = new TreeMap<>();
		if (offers != null) {
			for (AggregatedPrice offer : offers) {
				if (offer != null && StringUtils.isNotBlank(offer.getDatasourceName())
						&& StringUtils.isNotBlank(offer.getOfferName())) {
					titlesByDatasource.computeIfAbsent(offer.getDatasourceName(), k -> new ArrayList<>())
							.add(offer.getOfferName());
				}
			}
		}
		Map<String, String[]> votes = new TreeMap<>();
		for (Map.Entry<String, List<String>> titles : titlesByDatasource.entrySet()) {
			TitleTally own = tally(titles.getValue(), conf, attrConf, vConf);
			String ownValue = own.majority(1);
			if (ownValue != null) {
				votes.put(titles.getKey(), new String[] { ownValue, own.matchedTexts.get(ownValue) });
			}
		}
		return votes;
	}

	/**
	 * Reads a {@code NUMERIC} attribute from the offer titles, as its {@code titleExtraction} block says.
	 *
	 * <p>Each distinct title (compared without case) gives at most one vote: among the matches of the patterns that
	 * the parser of the attribute accepts (unit factors, tokens, bounds), and that no ignored word surrounds, the
	 * largest or the first one. The value elected holds a strict majority of the titles that voted and at least
	 * {@code minVotes} of them; contradictory titles give nothing. The indexed attribute has a single source,
	 * {@value #OFFER_NAMES_DATASOURCE}, whose raw value is the text matched in the first title that voted for it.
	 *
	 * @param offerNames offer titles of the product
	 * @param attrConf   configuration of the attribute, with a {@code titleExtraction} block
	 * @param vConf      vertical configuration owning the attribute
	 * @return the indexed attribute, or {@code null} when the titles elect no value
	 */
	IndexedAttribute extractFromOfferNames(Collection<String> offerNames, AttributeConfig attrConf,
			VerticalConfig vConf) {
		AttributeTitleExtractionConfig conf = attrConf.getTitleExtraction();
		if (!readsTitles(conf, attrConf) || offerNames == null) {
			return null;
		}
		TitleTally tally = tally(offerNames, conf, attrConf, vConf);
		String elected = tally.majority(conf.getMinVotes());
		if (elected == null) {
			if (!tally.votes.isEmpty()) {
				dedicatedLogger.debug("No majority in offer titles for {}: {} of {} titles", attrConf.getKey(),
						tally.votes, tally.voters);
			}
			return null;
		}
		return titleAttribute(attrConf, elected, tally.matchedTexts.get(elected));
	}

	private static boolean readsTitles(AttributeTitleExtractionConfig conf, AttributeConfig attrConf) {
		return conf != null && !conf.getPatterns().isEmpty()
				&& AttributeType.NUMERIC.equals(attrConf.getFilteringType());
	}

	/** @return the votes of the distinct titles (compared without case), one per title that holds a value */
	private TitleTally tally(Collection<String> titles, AttributeTitleExtractionConfig conf, AttributeConfig attrConf,
			VerticalConfig vConf) {
		Set<String> ignoredBefore = foldWords(conf.getIgnoredWordsBefore());
		Set<String> ignoredAfter = foldWords(conf.getIgnoredWordsAfter());
		Set<String> linking = foldWords(conf.getLinkingWords());

		Set<String> seenTitles = new HashSet<>();
		TitleTally tally = new TitleTally();
		for (String title : titles) {
			if (StringUtils.isBlank(title)
					|| !seenTitles.add(StringUtils.normalizeSpace(title).toLowerCase(Locale.ROOT))) {
				continue;
			}
			String[] vote = titleVote(title, conf, ignoredBefore, ignoredAfter, linking, attrConf, vConf);
			if (vote != null) {
				tally.vote(vote[0], vote[1]);
			}
		}
		return tally;
	}

	/** @return the attribute read from titles, with its single {@value #OFFER_NAMES_DATASOURCE} source */
	private static IndexedAttribute titleAttribute(AttributeConfig attrConf, String value, String matchedText) {
		IndexedAttribute indexedAttr = new IndexedAttribute(attrConf.getKey(), value);
		SourcedAttribute source = new SourcedAttribute();
		source.setDataSourcename(OFFER_NAMES_DATASOURCE);
		source.setName(attrConf.getKey());
		source.setValue(matchedText);
		source.setCleanedValue(value);
		indexedAttr.getSource().add(source);
		return indexedAttr;
	}

	/** Votes for the values read from titles, with the text matched by the first voter of each value. */
	private static final class TitleTally {

		private final Map<String, Integer> votes = new HashMap<>();
		private final Map<String, String> matchedTexts = new HashMap<>();
		private int voters;

		private void vote(String value, String matchedText) {
			voters++;
			votes.merge(value, 1, Integer::sum);
			matchedTexts.putIfAbsent(value, matchedText);
		}

		/** @return the value with a strict majority of the voters and at least {@code minVotes}, or {@code null} */
		private String majority(int minVotes) {
			Map.Entry<String, Integer> best = votes.entrySet().stream().max(Map.Entry.comparingByValue()).orElse(null);
			if (best == null || best.getValue() * 2 <= voters || best.getValue() < minVotes) {
				return null;
			}
			return best.getKey();
		}
	}

	/**
	 * @return the vote of one title, as {@code {cleaned value, matched text}}, or {@code null} when no match is
	 *         accepted or when the title offers values as alternatives ({@link #isAlternative})
	 */
	private String[] titleVote(String title, AttributeTitleExtractionConfig conf, Set<String> ignoredBefore,
			Set<String> ignoredAfter, Set<String> linking, AttributeConfig attrConf, VerticalConfig vConf) {
		List<MatchResult> accepted = new ArrayList<>();
		List<BigDecimal> acceptedNumbers = new ArrayList<>();
		for (String expression : conf.getPatterns()) {
			List<MatchResult> matches = TITLE_PATTERNS.computeIfAbsent(expression,
					e -> Pattern.compile(e, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)).matcher(title).results()
					.toList();
			List<BigDecimal> numbers = matches.stream().map(match -> titleNumber(match, attrConf, vConf)).toList();
			List<MatchResult> own = new ArrayList<>();
			List<BigDecimal> ownNumbers = new ArrayList<>();
			for (int i = 0; i < matches.size(); i++) {
				if (numbers.get(i) != null
						&& !isQualifiedByIgnoredWord(title, i, matches, numbers, ignoredBefore, ignoredAfter, linking)) {
					own.add(matches.get(i));
					ownNumbers.add(numbers.get(i));
				}
			}
			if (isAlternative(title, own, ownNumbers, conf.getAlternativeMaxRatio())) {
				return null;
			}
			accepted.addAll(own);
			acceptedNumbers.addAll(ownNumbers);
		}
		String[] vote = null;
		BigDecimal voteNumber = null;
		for (int i = 0; i < accepted.size(); i++) {
			BigDecimal number = acceptedNumbers.get(i);
			if (vote == null || TitleValueSelection.LARGEST.equals(conf.getSelection())
					&& number.compareTo(voteNumber) > 0) {
				vote = new String[] { number.toPlainString(), accepted.get(i).group().trim() };
				voteNumber = number;
			}
			if (TitleValueSelection.FIRST.equals(conf.getSelection())) {
				return vote;
			}
		}
		return vote;
	}

	/**
	 * Tells whether a title offers values as alternatives (GOU-4059): two accepted matches of a pattern separated by a
	 * slash only, with different values, the larger at most {@code maxRatio} times the smaller ("256 Go/512 Go"). A
	 * larger ratio reads as two quantities, RAM then storage ("6Go/128Go").
	 *
	 * @param matches  accepted matches of one pattern, in title order
	 * @param numbers  their values, read by the parser
	 * @param maxRatio {@code alternativeMaxRatio}, {@code null} when the attribute reads no alternative
	 */
	private static boolean isAlternative(String title, List<MatchResult> matches, List<BigDecimal> numbers,
			Double maxRatio) {
		if (maxRatio == null) {
			return false;
		}
		BigDecimal ratio = BigDecimal.valueOf(maxRatio);
		for (int i = 1; i < matches.size(); i++) {
			BigDecimal smaller = numbers.get(i - 1).min(numbers.get(i));
			BigDecimal larger = numbers.get(i - 1).max(numbers.get(i));
			if (smaller.compareTo(larger) != 0 && larger.compareTo(smaller.multiply(ratio)) <= 0
					&& TITLE_ALTERNATIVE_SEPARATOR
							.matcher(title.substring(matches.get(i - 1).end(), matches.get(i).start())).matches()) {
				return true;
			}
		}
		return false;
	}

	/** @return the value of a title match read by the parser of the attribute, or {@code null} when it rejects it */
	private BigDecimal titleNumber(MatchResult match, AttributeConfig attrConf, VerticalConfig vConf) {
		String unit = match.namedGroups().containsKey("unit") ? match.group("unit") : null;
		String raw = unit == null ? match.group("value") : match.group("value") + " " + unit;
		try {
			return new BigDecimal(parseValue(raw, attrConf, vConf)).stripTrailingZeros();
		} catch (ValidationException | NumberFormatException e) {
			return null;
		}
	}

	/**
	 * Tells whether a match is qualified by an ignored word, the linking words ({@code DE}, {@code OF}) and the
	 * separators between them being skipped: the word just before it is in {@code ignoredBefore} ("RAM 6 Go",
	 * "SD 1 To"), or the word just after it is in {@code ignoredAfter} ("8 Go de RAM").
	 *
	 * <p>A word in both lists that sits between two matches ("12 Go de RAM + 512 Go", "512Go RAM 12 Go") qualifies the
	 * smaller value only, the larger one is kept. A neighbour that the parser rejects is taken as the one qualified.
	 */
	private static boolean isQualifiedByIgnoredWord(String title, int index, List<MatchResult> matches,
			List<BigDecimal> numbers, Set<String> ignoredBefore, Set<String> ignoredAfter, Set<String> linking) {
		MatchResult match = matches.get(index);
		MatchResult after = wordAfter(title, match.end(), linking);
		if (after != null && ignoredAfter.contains(foldWord(after.group()))) {
			Integer next = neighbourMatch(title, after, matches, linking, false);
			if (next == null || !ignoredBefore.contains(foldWord(after.group()))
					|| isSmaller(numbers.get(index), numbers.get(next))) {
				return true;
			}
		}
		MatchResult before = wordBefore(title, match.start(), linking);
		if (before == null || !ignoredBefore.contains(foldWord(before.group()))) {
			return false;
		}
		Integer previous = ignoredAfter.contains(foldWord(before.group()))
				? neighbourMatch(title, before, matches, linking, true)
				: null;
		return previous == null || isSmaller(numbers.get(index), numbers.get(previous));
	}

	/** @return whether {@code number} is the smaller of the two, a rejected neighbour being never the larger */
	private static boolean isSmaller(BigDecimal number, BigDecimal neighbour) {
		return neighbour != null && number.compareTo(neighbour) < 0;
	}

	/**
	 * @return the index of the match just before ({@code before}) or just after the given word, with only linking
	 *         words and separators between them, or {@code null}
	 */
	private static Integer neighbourMatch(String title, MatchResult word, List<MatchResult> matches,
			Set<String> linking, boolean before) {
		for (int i = 0; i < matches.size(); i++) {
			MatchResult other = matches.get(i);
			boolean adjacent = before
					? other.end() <= word.start() && wordAfter(title, other.end(), linking) != null
							&& wordAfter(title, other.end(), linking).start() == word.start()
					: other.start() >= word.end() && wordBefore(title, other.start(), linking) != null
							&& wordBefore(title, other.start(), linking).start() == word.start();
			if (adjacent) {
				return i;
			}
		}
		return null;
	}

	/** @return the first word from {@code from} that is not a linking word, or {@code null} */
	private static MatchResult wordAfter(String title, int from, Set<String> linking) {
		Matcher words = TITLE_WORD_PATTERN.matcher(title).region(from, title.length());
		while (words.find()) {
			if (!linking.contains(foldWord(words.group()))) {
				return words.toMatchResult();
			}
		}
		return null;
	}

	/** @return the last word before {@code to} that is not a linking word, or {@code null} */
	private static MatchResult wordBefore(String title, int to, Set<String> linking) {
		Matcher words = TITLE_WORD_PATTERN.matcher(title).region(0, to);
		MatchResult last = null;
		while (words.find()) {
			if (!linking.contains(foldWord(words.group()))) {
				last = words.toMatchResult();
			}
		}
		return last;
	}

	/** Upper case, without accents. */
	private static String foldWord(String word) {
		return StringUtils.stripAccents(word).toUpperCase(Locale.ROOT);
	}

	private static Set<String> foldWords(List<String> words) {
		return words.stream().map(AttributeRealtimeAggregationService::foldWord).collect(Collectors.toSet());
	}

	/**
	 * Set the product in excluded state (will not be exposed through indexation,
	 * searchservice,..)
	 *
	 * @param data
	 */
	private void updateExcludeStatus(Product data, VerticalConfig vConf) {
		ExclusionRules.Result result = ExclusionRules.evaluate(data, vConf);
		data.getExcludedCauses().clear();
		data.getExcludedCauses().addAll(result.excludedCauses());
		if (result.excluded()) {
			dedicatedLogger.info("Excluded because {} : {}", result.excludedCauses(), data);
		}
		data.setExcluded(result.excluded());
	}

	/**
	 * Merges attributes from the incoming fragment into the product, then delegates
	 * to {@link #onProduct} for full attribute classification and parsing.
	 */
	@Override
	public void onDataFragment(final DataFragment dataFragment, final Product product,
			final VerticalConfig vConf) throws AggregationSkipException {

		try {
			handleDescriptions(dataFragment, product, vConf);

			for (Attribute attr : dataFragment.getAttributes()) {

				ProductAttribute agg = product.getAttributes().getAll().get(attr.getName());

				if (agg == null) {
					agg = new ProductAttribute();
					agg.setName(attr.getName());
				}

				agg.addSourceAttribute(new SourcedAttribute(attr, dataFragment.getDatasourceName()));
				product.getAttributes().getAll().put(agg.getName(), agg);
			}

			mergeExternalIds(dataFragment, product);
			handleReferentielAttributes(dataFragment, product, vConf);

		} catch (Exception e) {
			dedicatedLogger.error("Unexpected error", e);
		}

		onProduct(product, vConf);
	}

	private void mergeExternalIds(final DataFragment dataFragment, final Product product) {
		if (dataFragment == null || dataFragment.getExternalIds() == null || product == null || product.getExternalIds() == null) {
			return;
		}
		dataFragment.getExternalIds().getMpn().stream()
				.filter(ManufacturerPartNumbers::isPlausible)
				.map(String::trim)
				.forEach(product.getExternalIds().getMpn()::add);
		product.getExternalIds().getSku().addAll(dataFragment.getExternalIds().getSku());
	}

	private void handleDescriptions(final DataFragment dataFragment, final Product product, final VerticalConfig vConf) {
		if (dataFragment == null || product == null || vConf == null) {
			return;
		}
		Set<String> descriptionAttributes = vConf.getDescriptionAttributes();
		Set<String> normalized = new HashSet<>();
		if (descriptionAttributes != null) {
			descriptionAttributes.stream()
					.filter(StringUtils::isNotBlank)
					.map(name -> name.trim().toUpperCase(Locale.ROOT))
					.forEach(normalized::add);
		}
		if (!normalized.isEmpty() && dataFragment.getAttributes() != null) {
			dataFragment.getAttributes().removeIf(attr -> {
				String name = attr.getName();
				if (StringUtils.isBlank(name)) {
					return false;
				}
				String normalizedName = name.trim().toUpperCase(Locale.ROOT);
				if (!normalized.contains(normalizedName)) {
					return false;
				}
				mergeDescription(product, dataFragment.getDatasourceName(), attr.stringValue());
				return true;
			});
		}
		if (dataFragment.getDescriptionsByDatasource() != null
					&& !dataFragment.getDescriptionsByDatasource().isEmpty()) {
			dataFragment.getDescriptionsByDatasource().forEach((source, description) ->
					mergeDescription(product, source, description));
		}
	}

	private void mergeDescription(final Product product, final String datasourceName, final String description) {
		if (product == null || StringUtils.isBlank(datasourceName) || StringUtils.isBlank(description)) {
			return;
		}
		Map<String, String> descriptions = product.getDescriptionsByDatasource();
		if (descriptions == null) {
			descriptions = new HashMap<>();
			product.setDescriptionsByDatasource(descriptions);
		}
		String existing = descriptions.get(datasourceName);
		if (StringUtils.isBlank(existing) || description.length() > existing.length()) {
			descriptions.put(datasourceName, description);
		}
	}

	/**
	 * Handles referential attributes of a data fragment and updates the product
	 * output accordingly. This method updates or adds referential attributes, while
	 * also handling conflicts and logging them.
	 *
	 * @param fragment The data fragment containing referential attributes.
	 * @param output   The product output to which referential attributes are to be
	 *                 added or updated.
	 */
	private void handleReferentielAttributes(DataFragment fragment, Product output, VerticalConfig vConf) {

		///////////////////////
		// Adding brand
		///////////////////////
		String brand = fragment.brand();
		if (!StringUtils.isEmpty(brand)) {
			output.addBrand(fragment.getDatasourceName(), resolveBrandName(brand, vConf), vConf.getBrandsExclusion(), vConf.getBrandsAlias());
		}

		///////////////////////
		// Adding model
		///////////////////////
		String model = fragment.getReferentielAttributes().get(ReferentielKey.MODEL);
		if (!StringUtils.isEmpty(model)) {
			output.addModel(model, ModelCandidateSource.DATASOURCE_REFERENTIAL);
		}

		///////////////////////
		// Handling gtin. The referential GTIN is owned by IdentityAggregationService, which
		// sets it to the sanitised barcode the product id derives from. A fragment may carry
		// another form of the same code (ISBN-10, leading zeros) : it is kept in gtinInfos,
		// never written over the sanitised one (GOU-1841).
		///////////////////////
		String gtin = fragment.gtin();
		if (!StringUtils.isEmpty(gtin)) {
			output.getGtinInfos().addGtinString(gtin);
			String existing = output.gtin();

			if (StringUtils.isBlank(existing)) {
				output.getAttributes().getReferentielAttributes().put(ReferentielKey.GTIN, gtin);
			} else if (!existing.equals(gtin)) {
				dedicatedLogger.debug("Keeping referential GTIN {}, dataFragment publishes {}", existing, gtin);
			}

		}
	}

	/**
	 * Parses a product attribute with its configured parser and type rules.
	 *
	 * @param attr     product attribute to parse
	 * @param attrConf matching attribute configuration
	 * @param vConf    vertical configuration owning the attribute
	 * @return cleaned value, or an empty string for known empty placeholders
	 * @throws ValidationException when the value cannot satisfy the parser or type
	 *                             constraints
	 */
	public String parseAttributeValue(final ProductAttribute attr, final AttributeConfig attrConf, VerticalConfig vConf)
			throws ValidationException {

		if (attrConf.getParser() != null && !StringUtils.isEmpty(attrConf.getParser().getClazz())) {
			try {
				final AttributeParser parser = attrConf.getParserInstance();
				String string = parser.parse(attr, attrConf, vConf);
				if (AttributeType.NUMERIC.equals(attrConf.getFilteringType()) && string != null) {
					string = sanitizeNumericValue(string);
				}
				return string;
			} catch (final ResourceNotFoundException e) {
				dedicatedLogger.warn("Error while applying specific parser for {}", attrConf.getParser().getClazz(), e);
				throw new ValidationException(e.getMessage());
			} catch (final Exception e) {
				dedicatedLogger.error("Unexpected exception while parsing with {}",
						attrConf.getParser().getClazz(), e);
				throw new ValidationException(e.getMessage());
			}
		}

		return parseValue(attr.getValue(), attr.getName(), attrConf, vConf);

}

	/**
	 * Applies the generic parser options configured on an attribute value. The {@code mappings} replace the whole
	 * value; when {@code parser.tokenMatch} then finds a token as a whole word in it (the first of the list, see
	 * {@link #findToken(String, List)}), the token goes through the {@code mappings} too, so "MIDNIGHT BLACK" gives
	 * the token BLACK, mapped to NOIR.
	 *
	 * @param rawValue raw value from a datasource
	 * @param attrConf attribute configuration containing parser options
	 * @param vConf    vertical configuration owning the attribute
	 * @return normalized and type-sanitized value, or an empty string for known
	 *         empty placeholders
	 * @throws ValidationException when the value is null or cannot satisfy parser
	 *                             constraints
	 */
	public String parseValue(final String rawValue, final AttributeConfig attrConf, VerticalConfig vConf)
			throws ValidationException {
		return parseValue(rawValue, null, attrConf, vConf);
	}

	/**
	 * Same as {@link #parseValue(String, AttributeConfig, VerticalConfig)}, for a value of a named raw attribute:
	 * the name selects the unit of a value sent without one ({@code parser.sourceUnits}).
	 *
	 * @param rawValue raw value from a datasource
	 * @param rawName  name of the raw attribute, or {@code null} when unknown
	 * @param attrConf attribute configuration containing parser options
	 * @param vConf    vertical configuration owning the attribute
	 * @return normalized and type-sanitized value, or an empty string for known empty placeholders
	 * @throws ValidationException when the value is null or cannot satisfy parser constraints
	 */
	public String parseValue(final String rawValue, final String rawName, final AttributeConfig attrConf,
			VerticalConfig vConf) throws ValidationException {

		if (rawValue == null) {
			throw new ValidationException("Null rawValue in attribute " + attrConf.getKey());
		}

		String string = rawValue;
		// Thousands are joined on the value as received, before tokens, quote marks or spaces are removed: only a
		// space that really sits between two digit groups is dropped ("1 400 tr/min" gives 1400, while 55" 140 cm
		// stays 55).
		if (AttributeType.NUMERIC.equals(attrConf.getFilteringType())) {
			string = joinThousands(string);
			string = applyUnitFactor(string, attrConf);
		}
		string = isWattAttribute(attrConf) ? powerToWatts(string, unitlessUnit(attrConf, rawName)) : string;
		///////////////////
		// To upperCase / lowerCase
		///////////////////
		if (Boolean.TRUE.equals(attrConf.getParser().getLowerCase())) {

			string = string.toLowerCase();
		}

		if (Boolean.TRUE.equals(attrConf.getParser().getUpperCase())) {
			string = string.toUpperCase();
		}

		//////////////////////////////
		// Deleting arbitrary tokens
		//////////////////////////////

		if (attrConf.getParser().getDeleteTokens() != null) {
			for (String token : attrConf.getParser().getDeleteTokens()) {
				if (Boolean.TRUE.equals(attrConf.getParser().getLowerCase())) {
					token = token.toLowerCase();
				}
				if (Boolean.TRUE.equals(attrConf.getParser().getUpperCase())) {
					token = token.toUpperCase();
				}
				string = string.replace(token, "");
			}
		}

		///////////////////
		// removing parenthesis tokens
		///////////////////
		if (attrConf.getParser().isRemoveParenthesis()) {
			string = PARENTHESIS_CONTENT_PATTERN.matcher(string).replaceAll("");
		}

		///////////////////
		// Normalisation
		///////////////////
		if (Boolean.TRUE.equals(attrConf.getParser().getNormalize())) {
			string = StringUtils.normalizeSpace(string);
		}

		///////////////////
		// Trimming
		///////////////////
		if (Boolean.TRUE.equals(attrConf.getParser().getTrim())) {
			string = string.trim();
		}

		/////////////////////////////////
		// FIXED TEXT MAPPING
		// Applied before the empty-placeholder test, so that a mapping such as "FALSE": "NON" wins over the
		// placeholder list, which also holds "false", "nc" or "na".
		/////////////////////////////////
		if (!attrConf.getMappings().isEmpty() && attrConf.getMappings().containsKey(string)) {

			string = attrConf.getMappings().get(string);
		}

		if (isKnownEmptyAttributeValue(string)) {
			return "";
		}

		///////////////////
		// Exact match option
		// The token found is mapped as well: without it, COLOR indexed BLACK next to NOIR (MCP audit, 29/11/2026).
		///////////////////

		if (attrConf.getParser().getTokenMatch() != null) {
			final String token = findToken(string, attrConf.getParser().getTokenMatch());
			if (token == null) {
				throw new ValidationException("Token " + string + " does not match  any fixed attribute ");
			}
			string = attrConf.getMappings().getOrDefault(token, token);
		}

		////////////////////////////////////
		// Applying specific parser instance
		/////////////////////////////////////

		if (!StringUtils.isEmpty(attrConf.getParser().getClazz())) {
			try {
				final AttributeParser parser = attrConf.getParserInstance();
				string = parser.parse(rawValue, attrConf, vConf);
			} catch (final ResourceNotFoundException e) {
				dedicatedLogger.warn("Error while applying specific parser for {}", attrConf.getParser().getClazz(), e);
				throw new ValidationException(e.getMessage());
			} catch (final Exception e) {
				dedicatedLogger.error("Unexpected exception while parsing {} with {}", string,
						attrConf.getParser().getClazz(), e);
				throw new ValidationException(e.getMessage());
			}
		}

		if (AttributeType.NUMERIC.equals(attrConf.getFilteringType())) {
			string = sanitizeNumericValue(string);
			checkBounds(string, attrConf, vConf);
		}

		return string;

	}

	/**
	 * Finds the {@code parser.tokenMatch} token of a value (GOU-2998). A token only matches a whole word: when it
	 * starts with a letter or a digit, it starts the value or follows a character that is neither a letter nor a digit;
	 * when it ends with a letter or a digit, it ends the value or precedes such a character. Accented letters count as
	 * letters, so GRIS is not found in GRISÂTRE, OR is not found in MULTICOLORE, CORAL or IVORY, and RED is not found
	 * in MULTICOLORED. A token that ends with {@code +} needs no bound after it: "A+++10%" and "A+++E" give A+++.
	 * {@code \b} is not used: it cannot end a token on a {@code +}.
	 * <p>
	 * The order of the list is the priority: the first token found wins ("NOIR / ARGENT" gives NOIR, "N-ST" gives N).
	 * An occurrence that lies inside the occurrence of a longer token found in the same value is ignored, so A++ and
	 * A are not found in A+++, INTÉGRÉ is not found in SEMI-INTÉGRÉ and OLED is not found in QD-OLED, whatever their
	 * place in the list.
	 *
	 * @param value  normalized value
	 * @param tokens tokens of the attribute, in their configured order
	 * @return the token found, or {@code null} when none is found as a whole word
	 */
	static String findToken(String value, List<String> tokens) {
		Map<String, List<Span>> found = new LinkedHashMap<>();
		for (String token : tokens) {
			List<Span> occurrences = wholeWordOccurrences(value, token);
			if (!occurrences.isEmpty()) {
				found.putIfAbsent(token, occurrences);
			}
		}
		for (Map.Entry<String, List<Span>> entry : found.entrySet()) {
			for (Span occurrence : entry.getValue()) {
				if (!insideALongerToken(occurrence, found)) {
					return entry.getKey();
				}
			}
		}
		return null;
	}

	/**
	 * Occurrences of a token that are not glued to a word: no letter or digit right before a token that starts with a
	 * letter or a digit, and none right after a token that ends with one. Every occurrence is checked: in "ORANGE OR",
	 * the first OR is part of a word, the second one is not.
	 */
	private static List<Span> wholeWordOccurrences(String value, String token) {
		if (token == null || token.isEmpty()) {
			return List.of();
		}
		boolean boundBefore = Character.isLetterOrDigit(token.codePointAt(0));
		boolean boundAfter = Character.isLetterOrDigit(token.codePointBefore(token.length()));
		List<Span> occurrences = new ArrayList<>();
		for (int start = value.indexOf(token); start >= 0; start = value.indexOf(token, start + 1)) {
			int end = start + token.length();
			boolean wordBefore = boundBefore && start > 0 && Character.isLetterOrDigit(value.codePointBefore(start));
			boolean wordAfter = boundAfter && end < value.length()
					&& Character.isLetterOrDigit(value.codePointAt(end));
			if (!wordBefore && !wordAfter) {
				occurrences.add(new Span(start, end));
			}
		}
		return occurrences;
	}

	private static boolean insideALongerToken(Span occurrence, Map<String, List<Span>> found) {
		return found.values().stream().flatMap(List::stream).anyMatch(other -> other.contains(occurrence));
	}

	/** Position of a token occurrence in a value, end excluded. */
	private record Span(int start, int end) {

		/** Tells whether another, shorter occurrence lies inside this one. */
		boolean contains(Span other) {
			return end - start > other.end - other.start && start <= other.start && other.end <= end;
		}
	}

	/**
	 * Converts "165 cm" with the {@code parser.unitFactors} of the attribute (0.3937 for cm gives "64.96"). A value
	 * without unit, or with an unlisted unit, is returned unchanged.
	 */
	static String applyUnitFactor(String value, AttributeConfig attrConf) {
		Map<String, Double> factors = attrConf.getParser().getUnitFactors();
		if (factors == null || factors.isEmpty()) {
			return value;
		}
		Matcher matcher = NUMBER_WITH_UNIT_PATTERN.matcher(value);
		if (!matcher.matches()) {
			return value;
		}
		String unit = matcher.group(2);
		return factors.entrySet().stream()
				.filter(entry -> entry.getKey().equalsIgnoreCase(unit))
				.findFirst()
				.map(entry -> new java.math.BigDecimal(matcher.group(1).replace(',', '.'))
						.multiply(java.math.BigDecimal.valueOf(entry.getValue()))
						.setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString())
				.orElse(value);
	}

	/**
	 * Rejects a numeric value outside the plausible range of the attribute: the {@code parsers.bounds} of the
	 * vertical when it bounds the attribute, else the {@code parser.minValue} / {@code parser.maxValue} of the
	 * attribute.
	 *
	 * @throws ValidationException when the value is out of bounds
	 */
	static void checkBounds(String numeric, AttributeConfig attrConf, VerticalConfig vConf) throws ValidationException {
		NumericBoundsConfig bounds = vConf == null || vConf.getParsers() == null ? null
				: vConf.getParsers().boundsFor(attrConf.getKey());
		if (bounds == null) {
			bounds = new NumericBoundsConfig(attrConf.getParser().getMinValue(), attrConf.getParser().getMaxValue());
		}
		if (!bounds.contains(Double.parseDouble(numeric))) {
			throw new ValidationException("Implausible value " + numeric + " for attribute " + attrConf.getKey()
					+ ", outside " + bounds);
		}
	}

	/**
	 * Tells whether the attribute is a power expressed in watts, whose values must be converted to W.
	 */
	private static boolean isWattAttribute(AttributeConfig attrConf) {
		return AttributeType.NUMERIC.equals(attrConf.getFilteringType()) && attrConf.getSuffix() != null
				&& "W".equals(attrConf.getSuffix().get("default"));
	}

	/**
	 * @return the unit configured for the values that {@code rawName} sends without a unit, or {@code null}
	 */
	private static String unitlessUnit(AttributeConfig attrConf, String rawName) {
		Map<String, String> sourceUnits = attrConf.getParser().getSourceUnits();
		if (rawName == null || sourceUnits == null || sourceUnits.isEmpty()) {
			return null;
		}
		String name = IdHelper.normalizeAttributeName(rawName);
		return sourceUnits.entrySet().stream()
				.filter(entry -> name.equals(IdHelper.normalizeAttributeName(entry.getKey())))
				.map(Map.Entry::getValue)
				.findFirst()
				.orElse(null);
	}

	/**
	 * Rewrites a power with an explicit unit into plain watts: "1,2 KW" gives "1200", "1 200 W" gives "1200",
	 * "0,85 kWh/h" gives "850" and "0, 3 W" gives "0.3". A value without a unit, or that does not look like a power,
	 * is returned unchanged.
	 *
	 * @param raw raw datasource value
	 * @return the value in watts, or {@code raw} when no unit is recognised
	 * @throws ValidationException when the value is an energy (kWh, kWh/an), not a power
	 */
	static String powerToWatts(String raw) throws ValidationException {
		return powerToWatts(raw, null);
	}

	/**
	 * Same as {@link #powerToWatts(String)}; a number alone is read in {@code unitlessUnit} when one is given
	 * ("1.1" in kWh/h gives "1100").
	 *
	 * @param raw          raw datasource value
	 * @param unitlessUnit unit of a value without a unit, or {@code null} to return such a value unchanged
	 * @return the value in watts, or {@code raw} when no unit is recognised
	 * @throws ValidationException when the value is an energy (kWh, kWh/an), not a power
	 */
	static String powerToWatts(String raw, String unitlessUnit) throws ValidationException {
		Matcher matcher = POWER_PATTERN.matcher(raw);
		if (!matcher.find()) {
			if (ENERGY_PATTERN.matcher(raw).find()) {
				throw new ValidationException("An energy is not a power in watts: " + raw);
			}
			if (unitlessUnit != null && BARE_NUMBER_PATTERN.matcher(raw).matches()) {
				return powerToWatts(raw.trim() + " " + unitlessUnit, null);
			}
			return raw;
		}
		String number = matcher.group(1).replaceAll("[\\s\u00a0\u202f]", "").replace(',', '.');
		String unit = matcher.group(2).toLowerCase(java.util.Locale.ROOT);
		java.math.BigDecimal watts = new java.math.BigDecimal(number);
		if (unit.startsWith("k")) {
			watts = watts.multiply(java.math.BigDecimal.valueOf(1000));
		} else if (unit.startsWith("m")) {
			watts = watts.movePointLeft(3);
		}
		return watts.stripTrailingZeros().toPlainString();
	}

	/**
	 * Joins the space-grouped thousands of a raw value: "1 400 tr/min" gives
	 * "1400 tr/min" and "1 200,5" gives "1200,5". A space that does not sit
	 * between a group of 1 to 3 digits and a group of exactly 3 digits is kept, so
	 * "1400 120" and "52 kWh 100 cycles" are unchanged.
	 *
	 * @param value raw datasource value
	 * @return the value without its thousands separators
	 */
	static String joinThousands(String value) {
		return THOUSANDS_PATTERN.matcher(value)
				.replaceAll(match -> THOUSANDS_SEPARATOR_PATTERN.matcher(match.group()).replaceAll(""));
	}

	/**
	 * Extracts the first decimal-compatible number from a value and normalizes the
	 * decimal separator.
	 *
	 * @param value parsed numeric candidate
	 * @return Java-compatible decimal string
	 * @throws ValidationException when no parseable number exists
	 */
	private String sanitizeNumericValue(String value) throws ValidationException {
		if (StringUtils.isBlank(value)) {
			throw new ValidationException("Empty numeric attribute");
		}

		String stripped = QUOTE_MARK_PATTERN.matcher(value).replaceAll("");

		String normalized = StringUtils.normalizeSpace(stripped);
		Matcher matcher = NUMERIC_EXTRACT_PATTERN.matcher(normalized);

		if (!matcher.find()) {
			throw new ValidationException("Attribute is expected to be numeric : " + value);
		}

		String numericCandidate = matcher.group().replace(",", ".");

		try {
			Double.parseDouble(numericCandidate);
		} catch (NumberFormatException e) {
			throw new ValidationException("Attribute is expected to be numeric : " + value);
		}

		return numericCandidate;
	}

	/**
	 * Tells whether Icecat contributed at least one value to this attribute.
	 *
	 * <p>Icecat taxonomy identifiers are resolved from the attribute label, which is
	 * not source-specific: without this guard an EPREL or merchant field would
	 * silently acquire an Icecat identifier from a coincidentally similar label.
	 *
	 * @param attr product attribute carrying its per-datasource contributions
	 * @return {@code true} when one of the sources is the Icecat datasource
	 */
	private static boolean hasIcecatSource(ProductAttribute attr) {
		Set<SourcedAttribute> sources = attr.getSource();
		if (sources == null) {
			return false;
		}
		return sources.stream()
				.anyMatch(source -> IcecatConstants.DATASOURCE_NAME.equalsIgnoreCase(source.getDataSourcename()));
	}

	/**
	 * Replaces an elected brand unknown to the brand referential by a reviewed brand that another datasource
	 * offers (GOU-4052). The first brand offered takes the referentiel slot, so a marketplace seller name
	 * ("MULAN COSMETIC", "SUPERMERCHANTPL" on joom.com) kept it against the manufacturer named by every other
	 * source. As when EPREL leaves (GOU-3106), the reviewed brand of the first datasource in name order wins.
	 * The seller name is dropped: it has no datasource key, and its source re-asserts it on its next fragment.
	 *
	 * @param data product whose brand was just elected
	 */
	void preferReviewedBrand(Product data) {
		String elected = data.brand();
		if (StringUtils.isBlank(elected) || brandService.reviewedCanonicalName(elected).isPresent()) {
			return;
		}
		data.getAkaBrands().entrySet().stream()
				.filter(e -> StringUtils.isNotBlank(e.getValue()) && !e.getValue().equals(elected))
				.filter(e -> brandService.reviewedCanonicalName(e.getValue()).isPresent())
				.min(Map.Entry.comparingByKey())
				.ifPresent(e -> {
					dedicatedLogger.info("Replacing unreviewed brand {} by {} for {}", elected, e.getValue(), data.getId());
					data.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, e.getValue());
				});
	}

	private String resolveBrandName(String rawBrand, VerticalConfig vConf) {
		if (StringUtils.isBlank(rawBrand)) {
			return rawBrand;
		}
		Brand brand = brandService.resolve(rawBrand, vConf.getBrandsAlias());
		return brand.getBrandName();
	}

}
