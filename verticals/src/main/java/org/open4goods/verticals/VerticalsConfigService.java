package org.open4goods.verticals;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.eprel.EprelModelAliasTable;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.product.ProductNature;

import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.BuyingGuide;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.NudgeToolConfig;
import org.open4goods.model.vertical.NudgeToolScore;
import org.open4goods.model.vertical.NudgeToolSubsetGroup;
import org.open4goods.model.vertical.RefineGroup;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalSubCategory;
import org.open4goods.model.vertical.VerticalSubset;
import org.open4goods.model.vertical.matrix.AttributeMatrix;
import org.open4goods.model.vertical.matrix.MatrixStatus;
import org.open4goods.services.serialisation.exception.SerialisationException;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;

import jakarta.annotation.PreDestroy;

/**
 * This service is in charge to provide the Verticals configurations.
 * Configurations are provided from the classpath AND from a git specific
 * project (fresh local clone on app startup)
 *
 * @author goulven
 *
 */
public class VerticalsConfigService {

	public static final Logger logger = LoggerFactory.getLogger(VerticalsConfigService.class);

	/**
	 * Property forcing the ImpactScore methodology version per vertical, for example {@code tv:2} (beta pilot) or
	 * {@code tv:1} (production rollback). Rendered from the GitHub Environment variable
	 * {@code IMPACTSCORE_METHODOLOGY_OVERRIDES} for api, front-api and ui together.
	 */
	public static final String METHODOLOGY_VERSION_OVERRIDES_PROPERTY = "impactscore.methodology-version-overrides";

	/**
	 * Property listing the verticals whose V2 matrix takes the brand criteria (GOU-4406), comma-separated; blank or
	 * {@code none}: none. api, which sets the {@code BRAND_RELIABILITY} score, and front-api, which exposes the matrix
	 * and its revision, must receive the same value (GOU-4408, {@code BrandCriteriaVerticalsParityTest} of front-api).
	 */
	public static final String BRAND_CRITERIA_VERTICALS_PROPERTY = "impactscore.brand-reliability-verticals";

	/**
	 * Property listing the verticals whose {@code v2.reservedPlaces} block applies (GOU-5744), comma-separated; blank or
	 * {@code none}: none. api, which ranks the products, and front-api, which sorts the lists and exposes the rule, must
	 * receive the same value ({@code BrandCriteriaVerticalsParityTest} of front-api).
	 */
	public static final String RESERVED_PLACES_VERTICALS_PROPERTY = "impactscore.reserved-places-verticals";

	/**
	 * Property listing the verticals in ImpactScore version 3 whose products without offers nor score are scored too, out
	 * of the ranking (GOU-5820), comma-separated; blank or {@code none}: none. api, which scores them, front-api and ui, which
	 * tell the current scores ({@link ImpactScoreConfig#requiredRevisionWithoutOffers()}), must receive the same value
	 * ({@code BrandCriteriaVerticalsParityTest} of front-api).
	 */
	public static final String SCORE_WITHOUT_OFFERS_VERTICALS_PROPERTY = "impactscore.score-without-offers-verticals";

	private static final String DEFAULT_CONFIG_FILENAME = "_default.yml";

	private final List<String> configPaths = new ArrayList<>();
	private final List<String> impactScorePaths = new ArrayList<>();

	private static final String CLASSPATH_VERTICALS_DEFAULT = "classpath:verticals/_default.yml";
	private static final String CLASSPATH_ATTRIBUTES = "classpath*:attributes/*.yml";
	private static final String CLASSPATH_MATRICES = "classpath*:matrices/*.yml";
	/** Matrix of the products without vertical ({@code matrices/_default.yml}). */
	static final String DEFAULT_MATRIX_ID = "_default";
	/** Fields of the vertical YAML replaced by the attribute matrix (ADR 0024): the loader refuses them. */
	private static final List<String> RETIRED_VERTICAL_FIELDS = List.of("attributesConfig", "icecatTaxonomyId");
	private static final String CLASSPATH_CATEGORIES = "classpath*:categories/*/*.yml";
	private static final String CLASSPATH_GUIDES = "classpath*:guides/*/**/*.md";
	private static final String CLASSPATH_EPREL_MODEL_ALIASES = "classpath*:eprel-model-aliases/*/*.yml";
	private static final String CLASSPATH_IMPACT_SCORES_DEFAULT = "classpath:/verticals/impactscores/_default.yml";
	/** Frozen scales of ImpactScore version 3, {@code <vertical>.v3.yml}: out of the glob of the configurations. */
	private static final String CLASSPATH_IMPACT_SCORE_SCALES = "classpath:/verticals/impactscores/scales/";
	private static final String CLASSPATH_ASSISTANTS = "classpath:/assistant/*.yml";

	private SerialisationService serialisationService;

	private final Map<String, VerticalConfig> configs = new ConcurrentHashMap<>(100);
	private final Map<String, NudgeToolConfig> assistantConfigs = new ConcurrentHashMap<>(50);

	/** French guides stored under {@code guides/default/}, served at {@code /guides/{slug}}. */
	private final List<BuyingGuide> defaultGuides = new CopyOnWriteArrayList<>();

	// The cache of categories to verticalconfig association. datasource (or all) ->
	// category -> VerticalConfig
	private final Map<String, Map<String, VerticalConfig>> categoriesToVertical = new ConcurrentHashMap<>();

	/**
	 * Datasource under which a product holds the name of its Icecat category ({@code categoriesByDatasources}).
	 */
	static final String ICECAT_CATEGORIES_DATASOURCE = "icecat.biz.yml";

	/** Datasource whose feed sends one category in two formats, see {@link #matchingKey(String, String)} (GOU-4945). */
	static final String MANOMANO_DATASOURCE = "ManoMano FR";

	/** Datasource whose feed sends one category in four formats, see {@link #matchingKey(String, String)} (GOU-5179). */
	static final String DARTY_DATASOURCE = "Darty FR";

	/** The vertical of each {@code matchingIcecatCategoryIds} entry (GOU-4372). */
	private volatile Map<Integer, VerticalConfig> icecatCategoryIdToVertical = Map.of();

	/** Compiled {@code excludingPatternsFromTitles} and {@code keepingPatternsFromTitles}, by expression. */
	private final Map<String, Pattern> titlePatterns = new ConcurrentHashMap<>();

	private Map<String, VerticalConfig> byUrl = new HashMap<>();

	private Map<String, String> toLang = new HashMap<>();

	private Map<Integer, VerticalConfig> byTaxonomy = new HashMap<>();

	private Map<Integer, VerticalConfig> byIcecatCategoryId = new HashMap<>();

	private Map<String, AttributeConfig> attributeCatalog = new HashMap<>();

	/** Attribute matrices of {@code matrices/*.yml}, by vertical id (ADR 0024). */
	private Map<String, AttributeMatrix> matrices = new HashMap<>();

	private ResourcePatternResolver resourceResolver;

	//
	private final ExecutorService executorService = Executors.newFixedThreadPool(1);

	private GoogleTaxonomyService googleTaxonomyService;

	// The default config
	private VerticalConfig defaultConfig;

	/** ImpactScore methodology version forced per vertical id (impactscore.methodology-version-overrides). */
	private final Map<String, Integer> methodologyVersionOverrides;

	/** Verticals whose V2 matrix takes its brand criteria (impactscore.brand-reliability-verticals, GOU-4406). */
	private final Set<String> brandCriteriaVerticals;

	/** Verticals whose first places are reserved (impactscore.reserved-places-verticals, GOU-5744). */
	private final Set<String> reservedPlacesVerticals;

	/** Verticals whose products without offers nor score are scored too (impactscore.score-without-offers-verticals, GOU-5820). */
	private final Set<String> scoreWithoutOffersVerticals;

	/** Whether a vertical in ImpactScore version 3 may use a provisional scale: a simulation or a test only. */
	private final boolean provisionalScalesAllowed;

	public VerticalsConfigService(SerialisationService serialisationService,
			GoogleTaxonomyService googleTaxonomyService, ResourcePatternResolver resourceResolver) {
		this(serialisationService, googleTaxonomyService, resourceResolver, null);
	}

	/**
	 * Builds the service and loads the configurations.
	 *
	 * @param serialisationService        YAML reader
	 * @param googleTaxonomyService       taxonomy updated with the loaded verticals
	 * @param resourceResolver            classpath resolver
	 * @param methodologyVersionOverrides value of {@code impactscore.methodology-version-overrides}, for example
	 *                                    {@code tv:2}; blank or {@code none} forces nothing. api, front-api and ui
	 *                                    must receive the same value.
	 * @throws IllegalStateException when the override is malformed or a vertical's effective ImpactScore
	 *                               methodology is unusable: the service does not start
	 */
	public VerticalsConfigService(SerialisationService serialisationService,
			GoogleTaxonomyService googleTaxonomyService, ResourcePatternResolver resourceResolver,
			String methodologyVersionOverrides) {
		this(serialisationService, googleTaxonomyService, resourceResolver, methodologyVersionOverrides, Set.of());
	}

	/**
	 * Builds the service and loads the configurations.
	 *
	 * @param brandCriteriaVerticals ids of the verticals whose V2 matrix takes the brand criteria of its {@code v2}
	 *                               block ({@code impactscore.brand-reliability-verticals}, GOU-4406); none by default
	 * @throws IllegalStateException as {@link #VerticalsConfigService(SerialisationService, GoogleTaxonomyService,
	 *                               ResourcePatternResolver, String)}, or when a listed vertical has no ImpactScore
	 */
	public VerticalsConfigService(SerialisationService serialisationService,
			GoogleTaxonomyService googleTaxonomyService, ResourcePatternResolver resourceResolver,
			String methodologyVersionOverrides, Set<String> brandCriteriaVerticals) {
		this(serialisationService, googleTaxonomyService, resourceResolver, methodologyVersionOverrides,
				brandCriteriaVerticals, Set.of());
	}

	/**
	 * Builds the service and loads the configurations.
	 *
	 * @param reservedPlacesVerticals ids of the verticals whose {@code v2.reservedPlaces} block applies
	 *                                ({@code impactscore.reserved-places-verticals}, GOU-5744); none by default
	 * @throws IllegalStateException as the other constructors, or when a listed vertical has no such block
	 */
	public VerticalsConfigService(SerialisationService serialisationService,
			GoogleTaxonomyService googleTaxonomyService, ResourcePatternResolver resourceResolver,
			String methodologyVersionOverrides, Set<String> brandCriteriaVerticals, Set<String> reservedPlacesVerticals) {
		this(serialisationService, googleTaxonomyService, resourceResolver, methodologyVersionOverrides,
				brandCriteriaVerticals, reservedPlacesVerticals, Set.of());
	}

	/**
	 * Builds the service and loads the configurations.
	 *
	 * @param scoreWithoutOffersVerticals ids of the verticals in version 3 whose products without offers nor score are
	 *                                    scored too ({@code impactscore.score-without-offers-verticals}, GOU-5820); none
	 *                                    by default
	 * @throws IllegalStateException as the other constructors, or when a listed vertical is not in version 3
	 */
	public VerticalsConfigService(SerialisationService serialisationService,
			GoogleTaxonomyService googleTaxonomyService, ResourcePatternResolver resourceResolver,
			String methodologyVersionOverrides, Set<String> brandCriteriaVerticals, Set<String> reservedPlacesVerticals,
			Set<String> scoreWithoutOffersVerticals) {
		this(serialisationService, googleTaxonomyService, resourceResolver, methodologyVersionOverrides,
				brandCriteriaVerticals, reservedPlacesVerticals, scoreWithoutOffersVerticals, false);
	}

	/**
	 * Builds the service and loads the configurations, for a simulation or a test. No service uses this constructor and
	 * no property gives {@code provisionalScalesAllowed}: a deployed vertical never rates on a provisional scale.
	 *
	 * @param provisionalScalesAllowed {@code true} to accept the scales marked {@code provisional}
	 *                                 ({@code docs/impactscore/v3-design.md}, section 3)
	 * @throws IllegalStateException as the other constructors
	 */
	public VerticalsConfigService(SerialisationService serialisationService,
			GoogleTaxonomyService googleTaxonomyService, ResourcePatternResolver resourceResolver,
			String methodologyVersionOverrides, Set<String> brandCriteriaVerticals, Set<String> reservedPlacesVerticals,
			boolean provisionalScalesAllowed) {
		this(serialisationService, googleTaxonomyService, resourceResolver, methodologyVersionOverrides,
				brandCriteriaVerticals, reservedPlacesVerticals, Set.of(), provisionalScalesAllowed);
	}

	/** Every setting at once, for the constructors above and the tests of this package. */
	VerticalsConfigService(SerialisationService serialisationService,
			GoogleTaxonomyService googleTaxonomyService, ResourcePatternResolver resourceResolver,
			String methodologyVersionOverrides, Set<String> brandCriteriaVerticals, Set<String> reservedPlacesVerticals,
			Set<String> scoreWithoutOffersVerticals, boolean provisionalScalesAllowed) {
		super();
		this.provisionalScalesAllowed = provisionalScalesAllowed;
		this.brandCriteriaVerticals = Set.copyOf(brandCriteriaVerticals);
		this.reservedPlacesVerticals = Set.copyOf(reservedPlacesVerticals);
		this.scoreWithoutOffersVerticals = Set.copyOf(scoreWithoutOffersVerticals);
		this.serialisationService = serialisationService;
		this.googleTaxonomyService = googleTaxonomyService;
		this.resourceResolver = resourceResolver;
		this.methodologyVersionOverrides = ImpactScoreMethodology.parseOverrides(methodologyVersionOverrides);

		// Default paths
		this.configPaths.add("classpath:/verticals/*.yml");
		this.impactScorePaths.add("classpath:/verticals/impactscores/*.yml");

		// initial configs loads
		loadConfigs();

		// Update the google product categories with defined verticals
		getConfigsWithoutDefault().stream().forEach(v -> {
			googleTaxonomyService.updateCategoryWithVertical(v);
		});

	}

	public void addConfigPath(String path) {
		this.configPaths.add(path);
	}

	public void addImpactScorePath(String path) {
		this.impactScorePaths.add(path);
	}

	/**
	 * Loads configs from classpath and from giit repositories. Thread safe
	 * operation, so can be used in refresh
	 */
	// @Scheduled(fixedDelay = 1000 * 60 * 10, initialDelay = 1000 * 60 * 10)
	public synchronized void loadConfigs() {

		Map<String, VerticalConfig> vConfs = new ConcurrentHashMap<>(100);

		attributeCatalog = loadAttributeCatalog();
		matrices = loadMatrices();
		rejectUnknownCatalogVerticals();
		byUrl.clear();
		toLang.clear();
		byTaxonomy.clear();
		byIcecatCategoryId.clear();

		// Setting the default config
		try {
			Resource r = resourceResolver.getResource(CLASSPATH_VERTICALS_DEFAULT);
			byte[] yaml;
			try (InputStream inputStream = r.getInputStream()) {
				yaml = inputStream.readAllBytes();
			}
			rejectRetiredFields(yaml, DEFAULT_CONFIG_FILENAME);
			defaultConfig = serialisationService.getYamlMapper().readValue(yaml, VerticalConfig.class);
		} catch (AttributeMatrixException e) {
			throw e;
		} catch (Exception e) {
			logger.error("Cannot load  default config from {}", CLASSPATH_VERTICALS_DEFAULT, e);
		}

		/////////////////////////////////////////
		// Load configurations from classpath
		/////////////////////////////////////////

		Map<String, ImpactScoreConfig> impactScores = loadImpactScoreConfigs();
		refreshAssistantConfigs();

		for (VerticalConfig uc : loadFromClasspath(impactScores)) {
			logger.info("Adding config {} from classpath", uc.getId());
			vConfs.put(uc.getId(), uc);
		}
		applyImpactScoreMethodologies(vConfs);
		// The default config is copied into each vertical before its matrix applies: it gets its own matrix last
		applyMatrix(defaultConfig, DEFAULT_MATRIX_ID);
		matrices.keySet().stream()
				.filter(id -> !DEFAULT_MATRIX_ID.equals(id) && !vConfs.containsKey(id))
				.forEach(id -> logger.warn("Attribute matrix matrices/{}.yml has no vertical", id));
		// Switching confs
		synchronized (configs) {
			configs.clear();
			configs.putAll(vConfs);
		}

		// Associating categoriesToVertical
		synchronized (categoriesToVertical) {
			Map<String, Map<String, VerticalConfig>> byDatasource = categoriesToVertical(configs.values());
			categoriesToVertical.clear();
			categoriesToVertical.putAll(byDatasource);
		}

		icecatCategoryIdToVertical = icecatCategoryIdToVertical(configs.values());

		// Associati

		// Mapping url to i18n
		getConfigsWithoutDefault().forEach(vc -> vc.getI18n().forEach((key, value) -> {

			toLang.put(value.getVerticalHomeUrl(), key);
			byUrl.put(value.getVerticalHomeUrl(), vc);
			byTaxonomy.put(vc.getGoogleTaxonomyId(), vc);
			if (vc.getIcecatTaxonomyId() != null) {
				byIcecatCategoryId.put(vc.getIcecatTaxonomyId(), vc);
			}
		}));

	}

	/**
	 * Applies the environment override of the ImpactScore methodology version, checks that every vertical's
	 * effective methodology is usable and computes the methodology revisions. Outside {@code try}: an error fails
	 * the startup instead of leaving a vertical on another methodology than the one requested.
	 *
	 * @param vConfs the loaded verticals, by id
	 * @throws IllegalStateException when an override names an unknown vertical or a vertical without ImpactScore,
	 *                               or when an effective methodology is unusable
	 */
	private void applyImpactScoreMethodologies(Map<String, VerticalConfig> vConfs) {
		for (Entry<String, Integer> override : methodologyVersionOverrides.entrySet()) {
			VerticalConfig vertical = vConfs.get(override.getKey());
			if (vertical == null || vertical.getImpactScoreConfig() == null) {
				throw new IllegalStateException("impactscore.methodology-version-overrides: " + override.getKey()
						+ " is not a vertical with an ImpactScore configuration");
			}
		}
		for (String brandVertical : brandCriteriaVerticals) {
			VerticalConfig vertical = vConfs.get(brandVertical);
			if (vertical == null || vertical.getImpactScoreConfig() == null) {
				throw new IllegalStateException("impactscore.brand-reliability-verticals: " + brandVertical
						+ " is not a vertical with an ImpactScore configuration");
			}
		}
		for (String reservedVertical : reservedPlacesVerticals) {
			VerticalConfig vertical = vConfs.get(reservedVertical);
			if (vertical == null || vertical.getImpactScoreConfig() == null
					|| vertical.getImpactScoreConfig().getV2() == null
					|| vertical.getImpactScoreConfig().getV2().getReservedPlaces() == null) {
				throw new IllegalStateException(RESERVED_PLACES_VERTICALS_PROPERTY + ": " + reservedVertical
						+ " is not a vertical with a v2.reservedPlaces block");
			}
		}
		for (VerticalConfig vertical : vConfs.values()) {
			ImpactScoreConfig impactScoreConfig = vertical.getImpactScoreConfig();
			if (impactScoreConfig == null) {
				continue;
			}
			impactScoreConfig.setReservedPlacesEnabled(reservedPlacesVerticals.contains(vertical.getId()));
			impactScoreConfig.setMethodologyVersionOverride(methodologyVersionOverrides.get(vertical.getId()));
			impactScoreConfig.setBrandCriteriaEnabled(brandCriteriaVerticals.contains(vertical.getId()));
			if (impactScoreConfig.isV3Active()) {
				impactScoreConfig.setScale(readScale(vertical.getId()));
			}
			List<String> errors = ImpactScoreMethodology.blockingErrors(impactScoreConfig, vertical,
					provisionalScalesAllowed);
			if (!errors.isEmpty()) {
				throw new IllegalStateException("ImpactScore methodology of vertical " + vertical.getId()
						+ " is unusable: " + String.join("; ", errors));
			}
			List<String> dormant = ImpactScoreMethodology.dormantV2Errors(impactScoreConfig, vertical);
			if (!dormant.isEmpty()) {
				logger.warn("ImpactScore v2 block of vertical {} is invalid (not active): {}", vertical.getId(),
						String.join("; ", dormant));
			}
			List<String> dormantV3 = ImpactScoreMethodology.dormantV3Errors(impactScoreConfig, vertical);
			if (!dormantV3.isEmpty()) {
				logger.warn("ImpactScore v3 block of vertical {} is invalid (not active): {}", vertical.getId(),
						String.join("; ", dormantV3));
			}
			List<String> checks = ImpactScoreMethodology.criteriaCheckErrors(impactScoreConfig);
			if (!checks.isEmpty()) {
				logger.warn("ImpactScore v2.criteriaChecks of vertical {} are invalid (post-batch guard only, not "
						+ "blocking, no score change): {}", vertical.getId(), String.join("; ", checks));
			}
			List<String> rationales = impactScoreConfig.isV3Active()
					? ImpactScoreMethodology.rationaleWarnings(impactScoreConfig)
					: List.of();
			if (!rationales.isEmpty()) {
				// While version 3 is off the block is still being written: nothing is published from it
				logger.warn("ImpactScore v3.criteriaRationales of vertical {} is incomplete (shown as it is, not "
						+ "blocking, no score change): {}", vertical.getId(), String.join("; ", rationales));
			}
			impactScoreConfig.refreshMethodologyRevision();
			impactScoreConfig.refreshScaleRevision(vertical.getAttributesConfig());
			if (impactScoreConfig.getMethodologyVersionOverride() != null) {
				logger.warn("ImpactScore methodology of vertical {} forced to version {} by the environment",
						vertical.getId(), impactScoreConfig.getMethodologyVersionOverride());
			}
			logger.info("ImpactScore methodology of vertical {}: version {}, revision {}", vertical.getId(),
					impactScoreConfig.effectiveMethodologyVersion(), impactScoreConfig.getMethodologyRevision());
		}
		for (String listed : scoreWithoutOffersVerticals) {
			VerticalConfig vertical = vConfs.get(listed);
			ImpactScoreConfig impactScoreConfig = vertical == null ? null : vertical.getImpactScoreConfig();
			if (impactScoreConfig == null || !impactScoreConfig.isV3Active()) {
				throw new IllegalStateException(SCORE_WITHOUT_OFFERS_VERTICALS_PROPERTY + ": " + listed
						+ " is not a vertical in ImpactScore version 3");
			}
			impactScoreConfig.setScoredWithoutOffers(true);
		}
	}

	/**
	 * Reads the frozen scale of a vertical. Called for a vertical in version 3 only: with version 3 off, the startup
	 * depends on no scale file.
	 *
	 * @param verticalId the vertical
	 * @return the scale, {@code null} when the vertical has no scale file
	 * @throws IllegalStateException when the file cannot be read: the service does not start
	 */
	ImpactScoreScale readScale(String verticalId) {
		Resource resource = resourceResolver.getResource(CLASSPATH_IMPACT_SCORE_SCALES + verticalId + ".v3.yml");
		if (!resource.exists()) {
			return null;
		}
		try (InputStream inputStream = resource.getInputStream()) {
			return serialisationService.fromYaml(inputStream, ImpactScoreScale.class);
		} catch (Exception e) {
			throw new IllegalStateException("Cannot read the ImpactScore scale of vertical " + verticalId, e);
		}
	}

	/**
	 * Reloads assistant definitions from the classpath.
	 */
	private void refreshAssistantConfigs() {
		Map<String, NudgeToolConfig> loadedConfigs = new ConcurrentHashMap<>(50);
		Resource[] resources;
		try {
			resources = resourceResolver.getResources(CLASSPATH_ASSISTANTS);
		} catch (IOException e) {
			logger.error("Cannot load assistants from {} : {}", CLASSPATH_ASSISTANTS, e.getMessage());
			return;
		}

		for (Resource resource : resources) {
			String filename = resource.getFilename();
			if (filename == null || !filename.endsWith(".yml")) {
				logger.warn("Skipping assistant resource without filename: {}", resource);
				continue;
			}
			String id = filename.substring(0, filename.length() - 4);
			try (InputStream inputStream = resource.getInputStream()) {
				NudgeToolConfig config = serialisationService.fromYaml(inputStream, NudgeToolConfig.class);
				if (config != null) {
					loadedConfigs.put(id, config);
					logger.info("Loaded assistant config {}", id);
				}
			} catch (Exception e) {
				logger.error("Cannot retrieve assistant config : {}", filename, e);
			}
		}

		synchronized (assistantConfigs) {
			assistantConfigs.clear();
			assistantConfigs.putAll(loadedConfigs);
		}
	}

	/**
	 * Retrieve the assistant configuration by its identifier.
	 *
	 * @param assistantId the assistant identifier
	 * @return the assistant configuration, or {@code null} when missing
	 */
	public NudgeToolConfig getAssistantConfigById(String assistantId) {
		return assistantConfigs.get(assistantId);
	}

	/**
	 * Returns all assistant configurations keyed by identifier.
	 *
	 * @return a snapshot of the assistant configurations map
	 */
	public Map<String, NudgeToolConfig> getAssistantConfigs() {
		return Map.copyOf(assistantConfigs);
	}

	/**
	 *
	 * @return the available verticals configurations from classpath
	 */
	private List<VerticalConfig> loadFromClasspath(Map<String, ImpactScoreConfig> impactScores) {
		List<VerticalConfig> ret = new ArrayList<>();

		for (String path : configPaths) {
			try {
				Resource[] resources = resourceResolver.getResources(path);
				for (Resource r : resources) {
					if (expectedDefaultConfig(r)) {
						continue;
					}
					try {
						VerticalConfig config = getConfig(r.getInputStream(), getDefaultConfig(), r.getDescription());

						if (config.getId() == null) {
							logger.error("Vertical config loaded from {} has no ID. Skipping.", r.getFilename());
							continue;
						}

						// Check if ID is unique in the current list
						boolean exists = ret.stream().anyMatch(v -> v.getId().equals(config.getId()));
						if(exists){
							logger.warn("Duplicate Vertical ID found: {}. Skipping {}", config.getId(), r.getFilename());
							continue;
						}

						if (impactScores.containsKey(config.getId())) {
							ImpactScoreConfig isConfig = impactScores.get(config.getId());
							config.setImpactScoreConfig(isConfig);

							// If we have an AI result (likely from JSON), we sync available criteria to match the JSON definition
							// This ensures that criteria defined in JSON take precedence over YAML/default
							if (isConfig.getAiResult() != null && isConfig.getAiResult().getAvailableCriterias() != null) {
								config.setAvailableImpactScoreCriterias(isConfig.getAiResult().getAvailableCriterias());
							}
						}
						if (config.getImpactScoreConfig() != null) {
							config.getImpactScoreConfig().setCohortMarkets(config.getImpactScoreCohortMarkets());
						}

						ret.add(config);
					} catch (AttributeMatrixException e) {
						// A vertical without its matrix, or with a retired field, must not start without its attributes
						throw e;
					} catch (Exception e) {
						logger.error("Error loading vertical config from {}", r.getFilename(), e);
					}
				}
			} catch (IOException e) {
				logger.error("Cannot load verticals from {} : {}", path, e.getMessage());
			}
		}
		mergeExternalSubCategories(ret);
		mergeGuides(ret);
		mergeEprelModelAliases(ret);
		return ret;
	}

	/**
	 * Attaches the EPREL model alias tables found under {@code classpath*:eprel-model-aliases/{vertical-id}/*.yml}
	 * to their vertical (for example the Apple table of the smartphones vertical). A table declaring
	 * {@code enabled: false} is skipped (GOU-4685).
	 *
	 * @param verticalConfigs vertical configurations already loaded from YAML
	 */
	private void mergeEprelModelAliases(List<VerticalConfig> verticalConfigs) {
		Map<String, VerticalConfig> verticalsById = verticalConfigs.stream()
				.filter(Objects::nonNull)
				.filter(config -> config.getId() != null)
				.collect(java.util.stream.Collectors.toMap(
						VerticalConfig::getId,
						Function.identity(),
						(first, ignored) -> first));

		Resource[] resources;
		try {
			resources = resourceResolver.getResources(CLASSPATH_EPREL_MODEL_ALIASES);
		} catch (IOException e) {
			logger.error("Cannot load EPREL model aliases from {} : {}", CLASSPATH_EPREL_MODEL_ALIASES, e.getMessage());
			return;
		}

		for (Resource resource : resources) {
			String filename = resource.getFilename();
			String verticalId = verticalIdFromPathSegment(resource, "/eprel-model-aliases/");
			VerticalConfig target = verticalId == null ? null : verticalsById.get(verticalId);
			if (target == null) {
				logger.warn("EPREL model alias file {} targets unknown vertical id {}. Skipping.", filename, verticalId);
				continue;
			}
			try (InputStream inputStream = resource.getInputStream()) {
				EprelModelAliasTable table = serialisationService.fromYaml(inputStream, EprelModelAliasTable.class);
				if (table == null || table.getModels().isEmpty()) {
					logger.warn("Empty EPREL model alias table in {}", filename);
					continue;
				}
				if (!table.isEnabled()) {
					logger.info("EPREL model alias table {} ({}) is disabled for {}", filename, table.getBrand(), verticalId);
					continue;
				}
				target.getEprelModelAliases().add(table);
				logger.info("Loaded {} EPREL model aliases ({}) for {}", table.getModels().size(), table.getBrand(),
						verticalId);
			} catch (Exception e) {
				logger.error("Cannot load EPREL model alias table : {}", filename, e);
			}
		}
	}

	/**
	 * Merge external sub-category files into their matching vertical config.
	 *
	 * @param verticalConfigs vertical configurations already loaded from YAML
	 */
	private void mergeExternalSubCategories(List<VerticalConfig> verticalConfigs) {
		Map<String, VerticalConfig> verticalsById = verticalConfigs.stream()
				.filter(Objects::nonNull)
				.filter(config -> config.getId() != null)
				.collect(java.util.stream.Collectors.toMap(
						VerticalConfig::getId,
						Function.identity(),
						(first, ignored) -> first));

		Resource[] resources;
		try {
			resources = resourceResolver.getResources(CLASSPATH_CATEGORIES);
		} catch (IOException e) {
			logger.error("Cannot load categories from {} : {}", CLASSPATH_CATEGORIES, e.getMessage());
			return;
		}

		Map<String, List<VerticalSubCategory>> subCategoriesByVerticalId = new LinkedHashMap<>();
		for (Resource resource : resources) {
			String filename = resource.getFilename();
			if (filename == null || !filename.endsWith(".yml") || expectedDefaultConfig(resource)) {
				logger.warn("Skipping categories resource without sub-category filename: {}", resource);
				continue;
			}

			String verticalId = verticalIdFromCategoryResource(resource);
			if (verticalId == null || verticalId.isBlank()) {
				logger.warn("Skipping categories resource without vertical directory: {}", resource);
				continue;
			}

			VerticalConfig target = verticalsById.get(verticalId);
			if (target == null) {
				logger.warn("Categories file {} targets unknown vertical id {}. Skipping.", filename, verticalId);
				continue;
			}

			try (InputStream inputStream = resource.getInputStream()) {
				VerticalSubCategory subCategory = serialisationService.fromYaml(inputStream, VerticalSubCategory.class);
				if (subCategory == null) {
					logger.warn("Empty sub-category config in {}", filename);
					continue;
				}
				subCategoriesByVerticalId.computeIfAbsent(verticalId, ignored -> new ArrayList<>()).add(subCategory);
			} catch (Exception e) {
				logger.error("Cannot retrieve sub-category config : {}", filename, e);
			}
		}

		subCategoriesByVerticalId.forEach((verticalId, externalSubCategories) -> {
			VerticalConfig target = verticalsById.get(verticalId);
			target.setSubCategories(mergeByKey(target.getSubCategories(), externalSubCategories, VerticalSubCategory::getId));
			logger.info("Loaded {} external sub-categories for {}", externalSubCategories.size(), verticalId);
		});
	}

	/**
	 * Lists the buying guides of the classpath in their {@link VerticalConfig}, for the edition of their folder:
	 * <ul>
	 * <li>{@code guides/{vertical-id}/{slug}.md}: French guide, for nudger.fr;</li>
	 * <li>{@code guides/{vertical-id}/{language}/{slug}.md}: guide of the first edition of this language
	 * ({@code de}: {@code de-AT});</li>
	 * <li>{@code guides/default/{slug}.md}: French guide without vertical, see {@link #getDefaultGuides()}.</li>
	 * </ul>
	 * A guide whose front-matter says {@code draft: true} or {@code published: false} is left out: it stays off
	 * the sitemap and the category listings, while the frontend still serves a
	 * draft at its URL for review on beta (see {@link #isListedGuide(Map)}).
	 */
	private void mergeGuides(List<VerticalConfig> verticalConfigs) {
		Map<String, VerticalConfig> verticalsById = verticalConfigs.stream()
				.filter(Objects::nonNull)
				.filter(config -> config.getId() != null)
				.collect(java.util.stream.Collectors.toMap(
						VerticalConfig::getId,
						Function.identity(),
						(first, ignored) -> first));

		Resource[] resources;
		try {
			resources = resourceResolver.getResources(CLASSPATH_GUIDES);
		} catch (IOException e) {
			logger.error("Cannot load guides from {} : {}", CLASSPATH_GUIDES, e.getMessage());
			return;
		}

		for (Resource resource : resources) {
			String relativePath = pathAfterSegment(resource, "/guides/");
			String[] segments = relativePath == null ? new String[0] : relativePath.split("/");
			Edition edition = guideEdition(segments);
			if (edition == null) {
				logger.warn("Skipping guide {}: expected {vertical-id}/{slug}.md or {vertical-id}/{language}/{slug}.md", resource);
				continue;
			}

			String verticalId = segments[0];
			String filename = segments[segments.length - 1];
			Map<?, ?> frontMatter = readGuideFrontMatter(resource);
			if (!isListedGuide(frontMatter)) {
				logger.info("Skipping guide {} of {}: draft or unpublished", filename, verticalId);
				continue;
			}
			Object title = frontMatter.get("title");
			BuyingGuide guide = new BuyingGuide(filename.substring(0, filename.length() - ".md".length()),
					title == null || String.valueOf(title).isBlank() ? null : String.valueOf(title).strip(),
					guideLastModified(frontMatter, resource));

			VerticalConfig target = verticalsById.get(verticalId);
			if (target != null) {
				target.addGuide(edition, guide);
				logger.info("Loaded guide '{}' for vertical '{}' ({})", guide.slug(), verticalId, edition.tag());
			} else if ("default".equals(verticalId) && edition == Edition.DEFAULT) {
				defaultGuides.removeIf(other -> other.slug().equals(guide.slug()));
				defaultGuides.add(guide);
				logger.info("Loaded default guide '{}'", guide.slug());
			} else {
				logger.warn("Guide {} targets no vertical open to guides in {}. Skipping.", relativePath, edition.tag());
			}
		}
	}

	/**
	 * The edition a guide is written for, from its place under {@code guides/}. The French guides have no language
	 * folder, so a {@code fr} folder is refused.
	 *
	 * @param segments path of the file under {@code guides/}, split
	 * @return the edition, or null when the file is not where a guide is expected
	 */
	private static Edition guideEdition(String[] segments) {
		if (segments.length == 2) {
			return Edition.DEFAULT;
		}
		return segments.length != 3 ? null : Arrays.stream(Edition.values())
				.filter(edition -> !edition.isInCatalogueLanguage() && edition.language().equals(segments[1]))
				.findFirst().orElse(null);
	}

	/**
	 * Whether a guide may be listed: its YAML front-matter has neither
	 * {@code draft: true} nor {@code published: false}, the rule the frontend
	 * applies to the {@code docs} collection. A guide without front-matter is
	 * listed. An unreadable file or front-matter is listed too, so that a typo
	 * never removes a published guide from the sitemap.
	 *
	 * @param fields front-matter fields of the guide, see {@link #readGuideFrontMatter(Resource)}
	 * @return false for a draft or an unpublished guide
	 */
	static boolean isListedGuide(Map<?, ?> fields) {
		return !isYamlFlag(fields.get("draft"), true) && !isYamlFlag(fields.get("published"), false);
	}

	/**
	 * The fields of the YAML front-matter (the block between the leading
	 * {@code ---} lines) of a guide; an empty map when the guide has none, or when
	 * the file or its front-matter cannot be read (with a warning).
	 *
	 * @param resource the guide Markdown file
	 * @return the front-matter fields, never null
	 */
	Map<?, ?> readGuideFrontMatter(Resource resource) {
		String frontMatter;
		try (InputStream input = resource.getInputStream()) {
			frontMatter = extractFrontMatter(new String(input.readAllBytes(), StandardCharsets.UTF_8));
		} catch (IOException e) {
			logger.warn("Cannot read guide {} : {}", resource, e.getMessage());
			return Map.of();
		}
		if (frontMatter == null || frontMatter.isBlank()) {
			return Map.of();
		}
		try {
			Map<?, ?> fields = serialisationService.fromYaml(frontMatter, Map.class);
			return fields == null ? Map.of() : fields;
		} catch (SerialisationException e) {
			logger.warn("Cannot parse the front-matter of guide {} : {}", resource, e.getMessage());
			return Map.of();
		}
	}

	/**
	 * The last change date of a guide: its front-matter {@code updatedAt}, or
	 * {@code date} when it has none. An ISO date-time keeps its date part. A
	 * missing or unreadable date gives null: the sitemap then has no
	 * {@code lastmod} for the guide rather than a wrong one.
	 *
	 * @param fields   front-matter fields of the guide
	 * @param resource the guide, for the warning
	 * @return the date, or null
	 */
	LocalDate guideLastModified(Map<?, ?> fields, Resource resource) {
		Object value = fields.get("updatedAt");
		if (value == null || String.valueOf(value).isBlank()) {
			value = fields.get("date");
		}
		if (value == null) {
			return null;
		}
		if (value instanceof Date date) {
			return date.toInstant().atZone(ZoneOffset.UTC).toLocalDate();
		}
		String text = String.valueOf(value).strip();
		if (text.isEmpty()) {
			return null;
		}
		try {
			return LocalDate.parse(text.length() > 10 ? text.substring(0, 10) : text);
		} catch (DateTimeParseException e) {
			logger.warn("Cannot read the date '{}' of guide {}", text, resource);
			return null;
		}
	}

	/**
	 * The YAML front-matter of a Markdown document, without its {@code ---}
	 * delimiters, or null when the document does not start with one.
	 */
	static String extractFrontMatter(String markdown) {
		String content = markdown.startsWith("\uFEFF") ? markdown.substring(1) : markdown;
		String[] lines = content.split("\\R", -1);
		if (lines.length == 0 || !"---".equals(lines[0].strip())) {
			return null;
		}
		StringBuilder frontMatter = new StringBuilder();
		for (int i = 1; i < lines.length; i++) {
			if ("---".equals(lines[i].strip())) {
				return frontMatter.toString();
			}
			frontMatter.append(lines[i]).append('\n');
		}
		return null;
	}

	private static boolean isYamlFlag(Object value, boolean expected) {
		if (value instanceof Boolean flag) {
			return flag == expected;
		}
		return value != null && String.valueOf(value).strip().equalsIgnoreCase(String.valueOf(expected));
	}

	private String verticalIdFromCategoryResource(Resource resource) {
		return verticalIdFromPathSegment(resource, "/categories/");
	}

	private String verticalIdFromPathSegment(Resource resource, String segment) {
		String relativePath = pathAfterSegment(resource, segment);
		int separatorIndex = relativePath == null ? -1 : relativePath.indexOf('/');
		return separatorIndex <= 0 ? null : relativePath.substring(0, separatorIndex);
	}

	/** The path of a resource after the last {@code segment}, or null when it does not have it. */
	private String pathAfterSegment(Resource resource, String segment) {
		try {
			String uri = resource.getURI().toString().replace('\\', '/');
			int segmentIndex = uri.lastIndexOf(segment);
			return segmentIndex < 0 ? null : uri.substring(segmentIndex + segment.length());
		} catch (IOException e) {
			logger.warn("Cannot resolve resource path for {}", resource, e);
			return null;
		}
	}

	private Map<String, ImpactScoreConfig> loadImpactScoreConfigs() {
		Map<String, ImpactScoreConfig> configs = new HashMap<>();
		ImpactScoreConfig defaultImpactScoreConfig = null;

		// Loading default
		try {
			Resource r = resourceResolver.getResource(CLASSPATH_IMPACT_SCORES_DEFAULT);
			if (r.exists()) {
				defaultImpactScoreConfig = serialisationService.fromYaml(r.getInputStream(), ImpactScoreConfig.class);
			}
		} catch (Exception e) {
			logger.error("Cannot load default impact score config from {}", CLASSPATH_IMPACT_SCORES_DEFAULT, e);
		}

		// Single source of truth: impactscores/{v}.yml. The legacy JSON overlay
		// (injectAiResultsFromJson) was removed — every vertical now stores its
		// criteriasPonderation, aiResult and audit fields in the same YAML file.
		for (String path : impactScorePaths) {
			try {
				Resource[] resources = resourceResolver.getResources(path);
				for (Resource r : resources) {
					if (expectedDefaultConfig(r)) {
						continue;
					}
					try (InputStream inputStream = r.getInputStream()) {
						ImpactScoreConfig config = serialisationService.fromYaml(inputStream, ImpactScoreConfig.class);

						if (config == null) {
							logger.warn("Empty impact score config in {}", r.getFilename());
							continue;
						}

						// Merge with the default config for fields the vertical did not redeclare.
						if (defaultImpactScoreConfig != null
								&& config.getMinDistinctValuesForSigma() == null) {
							config.setMinDistinctValuesForSigma(defaultImpactScoreConfig.getMinDistinctValuesForSigma());
						}

						// Backstop: if criteriasPonderation is missing but the aiResult carries
						// criteria_weights, derive the ponderation map. Keeps older configs valid.
						if ((config.getCriteriasPonderation() == null || config.getCriteriasPonderation().isEmpty())
								&& config.getAiResult() != null
								&& config.getAiResult().getCriteriaWeights() != null) {
							Map<String, Double> weights = new HashMap<>();
							for (org.open4goods.model.ai.ImpactScoreAiResult.CriteriaWeight cw : config.getAiResult().getCriteriaWeights()) {
								weights.put(cw.criterion, cw.weight);
							}
							config.setCriteriasPonderation(weights);
							logger.debug("Derived {} weights from aiResult for {}", weights.size(), r.getFilename());
						}

						String key = r.getFilename().replace(".yml", "");
						configs.put(key, config);
					} catch (Exception e) {
						logger.error("Error loading impact score config from {}", r.getFilename(), e);
					}
				}
			} catch (IOException e) {
				logger.error("Cannot load impact scores from {}", path, e);
			}
		}

		return configs;
	}

	private boolean expectedDefaultConfig(Resource r) {
		return r.getFilename().equals(DEFAULT_CONFIG_FILENAME) || r.getFilename().equals("_default.yml");
	}

	private Map<String, AttributeConfig> loadAttributeCatalog() {
		Map<String, AttributeConfig> attributes = new HashMap<>();
		Resource[] resources;
		try {
			resources = resourceResolver.getResources(CLASSPATH_ATTRIBUTES);
		} catch (IOException e) {
			throw new IllegalStateException("Cannot load attributes from " + CLASSPATH_ATTRIBUTES, e);
		}

		for (Resource resource : resources) {
			try (InputStream inputStream = resource.getInputStream()) {
				AttributeConfig attributeConfig = serialisationService.fromYaml(inputStream, AttributeConfig.class);
				if (attributeConfig == null || attributeConfig.getKey() == null) {
					throw new IllegalStateException(
							"Attribute config defined in " + resource.getFilename() + " has no key");
				}

				if (attributeConfig.getPreferredSources() != null
						|| !attributeConfig.getReferentials().getIcecat().isEmpty()) {
					throw new IllegalStateException("Attribute " + attributeConfig.getKey()
							+ " declares preferredSources or referentials.icecat: they belong to the matrices (ADR 0024)");
				}

				if (attributes.containsKey(attributeConfig.getKey())) {
					logger.warn("Duplicate attribute config detected for key {}. Keeping last declared instance.",
							attributeConfig.getKey());
				}

				attributes.put(attributeConfig.getKey(), attributeConfig);
			} catch (Exception e) {
				throw new IllegalStateException("Cannot load attribute config from " + resource.getFilename(), e);
			}
		}

		return attributes;
	}

	/**
	 * Instanciate a config with a previously defaulted one
	 *
	 * @param inputStream
	 * @param defaul
	 * @return
	 * @throws IOException
	 */
	public VerticalConfig getConfig(InputStream inputStream, VerticalConfig defaul)
			throws SerialisationException, IOException {
		return getConfig(inputStream, defaul, "vertical YAML");
	}

	/**
	 * Same as {@link #getConfig(InputStream, VerticalConfig)}, for a named file.
	 *
	 * @param source name of the file, for the message of a refused field
	 */
	private VerticalConfig getConfig(InputStream inputStream, VerticalConfig defaul, String source)
			throws SerialisationException, IOException {

		byte[] yaml = inputStream.readAllBytes();
		inputStream.close();
		rejectRetiredFields(yaml, source);

		VerticalConfig copy = serialisationService.fromYaml(serialisationService.toYaml(defaul), VerticalConfig.class);
		ObjectReader objectReader = serialisationService.getYamlMapper().readerForUpdating(copy);
		VerticalConfig ret = objectReader.readValue(yaml);
		mergeDefaults(defaul, ret);
		if (ret.getId() != null) {
			applyMatrix(ret, ret.getId());
		}
		return ret;
	}

	/**
	 * Refuses a vertical YAML that still declares a field moved to the attribute matrices (ADR 0024).
	 *
	 * @param yaml   content of the vertical YAML
	 * @param source name of the file, for the message
	 * @throws AttributeMatrixException when {@code attributesConfig} or {@code icecatTaxonomyId} is present
	 */
	private void rejectRetiredFields(byte[] yaml, String source) {
		JsonNode root = serialisationService.getYamlMapper().readTree(yaml);
		if (root == null || !root.isObject()) {
			return;
		}
		for (String field : RETIRED_VERTICAL_FIELDS) {
			if (root.has(field)) {
				throw new AttributeMatrixException(source + " (" + root.path("id").asString("no id") + ") declares "
						+ field + ": the attributes of a vertical live in matrices/<id>.yml (ADR 0024)");
			}
		}
	}

	/**
	 * Replaces the attribute configuration and the Icecat category of a config with the compiled matrix of its id.
	 *
	 * @param config   a vertical, or the default config
	 * @param matrixId id of its matrix
	 * @throws AttributeMatrixException when the matrix is missing or disagrees with the vertical
	 *                                  ({@link AttributeMatrixRules#verticalViolations})
	 */
	private void applyMatrix(VerticalConfig config, String matrixId) {
		if (config == null) {
			return;
		}
		AttributeMatrix matrix = matrices.get(matrixId);
		if (matrix == null) {
			throw new AttributeMatrixException("No attribute matrix matrices/" + matrixId + ".yml for vertical "
					+ matrixId + " (ADR 0024)");
		}
		AttributeMatrix defaults = DEFAULT_MATRIX_ID.equals(matrixId) ? null : matrices.get(DEFAULT_MATRIX_ID);
		if (defaults == null && !DEFAULT_MATRIX_ID.equals(matrixId)) {
			throw new AttributeMatrixException("No attribute matrix matrices/" + DEFAULT_MATRIX_ID + ".yml (ADR 0024)");
		}
		AttributesConfig attributesConfig = new AttributeMatrixCompiler(attributeCatalog,
				serialisationService.getYamlMapper()).compile(matrix, defaults);
		attributesConfig.getConfigs().stream().filter(attribute -> attribute.getName() == null)
				.forEach(attribute -> logger.error(
						"Invalid configuration for attribute '{}' in vertical '{}': Name is missing. This will cause issues in frontend.",
						attribute.getKey(), matrixId));
		List<String> violations = AttributeMatrixRules.verticalViolations(matrix, config);
		if (!violations.isEmpty()) {
			throw new AttributeMatrixException("Vertical " + matrixId + " disagrees with matrices/" + matrixId + ".yml: "
					+ violations);
		}
		config.setAttributesConfig(attributesConfig);
		config.setIcecatTaxonomyId(matrix.getIcecatCategoryId());
	}

	/**
	 * Loads and checks the attribute matrices ({@code matrices/*.yml}).
	 *
	 * @return the matrices by vertical id
	 * @throws AttributeMatrixException when a matrix cannot be read or breaks a rule of {@link AttributeMatrixRules}
	 */
	private Map<String, AttributeMatrix> loadMatrices() {
		Map<String, AttributeMatrix> loaded = new HashMap<>();
		Resource[] resources;
		try {
			resources = resourceResolver.getResources(CLASSPATH_MATRICES);
		} catch (IOException e) {
			throw new AttributeMatrixException("Cannot list the attribute matrices " + CLASSPATH_MATRICES, e);
		}
		for (Resource resource : resources) {
			String filename = resource.getFilename();
			if (filename == null || !filename.endsWith(".yml")) {
				continue;
			}
			String id = filename.substring(0, filename.length() - ".yml".length());
			AttributeMatrix matrix;
			try (InputStream inputStream = resource.getInputStream()) {
				// A misspelt field (allowedValue) must not leave the attribute without its rule
				matrix = serialisationService.getYamlMapper().readerFor(AttributeMatrix.class)
						.with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(inputStream);
			} catch (Exception e) {
				throw new AttributeMatrixException("Cannot read attribute matrix matrices/" + filename, e);
			}
			List<String> violations = new ArrayList<>(AttributeMatrixRules.violations(matrix, id,
					attributeCatalog.keySet()));
			violations.addAll(AttributeMatrixRules.catalogUnitViolations(matrix, attributeCatalog));
			if (!violations.isEmpty()) {
				throw new AttributeMatrixException("Invalid attribute matrix matrices/" + filename + ": " + violations);
			}
			if (loaded.put(id, matrix) != null) {
				throw new AttributeMatrixException("Attribute matrix matrices/" + filename + " is declared twice");
			}
		}
		return loaded;
	}

	/**
	 * Refuses a {@code numericMappingByVertical} or an {@code excludedSourcesByVertical} of {@code attributes/*.yml}
	 * that names a vertical without a matrix: a misspelt id would silently leave that vertical on the catalogue scale,
	 * or keep the source.
	 *
	 * @throws AttributeMatrixException naming the attribute and the unknown vertical
	 */
	private void rejectUnknownCatalogVerticals() {
		attributeCatalog.values().forEach(attribute -> {
			rejectUnknownVerticals(attribute, "numericMappingByVertical", attribute.getNumericMappingByVertical());
			rejectUnknownVerticals(attribute, "excludedSourcesByVertical", attribute.getExcludedSourcesByVertical());
		});
	}

	private void rejectUnknownVerticals(AttributeConfig attribute, String field, Map<String, ?> byVertical) {
		byVertical.keySet().stream().filter(vertical -> !matrices.containsKey(vertical)).findFirst()
				.ifPresent(vertical -> {
					throw new AttributeMatrixException("Attribute " + attribute.getKey() + " declares " + field
							+ " for unknown vertical " + vertical + ": no matrices/" + vertical + ".yml (ADR 0024)");
				});
	}

	/**
	 * @param verticalId id of a vertical, or {@link #DEFAULT_MATRIX_ID}
	 * @return the status of its attribute matrix, or {@code null} when it has none
	 */
	public MatrixStatus getMatrixStatus(String verticalId) {
		AttributeMatrix matrix = matrices.get(verticalId);
		return matrix == null ? null : matrix.getStatus();
	}

	private void mergeDefaults(VerticalConfig defaults, VerticalConfig config) {
		if (defaults == null || config == null) {
			return;
		}

		if (defaults.getI18n() != null) {
			if (config.getI18n() == null) {
				config.setI18n(new HashMap<>());
			}
			defaults.getI18n().forEach(config.getI18n()::putIfAbsent);
		}

		config.setAvailableImpactScoreCriterias(
				mergeStringList(defaults.getAvailableImpactScoreCriterias(), config.getAvailableImpactScoreCriterias()));
		config.setCompositeScores(
				mergeStringList(defaults.getCompositeScores(), config.getCompositeScores()));
		config.setExcludingTokensFromCategoriesMatching(mergeStringSet(defaults.getExcludingTokensFromCategoriesMatching(),
				config.getExcludingTokensFromCategoriesMatching()));
		config.setExcludingPatternsFromTitles(mergeStringSet(defaults.getExcludingPatternsFromTitles(),
				config.getExcludingPatternsFromTitles()));
		config.setKeepingPatternsFromTitles(mergeStringSet(defaults.getKeepingPatternsFromTitles(),
				config.getKeepingPatternsFromTitles()));
		config.setGenerationExcludedFromCategoriesMatching(mergeStringSet(defaults.getGenerationExcludedFromCategoriesMatching(),
				config.getGenerationExcludedFromCategoriesMatching()));
		config.setGenerationExcludedFromAttributesMatching(mergeStringSet(defaults.getGenerationExcludedFromAttributesMatching(),
				config.getGenerationExcludedFromAttributesMatching()));
		config.setRequiredAttributes(
				mergeStringSet(defaults.getRequiredAttributes(), config.getRequiredAttributes()));
		config.setBrandsAlias(mergeMap(defaults.getBrandsAlias(), config.getBrandsAlias()));
		config.setSubsets(mergeByKey(defaults.getSubsets(), config.getSubsets(), VerticalSubset::getId));
		config.setRefineGroups(resolveRefineGroups(defaults.getRefineGroups(), config.getRefineGroups()));
		// Aggregation configuration (e.g. the global Impact Score scale) is inherited from the
		// defaults; a vertical may still override a specific field key.
		config.setAggregationConfiguration(
				mergeMap(defaults.getAggregationConfiguration(), config.getAggregationConfiguration()));

		ImpactScoreConfig impactScoreConfig = config.getImpactScoreConfig();
		ImpactScoreConfig defaultImpactScoreConfig = defaults.getImpactScoreConfig();
		if (impactScoreConfig != null && defaultImpactScoreConfig != null) {
			if (impactScoreConfig.getMinDistinctValuesForSigma() == null) {
				impactScoreConfig.setMinDistinctValuesForSigma(defaultImpactScoreConfig.getMinDistinctValuesForSigma());
			}
		}

		NudgeToolConfig nudgeToolConfig = config.getNudgeToolConfig();
		NudgeToolConfig defaultNudgeToolConfig = defaults.getNudgeToolConfig();
		if (defaultNudgeToolConfig != null) {
			if (nudgeToolConfig == null) {
				nudgeToolConfig = new NudgeToolConfig();
				config.setNudgeToolConfig(nudgeToolConfig);
			}

			nudgeToolConfig.setScores(mergeByKey(defaultNudgeToolConfig.getScores(), nudgeToolConfig.getScores(),
					NudgeToolScore::getScoreName));
			nudgeToolConfig.setSubsets(mergeByKey(defaultNudgeToolConfig.getSubsets(), nudgeToolConfig.getSubsets(),
					VerticalSubset::getId));
			nudgeToolConfig.setSubsetGroups(mergeByKey(defaultNudgeToolConfig.getSubsetGroups(),
					nudgeToolConfig.getSubsetGroups(), NudgeToolSubsetGroup::getId));
		}
	}

	/**
	 * Replaces the groups declared by their id alone with the default group of this id. The order is the one of the
	 * vertical. An id unknown to the defaults stays as is: {@code RefineGroupsTest} refuses it.
	 */
	private static List<RefineGroup> resolveRefineGroups(List<RefineGroup> defaults, List<RefineGroup> groups) {
		if (defaults == null || groups == null) {
			return groups;
		}
		return groups.stream()
				.map(group -> !group.isReference() ? group
						: defaults.stream().filter(byDefault -> Objects.equals(byDefault.id(), group.id())).findFirst()
								.orElse(group))
				.toList();
	}

	private static <T> List<T> mergeByKey(List<T> defaults, List<T> overrides, Function<T, String> keyExtractor) {
		if (defaults == null && overrides == null) {
			return null;
		}
		LinkedHashMap<String, T> merged = new LinkedHashMap<>();
		addToMerge(merged, defaults, keyExtractor);
		addToMerge(merged, overrides, keyExtractor);
		return new ArrayList<>(merged.values());
	}

	private static <T> void addToMerge(LinkedHashMap<String, T> merged, List<T> values, Function<T, String> keyExtractor) {
		if (values == null) {
			return;
		}
		int index = 0;
		for (T value : values) {
			if (value == null) {
				index++;
				continue;
			}
			String key = keyExtractor.apply(value);
			if (key == null || key.isBlank()) {
				key = "__index__" + merged.size() + "_" + index;
			}
			merged.put(key, value);
			index++;
		}
	}

	private static List<String> mergeStringList(List<String> defaults, List<String> overrides) {
		if (defaults == null && overrides == null) {
			return null;
		}
		LinkedHashSet<String> merged = new LinkedHashSet<>();
		if (defaults != null) {
			merged.addAll(defaults);
		}
		if (overrides != null) {
			merged.addAll(overrides);
		}
		return new ArrayList<>(merged);
	}

	private static Set<String> mergeStringSet(Set<String> defaults, Set<String> overrides) {
		if (defaults == null && overrides == null) {
			return null;
		}
		LinkedHashSet<String> merged = new LinkedHashSet<>();
		if (defaults != null) {
			merged.addAll(defaults);
		}
		if (overrides != null) {
			merged.addAll(overrides);
		}
		return merged;
	}

	private static <K, V> Map<K, V> mergeMap(Map<K, V> defaults, Map<K, V> overrides) {
		if (defaults == null && overrides == null) {
			return null;
		}
		LinkedHashMap<K, V> merged = new LinkedHashMap<>();
		if (defaults != null) {
			merged.putAll(defaults);
		}
		if (overrides != null) {
			merged.putAll(overrides);
		}
		return merged;
	}

	/**
	 * Resolves the vertical of a categories bag, without EPREL evidence.
	 *
	 * @param productCategoriessByDatasource product categories keyed by datasource
	 * @return the matching vertical, or null
	 * @see #getVerticalForCategories(Map, String)
	 */
	public VerticalConfig getVerticalForCategories(Map<String, String> productCategoriessByDatasource) {
		return getVerticalForCategories(productCategoriessByDatasource, null);
	}

	/**
	 * Resolves the vertical of a categories bag.
	 *
	 * <p>When {@code categoryVoteEnabled} is true in {@code _default.yml}, the
	 * vertical is decided by a vote between the datasources, see
	 * {@link #getVerticalByCategoryVote(Map, String)} (GOU-2256). Otherwise the
	 * historical rule below applies, unchanged.
	 *
	 * <p>The first category matching a vertical wins. The vertical is then dropped
	 * when any category of any datasource contains one of its
	 * {@code excludingTokensFromCategoriesMatching}, unless the product EPREL group
	 * belongs to that vertical: an EPREL registration proves the product is the
	 * appliance, so a single marketplace row categorised as an accessory or a
	 * piece of furniture cannot remove it from its vertical (GOU-1700). EPREL never
	 * assigns a vertical on its own. The result depends on the iteration order of
	 * the map when two categories match different verticals, and a single row
	 * decides in both directions: one matching row assigns the vertical, one
	 * excluding token removes it.
	 *
	 * @param productCategoriessByDatasource product categories keyed by datasource
	 * @param eprelProductGroup              EPREL product group of the product, or null
	 * @return the matching vertical, or null
	 */
	public VerticalConfig getVerticalForCategories(Map<String, String> productCategoriessByDatasource,
			String eprelProductGroup) {
		return getVerticalForCategories(productCategoriessByDatasource, eprelProductGroup, null);
	}

	/**
	 * {@link #getVerticalForCategories(Map, String)}, with the EPREL appliance type
	 * of the product: EPREL confirms a vertical only when the type is not one of
	 * its {@code eprelExcludedApplianceTypes} (GOU-3538).
	 *
	 * @param productCategoriessByDatasource product categories keyed by datasource
	 * @param eprelProductGroup              EPREL product group of the product, or null
	 * @param eprelApplianceType             EPREL appliance type of the product, or null
	 * @return the matching vertical, or null
	 */
	public VerticalConfig getVerticalForCategories(Map<String, String> productCategoriessByDatasource,
			String eprelProductGroup, String eprelApplianceType) {
		return getVerticalForCategories(productCategoriessByDatasource, eprelProductGroup, eprelApplianceType, null);
	}

	/**
	 * {@link #getVerticalForCategories(Map, String, String)}, with the EPREL
	 * compartment types of the product (GOU-3569), see
	 * {@link #isConfirmedByEprel(VerticalConfig, String, String, Collection)}.
	 *
	 * @param productCategoriessByDatasource product categories keyed by datasource
	 * @param eprelProductGroup              EPREL product group of the product, or null
	 * @param eprelApplianceType             EPREL appliance type of the product, or null
	 * @param eprelCompartmentTypes          EPREL compartment types of the product, or null
	 * @return the matching vertical, or null
	 */
	public VerticalConfig getVerticalForCategories(Map<String, String> productCategoriessByDatasource,
			String eprelProductGroup, String eprelApplianceType, Collection<String> eprelCompartmentTypes) {
		return getVerticalForCategories(productCategoriessByDatasource, eprelProductGroup, eprelApplianceType,
				eprelCompartmentTypes, null);
	}

	/**
	 * {@link #getVerticalForCategories(Map, String, String, Collection)}, with the Icecat category id of the product:
	 * its Icecat category matches by id, see {@link #matchingVertical(String, String, Integer)} (GOU-4372).
	 *
	 * @param productCategoriessByDatasource product categories keyed by datasource
	 * @param eprelProductGroup              EPREL product group of the product, or null
	 * @param eprelApplianceType             EPREL appliance type of the product, or null
	 * @param eprelCompartmentTypes          EPREL compartment types of the product, or null
	 * @param icecatCategoryId               Icecat category id of the product, or null
	 * @return the matching vertical, or null
	 */
	public VerticalConfig getVerticalForCategories(Map<String, String> productCategoriessByDatasource,
			String eprelProductGroup, String eprelApplianceType, Collection<String> eprelCompartmentTypes,
			Integer icecatCategoryId) {

		if (isCategoryVoteEnabled()) {
			return getVerticalByCategoryVote(productCategoriessByDatasource, eprelProductGroup, eprelApplianceType,
					eprelCompartmentTypes, icecatCategoryId);
		}
		return unclassifiedProductsLast(productCategoriessByDatasource, icecatCategoryId,
				unclassifiedProductsOnly -> getVerticalByHistoricalRule(productCategoriessByDatasource,
						eprelProductGroup, eprelApplianceType, eprelCompartmentTypes, icecatCategoryId,
						unclassifiedProductsOnly));
	}

	/**
	 * Applies a rule a first time without the {@code unclassifiedProductsOnly} verticals, as if they did not exist,
	 * then with them when it gives nothing (GOU-5623). A product classified without them therefore keeps its vertical,
	 * and their categories never weigh on it.
	 *
	 * @param categoriesByDatasource product categories keyed by datasource
	 * @param icecatCategoryId       Icecat category id of the product, or null
	 * @param rule                   the rule, given true to read the {@code unclassifiedProductsOnly} verticals too
	 * @return the matching vertical, or null
	 */
	private VerticalConfig unclassifiedProductsLast(Map<String, String> categoriesByDatasource,
			Integer icecatCategoryId, Function<Boolean, VerticalConfig> rule) {
		VerticalConfig vertical = rule.apply(false);
		if (vertical != null || categoriesByDatasource.entrySet().stream()
				.map(entry -> matchingVertical(entry.getKey(), entry.getValue(), icecatCategoryId))
				.noneMatch(matched -> matched != null && matched.isUnclassifiedProductsOnly())) {
			return vertical;
		}
		return rule.apply(true);
	}

	/**
	 * {@link #matchingVertical(String, String, Integer)}, ignoring the {@code unclassifiedProductsOnly} verticals
	 * unless asked for (GOU-5623).
	 */
	private VerticalConfig matchingVertical(String datasource, String category, Integer icecatCategoryId,
			boolean unclassifiedProductsOnly) {
		VerticalConfig matched = matchingVertical(datasource, category, icecatCategoryId);
		return matched != null && matched.isUnclassifiedProductsOnly() && !unclassifiedProductsOnly ? null : matched;
	}

	/**
	 * The historical rule of {@link #getVerticalForCategories(Map, String)},
	 * whatever the {@code categoryVoteEnabled} flag: the vote falls back on it to
	 * break a tie (GOU-2317).
	 *
	 * @param productCategoriessByDatasource product categories keyed by datasource
	 * @param eprelProductGroup              EPREL product group of the product, or null
	 * @param eprelApplianceType             EPREL appliance type of the product, or null
	 * @param eprelCompartmentTypes          EPREL compartment types of the product, or null
	 * @param icecatCategoryId               Icecat category id of the product, or null
	 * @param unclassifiedProductsOnly       whether to read the {@code unclassifiedProductsOnly} verticals too
	 * @return the matching vertical, or null
	 */
	private VerticalConfig getVerticalByHistoricalRule(Map<String, String> productCategoriessByDatasource,
			String eprelProductGroup, String eprelApplianceType, Collection<String> eprelCompartmentTypes,
			Integer icecatCategoryId, boolean unclassifiedProductsOnly) {

		VerticalConfig vc = null;

		for (Entry<String, String> category : productCategoriessByDatasource.entrySet()) {
			vc = matchingVertical(category.getKey(), category.getValue(), icecatCategoryId, unclassifiedProductsOnly);
			if (null != vc) {
				break;
			}
		}

		// Looking for words exclusions in categories
		if (null != vc && null != vc.getExcludingTokensFromCategoriesMatching()
				&& !isConfirmedByEprel(vc, eprelProductGroup, eprelApplianceType, eprelCompartmentTypes)) {
			for (String token : vc.getExcludingTokensFromCategoriesMatching()) {
				for (String category : productCategoriessByDatasource.values()) {
					if (category.contains(token)) {
						logger.debug("Excluded from matching category {} because categories contains word {}",
								vc.getId(), token, category);
						vc = null;
						return null;
					}
				}
			}
		}

		return vc;
	}

	/**
	 * Resolves the vertical of a product from its categories, then from its offer
	 * names (GOU-3313).
	 *
	 * <p>The vertical given by {@link #getVerticalForCategories(Map, String)} is
	 * dropped when {@link #isExcludedByTitles(VerticalConfig, Collection)} says so,
	 * unless the product EPREL group belongs to it: EPREL confirms the appliance, as
	 * for the excluding tokens (GOU-1700). Some products outside the perimeter of a
	 * vertical have no category of their own, only their titles say what they are:
	 * an air conditioner indoor unit sold alone, a cool box filed as a mini-bar.
	 *
	 * @param categoriesByDatasource product categories keyed by datasource, may be null
	 * @param offerNames             offer names of the product, may be null
	 * @param eprelProductGroup      EPREL product group of the product, or null
	 * @return the matching vertical, or null
	 */
	public VerticalConfig getVerticalForProduct(Map<String, String> categoriesByDatasource,
			Collection<String> offerNames, String eprelProductGroup) {
		return getVerticalForProduct(categoriesByDatasource, offerNames, eprelProductGroup, null);
	}

	/**
	 * {@link #getVerticalForProduct(Map, Collection, String)}, with the EPREL
	 * appliance type of the product (GOU-3538), see
	 * {@link #isConfirmedByEprel(VerticalConfig, String, String)}.
	 *
	 * @param categoriesByDatasource product categories keyed by datasource, may be null
	 * @param offerNames             offer names of the product, may be null
	 * @param eprelProductGroup      EPREL product group of the product, or null
	 * @param eprelApplianceType     EPREL appliance type of the product, or null
	 * @return the matching vertical, or null
	 */
	public VerticalConfig getVerticalForProduct(Map<String, String> categoriesByDatasource,
			Collection<String> offerNames, String eprelProductGroup, String eprelApplianceType) {
		return getVerticalForProduct(categoriesByDatasource, offerNames, eprelProductGroup, eprelApplianceType, null);
	}

	/**
	 * {@link #getVerticalForProduct(Map, Collection, String, String)}, with the
	 * EPREL compartment types of the product (GOU-3569), see
	 * {@link #isConfirmedByEprel(VerticalConfig, String, String, Collection)}.
	 *
	 * @param categoriesByDatasource product categories keyed by datasource, may be null
	 * @param offerNames             offer names of the product, may be null
	 * @param eprelProductGroup      EPREL product group of the product, or null
	 * @param eprelApplianceType     EPREL appliance type of the product, or null
	 * @param eprelCompartmentTypes  EPREL compartment types of the product, or null
	 * @return the matching vertical, or null
	 */
	public VerticalConfig getVerticalForProduct(Map<String, String> categoriesByDatasource,
			Collection<String> offerNames, String eprelProductGroup, String eprelApplianceType,
			Collection<String> eprelCompartmentTypes) {
		return getVerticalForProduct(categoriesByDatasource, offerNames, eprelProductGroup, eprelApplianceType,
				eprelCompartmentTypes, null);
	}

	/**
	 * {@link #getVerticalForProduct(Map, Collection, String, String, Collection)}, with the Icecat category of the
	 * product (GOU-3919), see {@link #isExcludedByIcecatCategory(VerticalConfig, Integer)}.
	 *
	 * @param categoriesByDatasource product categories keyed by datasource, may be null
	 * @param offerNames             offer names of the product, may be null
	 * @param eprelProductGroup      EPREL product group of the product, or null
	 * @param eprelApplianceType     EPREL appliance type of the product, or null
	 * @param eprelCompartmentTypes  EPREL compartment types of the product, or null
	 * @param icecatCategoryId       Icecat category id of the product ({@code externalIds.icecatCategoryId}), or
	 *                               null when the product was not found in Icecat
	 * @return the matching vertical, or null
	 */
	public VerticalConfig getVerticalForProduct(Map<String, String> categoriesByDatasource,
			Collection<String> offerNames, String eprelProductGroup, String eprelApplianceType,
			Collection<String> eprelCompartmentTypes, Integer icecatCategoryId) {
		if (categoriesByDatasource == null) {
			return null;
		}
		VerticalConfig vertical = getVerticalForCategories(categoriesByDatasource, eprelProductGroup,
				eprelApplianceType, eprelCompartmentTypes, icecatCategoryId);
		if (isExcludedByIcecatCategory(vertical, icecatCategoryId)) {
			logger.debug("Vertical {} dropped: Icecat category {} differs from {}", vertical.getId(),
					icecatCategoryId, vertical.getIcecatTaxonomyId());
			return null;
		}
		if (vertical != null
				&& !isConfirmedByEprel(vertical, eprelProductGroup, eprelApplianceType, eprelCompartmentTypes)
				&& isExcludedByTitles(vertical, offerNames)) {
			logger.debug("Vertical {} dropped: most offer names match its excludingPatternsFromTitles",
					vertical.getId());
			return null;
		}
		return vertical;
	}

	/**
	 * Tells whether the Icecat category of a product takes it out of a vertical (GOU-3919). Only a vertical with
	 * {@code icecatCategoryRequired} applies the rule: the product is excluded when Icecat files it in another
	 * category than the {@code icecatCategoryId} of the matrix (an all-in-one PC, category 2282, sold in a laptop
	 * merchant category). Neither EPREL nor the excluding tokens can keep it. A product without Icecat category (not
	 * found in Icecat, or not completed yet) is not excluded: absence is not a contrary signal. The Icecat category
	 * never assigns a vertical on its own.
	 *
	 * @param vertical         the vertical resolved from the categories, may be null
	 * @param icecatCategoryId Icecat category id of the product, may be null
	 * @return true when the vertical requires its Icecat category and the product has another one
	 */
	public boolean isExcludedByIcecatCategory(VerticalConfig vertical, Integer icecatCategoryId) {
		return vertical != null && vertical.isIcecatCategoryRequired() && icecatCategoryId != null
				&& !icecatCategoryId.equals(vertical.getIcecatTaxonomyId());
	}

	/**
	 * Tells whether the offer names of a product take it out of a vertical
	 * (GOU-3313), without looking at EPREL.
	 *
	 * <p>Each offer name is normalised as a category
	 * ({@link IdHelper#getCategoryName(String)}: upper case, no accent, single
	 * spaces) and counted once. A title is "excluding" when one of the
	 * {@code excludingPatternsFromTitles} of the vertical is found in it and none of
	 * its {@code keepingPatternsFromTitles}. The product is excluded when strictly
	 * more than half of its distinct titles are excluding: one merchant writing
	 * "unité intérieure" in the title of a complete air conditioner does not remove
	 * it. Offer names accumulate (the most recent ones are kept), so the decision
	 * stays stable from one aggregation to the next.
	 *
	 * @param vertical   the vertical, not null
	 * @param offerNames offer names of the product, may be null
	 * @return true when the vertical has excluding patterns and most titles match
	 *         them; false without patterns or titles
	 */
	public boolean isExcludedByTitles(VerticalConfig vertical, Collection<String> offerNames) {
		Set<String> excluding = vertical.getExcludingPatternsFromTitles();
		if (excluding == null || excluding.isEmpty() || offerNames == null || offerNames.isEmpty()) {
			return false;
		}

		Set<String> titles = new LinkedHashSet<>();
		for (String offerName : offerNames) {
			String title = IdHelper.getCategoryName(offerName);
			if (title != null) {
				titles.add(title);
			}
		}
		if (titles.isEmpty()) {
			return false;
		}

		int excludingTitles = 0;
		for (String title : titles) {
			if (findsAny(title, excluding) && !findsAny(title, vertical.getKeepingPatternsFromTitles())) {
				excludingTitles++;
			}
		}
		return 2 * excludingTitles > titles.size();
	}

	/**
	 * @param title       the normalised title
	 * @param expressions Java regular expressions, may be null; blank ones are ignored
	 * @return true when one of the expressions is found in the title
	 */
	private boolean findsAny(String title, Set<String> expressions) {
		if (expressions == null) {
			return false;
		}
		for (String expression : expressions) {
			if (StringUtils.isNotBlank(expression)
					&& titlePatterns.computeIfAbsent(expression, Pattern::compile).matcher(title).find()) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Tells whether {@code _default.yml} enables the vote between datasources
	 * (GOU-2256).
	 *
	 * @return the {@code categoryVoteEnabled} flag of the default configuration,
	 *         false when it is not loaded
	 */
	public boolean isCategoryVoteEnabled() {
		return defaultConfig != null && defaultConfig.isCategoryVoteEnabled();
	}

	/**
	 * Resolves the vertical of a categories bag by a vote between its datasources
	 * (GOU-2256), whatever the {@code categoryVoteEnabled} flag:
	 * {@link #getVerticalForCategories(Map, String)} only calls it when the flag is
	 * on, and a before/after replay can call both. Open choices of the rule:
	 * {@code verticals/README.md}.
	 *
	 * <p><b>Voters.</b> Each entry of the map is one voter: the map holds one
	 * category per datasource (the last one received), so a datasource never votes
	 * twice. Two datasource names of the same merchant (legacy {@code darty.com}
	 * and {@code Darty FR}) are two voters. A blank category abstains.
	 *
	 * <p><b>Matched vertical.</b> A category matches at most one vertical, looked
	 * up as in the historical rule: the {@code matchingCategories} of its
	 * datasource first, then those under {@code all}. Every vertical matched by at
	 * least one category is a candidate.
	 *
	 * <p><b>Vote of a datasource on a candidate vertical V</b>, in this order:
	 * <ol>
	 * <li><i>against</i> when its category contains one of the
	 * {@code excludingTokensFromCategoriesMatching} of V, or one of the
	 * {@code sparePartCategoryMarkers} or {@code accessoryCategoryMarkers} of
	 * {@code _default.yml} (GOU-2233), as substrings. The marker wins over the
	 * match: a category of V carrying a marker votes against V. The
	 * {@code natureNeutralCategoryFragments} are not removed: they keep a PC
	 * component from being a "spare part" for the nature, whereas for the vote
	 * {@code COMPOSANT - PIECE DETACHEE} is precisely what says the product is not
	 * a phone or a fridge. The PC component markers ({@code BOITIER PC},
	 * {@code COMPOSANT PC}, {@code COMPOSANTS PC}, {@code INFORMATIQUE | COMPOSANTS |},
	 * GOU-2317) are in both lists: they vote against, and the nature removes them;</li>
	 * <li><i>for</i> when its category matches V;</li>
	 * <li><i>against</i> when its category matches another vertical;</li>
	 * <li><i>abstains</i> otherwise: a category that matches no vertical and
	 * carries no marker (most merchant categories are not mapped) says nothing
	 * about V.</li>
	 * </ol>
	 *
	 * <p><b>Decision.</b>
	 * <ol>
	 * <li>EPREL first (GOU-1700): a candidate whose {@code eprelGroupNames}
	 * contain the product EPREL group wins, whatever the votes. A group belongs to
	 * one vertical at most, {@code unclassifiedProductsOnly} verticals aside:
	 * monitor shares the group of tv, tablet that of smartphones, and both only
	 * come after them (GOU-5623, GOU-5916). EPREL
	 * still never assigns a vertical that no category matches.</li>
	 * <li>When the EPREL group belongs to a vertical that no category matches, no
	 * vertical: the categories contradict EPREL, and the aggregation then keeps
	 * an EPREL-confirmed current vertical instead of moving the product to the
	 * vertical of the categories. A candidate whose group lacks the compartment
	 * of its {@code eprelConfirmingCompartmentTypes} (a cool box filed as a wine
	 * cooler) is not kept by step 1 and not dropped here: the votes decide
	 * (GOU-3569).</li>
	 * <li>Otherwise V wins when its votes for are strictly more than its votes
	 * against. At most one vertical can win this way: a datasource that votes for
	 * W votes against V, hence
	 * {@code for(V) > against(V) >= for(W) > against(W) >= for(V)} would be needed
	 * for both to win.</li>
	 * <li>When no vertical wins, a tie goes to the historical rule (GOU-2317): V
	 * wins when its votes for equal its votes against, none of these votes against
	 * comes from a marker or an excluding token, and the historical rule gives V.
	 * A tie between two verticals is a conflict of merchant mappings (a Fnac
	 * "LAVAGE" row mapped to washing machines on a real dishwasher), not evidence
	 * of an accessory. A tie with a marker against V loses: one marked row is
	 * enough doubt against one row for V (the Lian-Li cooler filed as a TV).</li>
	 * </ol>
	 * Only the tie of the last step depends on the order of the map, through the
	 * historical rule.
	 *
	 * <p>The {@code unclassifiedProductsOnly} verticals only enter the vote when it
	 * gives nothing without them, and step 4 does not apply to them: on a tie the
	 * product stays without vertical, whatever the order of the map (GOU-5623).
	 *
	 * <p>Outside four populations this rule gives the historical result: products
	 * with a vertical and a category carrying a nature marker that is not an
	 * excluding token (they may lose it), products without vertical with a matched
	 * category and a category carrying an excluding token (they may gain one when
	 * the votes for outnumber it), products whose categories match several
	 * verticals, and products whose EPREL group belongs to a vertical that no
	 * category matches while a category matches another one (they get none).
	 *
	 * @param categoriesByDatasource product categories keyed by datasource, may be
	 *                               null
	 * @param eprelProductGroup      EPREL product group of the product, or null
	 * @return the winning vertical, or null
	 */
	public VerticalConfig getVerticalByCategoryVote(Map<String, String> categoriesByDatasource,
			String eprelProductGroup) {
		return getVerticalByCategoryVote(categoriesByDatasource, eprelProductGroup, null);
	}

	/**
	 * {@link #getVerticalByCategoryVote(Map, String)}, with the EPREL appliance
	 * type of the product (GOU-3538), see
	 * {@link #isConfirmedByEprel(VerticalConfig, String, String)}.
	 *
	 * @param categoriesByDatasource product categories keyed by datasource, may be
	 *                               null
	 * @param eprelProductGroup      EPREL product group of the product, or null
	 * @param eprelApplianceType     EPREL appliance type of the product, or null
	 * @return the winning vertical, or null
	 */
	public VerticalConfig getVerticalByCategoryVote(Map<String, String> categoriesByDatasource,
			String eprelProductGroup, String eprelApplianceType) {
		return getVerticalByCategoryVote(categoriesByDatasource, eprelProductGroup, eprelApplianceType, null);
	}

	/**
	 * {@link #getVerticalByCategoryVote(Map, String, String)}, with the EPREL
	 * compartment types of the product (GOU-3569), see
	 * {@link #isConfirmedByEprel(VerticalConfig, String, String, Collection)}. A
	 * candidate whose EPREL group lacks the compartment it needs is not kept by
	 * EPREL (step 1), but step 2 does not apply either: the votes decide.
	 *
	 * @param categoriesByDatasource product categories keyed by datasource, may be
	 *                               null
	 * @param eprelProductGroup      EPREL product group of the product, or null
	 * @param eprelApplianceType     EPREL appliance type of the product, or null
	 * @param eprelCompartmentTypes  EPREL compartment types of the product, or null
	 * @return the winning vertical, or null
	 */
	public VerticalConfig getVerticalByCategoryVote(Map<String, String> categoriesByDatasource,
			String eprelProductGroup, String eprelApplianceType, Collection<String> eprelCompartmentTypes) {
		return getVerticalByCategoryVote(categoriesByDatasource, eprelProductGroup, eprelApplianceType,
				eprelCompartmentTypes, null);
	}

	/**
	 * {@link #getVerticalByCategoryVote(Map, String, String, Collection)}, with the Icecat category id of the
	 * product: its Icecat category votes by id, see {@link #matchingVertical(String, String, Integer)} (GOU-4372).
	 *
	 * @param categoriesByDatasource product categories keyed by datasource, may be null
	 * @param eprelProductGroup      EPREL product group of the product, or null
	 * @param eprelApplianceType     EPREL appliance type of the product, or null
	 * @param eprelCompartmentTypes  EPREL compartment types of the product, or null
	 * @param icecatCategoryId       Icecat category id of the product, or null
	 * @return the winning vertical, or null
	 */
	public VerticalConfig getVerticalByCategoryVote(Map<String, String> categoriesByDatasource,
			String eprelProductGroup, String eprelApplianceType, Collection<String> eprelCompartmentTypes,
			Integer icecatCategoryId) {
		if (categoriesByDatasource == null || categoriesByDatasource.isEmpty()) {
			return null;
		}
		return unclassifiedProductsLast(categoriesByDatasource, icecatCategoryId,
				unclassifiedProductsOnly -> getVerticalByCategoryVote(categoriesByDatasource, eprelProductGroup,
						eprelApplianceType, eprelCompartmentTypes, icecatCategoryId, unclassifiedProductsOnly));
	}

	/**
	 * The vote itself, see {@link #getVerticalByCategoryVote(Map, String, String, Collection, Integer)}.
	 *
	 * @param unclassifiedProductsOnly whether to read the {@code unclassifiedProductsOnly} verticals too
	 */
	private VerticalConfig getVerticalByCategoryVote(Map<String, String> categoriesByDatasource,
			String eprelProductGroup, String eprelApplianceType, Collection<String> eprelCompartmentTypes,
			Integer icecatCategoryId, boolean unclassifiedProductsOnly) {

		// The vertical matched by each non-blank category (null when none), and the candidates sorted by id
		List<String> categories = new ArrayList<>();
		List<VerticalConfig> matchedVerticals = new ArrayList<>();
		Map<String, VerticalConfig> candidates = new TreeMap<>();
		for (Entry<String, String> entry : categoriesByDatasource.entrySet()) {
			if (StringUtils.isBlank(entry.getValue())) {
				continue;
			}
			VerticalConfig matched = matchingVertical(entry.getKey(), entry.getValue(), icecatCategoryId,
					unclassifiedProductsOnly);
			categories.add(entry.getValue());
			matchedVerticals.add(matched);
			if (matched != null) {
				candidates.put(matched.getId(), matched);
			}
		}

		for (VerticalConfig candidate : candidates.values()) {
			if (isConfirmedByEprel(candidate, eprelProductGroup, eprelApplianceType, eprelCompartmentTypes)) {
				logger.debug("Vertical {} kept by its EPREL group {}", candidate.getId(), eprelProductGroup);
				return candidate;
			}
		}
		// A candidate admitted by its EPREL group, without the compartment that confirms it, goes to the vote (GOU-3569)
		if (StringUtils.isNotBlank(eprelProductGroup)
				&& configs.values().stream()
						.anyMatch(vertical -> isConfirmedByEprel(vertical, eprelProductGroup, eprelApplianceType,
								eprelCompartmentTypes))
				&& candidates.values().stream()
						.noneMatch(candidate -> isAdmittedByEprel(candidate, eprelProductGroup, eprelApplianceType))) {
			logger.debug("No vertical: EPREL group {} belongs to a vertical that no category matches",
					eprelProductGroup);
			return null;
		}

		VerticalConfig winner = null;
		Set<String> tiedWithoutMarker = new HashSet<>();
		for (VerticalConfig candidate : candidates.values()) {
			int votesFor = 0;
			int votesAgainst = 0;
			int markedAgainst = 0;
			for (int i = 0; i < categories.size(); i++) {
				switch (categoryVote(candidate, categories.get(i), matchedVerticals.get(i))) {
				case FOR -> votesFor++;
				case AGAINST -> votesAgainst++;
				case MARKED_AGAINST -> {
					votesAgainst++;
					markedAgainst++;
				}
				case ABSTAIN -> {
					// Says nothing about this vertical
				}
				}
			}
			logger.debug("Vertical {}: {} votes for, {} against ({} marked), {} categories", candidate.getId(),
					votesFor, votesAgainst, markedAgainst, categories.size());
			if (votesFor > votesAgainst) {
				winner = candidate;
			} else if (votesFor == votesAgainst && markedAgainst == 0) {
				tiedWithoutMarker.add(candidate.getId());
			}
		}
		// With the unclassifiedProductsOnly verticals, only they can tie: no vertical on a doubt (GOU-5623)
		if (winner != null || tiedWithoutMarker.isEmpty() || unclassifiedProductsOnly) {
			return winner;
		}

		// A tie opposed only by other verticals: the historical rule decides (GOU-2317)
		VerticalConfig historical = getVerticalByHistoricalRule(categoriesByDatasource, eprelProductGroup,
				eprelApplianceType, eprelCompartmentTypes, icecatCategoryId, false);
		if (historical != null && tiedWithoutMarker.contains(historical.getId())) {
			logger.debug("Vertical {} kept on a tie by the historical rule", historical.getId());
			return historical;
		}
		return null;
	}

	/**
	 * Vote of one datasource category on a candidate vertical (GOU-2256).
	 * {@code MARKED_AGAINST} is a vote against carried by a marker or an excluding
	 * token, {@code AGAINST} one carried by a category of another vertical: only
	 * the second leaves a tie to the historical rule (GOU-2317).
	 */
	private enum CategoryVote {
		FOR, AGAINST, MARKED_AGAINST, ABSTAIN
	}

	/**
	 * @param candidate the candidate vertical
	 * @param category  the datasource category, not blank
	 * @param matched   the vertical matched by this category, or null
	 * @return the vote of this category on the candidate
	 * @see #getVerticalByCategoryVote(Map, String)
	 */
	private CategoryVote categoryVote(VerticalConfig candidate, String category, VerticalConfig matched) {
		if (containsAny(category, candidate.getExcludingTokensFromCategoriesMatching())
				|| carriesNatureMarker(category)) {
			return CategoryVote.MARKED_AGAINST;
		}
		if (matched == null) {
			return CategoryVote.ABSTAIN;
		}
		return candidate.getId().equals(matched.getId()) ? CategoryVote.FOR : CategoryVote.AGAINST;
	}

	/**
	 * Tells whether a category carries a {@code sparePartCategoryMarkers} or
	 * {@code accessoryCategoryMarkers} marker of {@code _default.yml}, as the vote
	 * reads it: the raw category, without removing the
	 * {@code natureNeutralCategoryFragments} (GOU-2256). Package-private for the
	 * before/after replay of the tests (GOU-2317).
	 *
	 * @param category the datasource category, not null
	 * @return true when the vote counts this category against every candidate
	 */
	boolean carriesNatureMarker(String category) {
		return defaultConfig != null && (containsAny(category, defaultConfig.getSparePartCategoryMarkers())
				|| containsAny(category, defaultConfig.getAccessoryCategoryMarkers()));
	}

	/**
	 * The form under which a category is indexed and looked up in the {@code matchingCategories} of its datasource
	 * (GOU-4945, GOU-5179). {@value #MANOMANO_DATASOURCE} sends a category as its chain ({@code A > B > C}) or as
	 * {@code id | English name | A | A > B > C | C}: both give the chain. {@value #DARTY_DATASOURCE} sends
	 * {@code A / B / C | A>B>C | B | C}, {@code A / B / C | B | C}, {@code A / B / C | A / B / C} or
	 * {@code A | A>B>C | B | A}: the four give {@code A / B / C}. Any other datasource, and a category without chain,
	 * keep the category as it is. Excluding tokens and markers read the raw category, never this one.
	 *
	 * @param datasource the datasource name
	 * @param category   the raw category, may be null
	 * @return the category to compare
	 */
	static String matchingKey(String datasource, String category) {
		if (category == null) {
			return null;
		}
		if (MANOMANO_DATASOURCE.equals(datasource)) {
			for (String segment : category.split(" \\| ")) {
				if (segment.contains(" > ")) {
					return segment;
				}
			}
		} else if (DARTY_DATASOURCE.equals(datasource)) {
			String[] segments = category.split(" \\| ");
			if (segments[0].contains(" / ")) {
				return segments[0];
			}
			if (segments.length > 1 && segments[1].startsWith(segments[0] + ">")) {
				return segments[1].replace(">", " / ");
			}
		}
		return category;
	}

	/**
	 * Indexes the {@code matchingCategories} of the verticals, by datasource (or {@code all}) then by
	 * {@link #matchingKey(String, String)}.
	 *
	 * @param verticals the loaded verticals
	 * @return the vertical of each declared category
	 * @throws IllegalStateException when two verticals declare the same {@value #MANOMANO_DATASOURCE} or
	 *                               {@value #DARTY_DATASOURCE} category, whatever its format (GOU-4945)
	 */
	static Map<String, Map<String, VerticalConfig>> categoriesToVertical(Collection<VerticalConfig> verticals) {
		Map<String, Map<String, VerticalConfig>> byDatasource = new HashMap<>();
		for (VerticalConfig vertical : verticals) {
			vertical.getMatchingCategories().forEach((datasource, categories) -> {
				Map<String, VerticalConfig> byCategory = byDatasource.computeIfAbsent(datasource, k -> new HashMap<>());
				if (categories == null) {
					return;
				}
				for (String category : categories) {
					String key = matchingKey(datasource, category);
					VerticalConfig previous = byCategory.put(key, vertical);
					if (previous != null
							&& (MANOMANO_DATASOURCE.equals(datasource) || DARTY_DATASOURCE.equals(datasource))
							&& !previous.getId().equals(vertical.getId())) {
						throw new IllegalStateException(datasource + " category " + key
								+ " is in the matchingCategories of " + previous.getId() + " and " + vertical.getId());
					}
				}
			});
		}
		return byDatasource;
	}

	/**
	 * Indexes the {@code matchingIcecatCategoryIds} of the verticals (GOU-4372).
	 *
	 * @param verticals the loaded verticals
	 * @return the vertical of each declared Icecat category id
	 * @throws IllegalStateException when two verticals declare the same id
	 */
	static Map<Integer, VerticalConfig> icecatCategoryIdToVertical(Collection<VerticalConfig> verticals) {
		Map<Integer, VerticalConfig> byId = new HashMap<>();
		for (VerticalConfig vertical : verticals) {
			if (vertical.getMatchingIcecatCategoryIds() == null) {
				continue;
			}
			for (Integer id : vertical.getMatchingIcecatCategoryIds()) {
				VerticalConfig previous = byId.putIfAbsent(id, vertical);
				if (previous != null && !previous.getId().equals(vertical.getId())) {
					throw new IllegalStateException("Icecat category " + id + " is in the matchingIcecatCategoryIds of "
							+ previous.getId() + " and " + vertical.getId());
				}
			}
		}
		return Map.copyOf(byId);
	}

	/**
	 * {@link #matchingVertical(String, String)}, with the Icecat category id of the product (GOU-4372): the Icecat
	 * category matches by id when a vertical declares it in {@code matchingIcecatCategoryIds}, whatever the language
	 * of its name; otherwise by name, as before.
	 *
	 * @param datasource       the datasource name
	 * @param category         the category
	 * @param icecatCategoryId Icecat category id of the product, or null
	 * @return the matched vertical, or null
	 */
	VerticalConfig matchingVertical(String datasource, String category, Integer icecatCategoryId) {
		if (icecatCategoryId != null && ICECAT_CATEGORIES_DATASOURCE.equals(datasource)) {
			VerticalConfig byId = icecatCategoryIdToVertical.get(icecatCategoryId);
			if (byId != null) {
				return byId;
			}
		}
		return matchingVertical(datasource, category);
	}

	/**
	 * The vertical a datasource category matches: the {@code matchingCategories}
	 * of the datasource first, by {@link #matchingKey(String, String)}, then those
	 * under {@code all}, by the raw category. Package-private for the before/after replay of the tests (GOU-2317).
	 *
	 * @param datasource the datasource name
	 * @param category   the category
	 * @return the matched vertical, or null
	 */
	VerticalConfig matchingVertical(String datasource, String category) {
		Map<String, VerticalConfig> byDatasource = categoriesToVertical.get(datasource);
		VerticalConfig matched = byDatasource == null ? null : byDatasource.get(matchingKey(datasource, category));
		if (matched == null) {
			Map<String, VerticalConfig> all = categoriesToVertical.get("all");
			matched = all == null ? null : all.get(category);
		}
		return matched;
	}

	/**
	 * Reads the nature of a product from its merchant categories (GOU-2233), with
	 * the {@code natureMinMarkedCategoryShare} of {@code _default.yml}.
	 *
	 * @param categories merchant categories of the product, may be null
	 * @return {@link ProductNature#SPARE_PART}, {@link ProductNature#ACCESSORY}, or
	 *         null when no category carries a marker or too few do
	 * @see #getNatureForCategories(Collection, double)
	 */
	public ProductNature getNatureForCategories(Collection<String> categories) {
		return getNatureForCategories(categories,
				defaultConfig == null ? 0d : defaultConfig.getNatureMinMarkedCategoryShare());
	}

	/**
	 * Reads the nature of a product from its merchant categories (GOU-2233).
	 *
	 * <p>Each category is normalised ({@link IdHelper#getCategoryName(String)}), the
	 * {@code natureNeutralCategoryFragments} of {@code _default.yml} are removed from
	 * it, then the remainder is searched for the {@code sparePartCategoryMarkers} and
	 * {@code accessoryCategoryMarkers} ({@link VerticalConfig#categoryNature(String)},
	 * also read on the category of each offer by the price aggregation, GOU-4682). A
	 * category carrying either is "marked".
	 *
	 * <p>The nature is set only when at least one distinct normalised category is
	 * marked and the marked share of the distinct categories reaches
	 * {@code minMarkedShare}. It is then {@link ProductNature#SPARE_PART} when a
	 * category carries a spare part marker, {@link ProductNature#ACCESSORY}
	 * otherwise. The caller only applies it to a product without vertical.
	 *
	 * @param categories     merchant categories of the product, may be null
	 * @param minMarkedShare minimum share (0 to 1) of the distinct categories that
	 *                       must carry a marker; 0 means one marked category is enough
	 * @return {@link ProductNature#SPARE_PART}, {@link ProductNature#ACCESSORY}, or
	 *         null when no category carries a marker or too few do
	 */
	public ProductNature getNatureForCategories(Collection<String> categories, double minMarkedShare) {
		if (categories == null || categories.isEmpty() || defaultConfig == null) {
			return null;
		}

		Set<String> distinctCategories = new LinkedHashSet<>();
		for (String rawCategory : categories) {
			String category = IdHelper.getCategoryName(rawCategory);
			if (category != null) {
				distinctCategories.add(category);
			}
		}

		int marked = 0;
		boolean sparePart = false;
		for (String normalised : distinctCategories) {
			ProductNature nature = defaultConfig.categoryNature(normalised);
			if (nature != null) {
				marked++;
				sparePart |= nature == ProductNature.SPARE_PART;
			}
		}

		if (marked == 0 || (double) marked / distinctCategories.size() < minMarkedShare) {
			return null;
		}
		return sparePart ? ProductNature.SPARE_PART : ProductNature.ACCESSORY;
	}

	/**
	 * @param category the category, not null
	 * @param markers  substrings searched, may be null; blank ones are ignored
	 * @return true when the category contains one of the markers
	 */
	static boolean containsAny(String category, Set<String> markers) {
		if (markers == null) {
			return false;
		}
		for (String marker : markers) {
			if (StringUtils.isNotBlank(marker) && category.contains(marker)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Tells whether an EPREL product group belongs to a vertical.
	 *
	 * @param vertical          the vertical, may be null
	 * @param eprelProductGroup the EPREL product group, may be null
	 * @return true when the group is one of the vertical {@code eprelGroupNames}
	 */
	public boolean isConfirmedByEprel(VerticalConfig vertical, String eprelProductGroup) {
		return isConfirmedByEprel(vertical, eprelProductGroup, null);
	}

	/**
	 * Tells whether the EPREL registration of a product confirms a vertical: its
	 * group is one of the vertical {@code eprelGroupNames} and its appliance type
	 * is not one of the vertical {@code eprelExcludedApplianceTypes}, compared
	 * ignoring case (GOU-3538). Two verticals share the refrigerating appliances
	 * group: a refrigerator-freezer ({@code COMBI}) confirms the refrigerator
	 * vertical, not the freezer one. A product without appliance type is confirmed
	 * by its group alone.
	 *
	 * @param vertical           the vertical, may be null
	 * @param eprelProductGroup  the EPREL product group, may be null
	 * @param eprelApplianceType the EPREL appliance type, may be null
	 * @return true when EPREL confirms the vertical
	 */
	public boolean isConfirmedByEprel(VerticalConfig vertical, String eprelProductGroup, String eprelApplianceType) {
		return isConfirmedByEprel(vertical, eprelProductGroup, eprelApplianceType, null);
	}

	/**
	 * {@link #isConfirmedByEprel(VerticalConfig, String, String)}, with the EPREL
	 * compartment types of the product: when the vertical has
	 * {@code eprelConfirmingCompartmentTypes}, one of them must be among the
	 * product compartment types, compared ignoring case (GOU-3569). The wine
	 * cooler vertical shares the refrigerating appliances group: a cool box or a
	 * cigar humidor ({@code PANTRY}) does not confirm it, a wine storage
	 * compartment does. A product without compartment types (null) is confirmed by
	 * its group and appliance type alone.
	 *
	 * @param vertical              the vertical, may be null
	 * @param eprelProductGroup     the EPREL product group, may be null
	 * @param eprelApplianceType    the EPREL appliance type, may be null
	 * @param eprelCompartmentTypes the EPREL compartment types, may be null
	 * @return true when EPREL confirms the vertical
	 */
	public boolean isConfirmedByEprel(VerticalConfig vertical, String eprelProductGroup, String eprelApplianceType,
			Collection<String> eprelCompartmentTypes) {
		if (!isAdmittedByEprel(vertical, eprelProductGroup, eprelApplianceType)) {
			return false;
		}
		List<String> confirming = vertical.getEprelConfirmingCompartmentTypes();
		return confirming == null || confirming.isEmpty() || eprelCompartmentTypes == null
				|| eprelCompartmentTypes.stream().filter(Objects::nonNull).map(String::trim)
						.anyMatch(type -> confirming.stream().anyMatch(type::equalsIgnoreCase));
	}

	/**
	 * Tells whether the EPREL group and appliance type of a product belong to a
	 * vertical, whatever its compartments: the first half of
	 * {@link #isConfirmedByEprel(VerticalConfig, String, String, Collection)}.
	 *
	 * @param vertical           the vertical, may be null
	 * @param eprelProductGroup  the EPREL product group, may be null
	 * @param eprelApplianceType the EPREL appliance type, may be null
	 * @return true when the group is one of the vertical {@code eprelGroupNames}
	 *         and the type is not one of its {@code eprelExcludedApplianceTypes}
	 */
	private boolean isAdmittedByEprel(VerticalConfig vertical, String eprelProductGroup, String eprelApplianceType) {
		if (vertical == null || StringUtils.isBlank(eprelProductGroup) || vertical.getEprelGroupNames() == null
				|| !vertical.getEprelGroupNames().contains(eprelProductGroup)) {
			return false;
		}
		String applianceType = StringUtils.trimToNull(eprelApplianceType);
		return applianceType == null || vertical.getEprelExcludedApplianceTypes() == null
				|| vertical.getEprelExcludedApplianceTypes().stream().noneMatch(applianceType::equalsIgnoreCase);
	}

	/**
	 * Return the language for a vertical path, if any
	 *
	 * @param path
	 * @return
	 */
	public VerticalConfig getVerticalForPath(String path) {
		return byUrl.get(path);
	}

	/**
	 * Return the path for a vertical language, if any
	 *
	 * @param config
	 * @param path
	 * @return
	 */
	public String getPathForVerticalLanguage(String language, VerticalConfig config) {
		String path = configs.get(config.getId()).i18n(language).getVerticalHomeUrl();
		return path;
	}

	/**
	 *
	 * @return
	 * @throws IOException
	 */
	public VerticalConfig getDefaultConfig() {

		return defaultConfig;

	}

	/**
	 * Return the shared definition of an attribute ({@code attributes/*.yml}), whatever the vertical. Used to
	 * label an attribute of a product without vertical (GOU-3702).
	 *
	 * @param key attribute key, such as {@code REPAIRABILITY_INDEX}
	 * @return the catalog definition, or {@code null} for an unknown key
	 */
	public AttributeConfig getCatalogAttributeConfig(String key) {
		return key == null ? null : attributeCatalog.get(key);
	}

	public List<BuyingGuide> getDefaultGuides() {
		return defaultGuides;
	}

	/**
	 * Return a config by it's icecat categoryId
	 *
	 * @param icecatCategoryId
	 * @return
	 */
	public VerticalConfig getByIcecatCategoryId(Integer icecatCategoryId) {
		return byIcecatCategoryId.get(icecatCategoryId);
	}

	/**
	 * Return a config by it's google taxonomy id
	 *
	 * @param icecatCategoryId
	 * @return
	 */
	public VerticalConfig getByGoogleTaxonomy(Integer googleCategoryId) {
		return configs.values().stream().filter(e -> googleCategoryId.equals(e.getGoogleTaxonomyId())).findFirst()
				.orElse(null);
	}

	/**
	 * Return a vertical config for a given taxonomy id
	 *
	 * @param key
	 * @return
	 */

	public VerticalConfig getVerticalForTaxonomy(Integer key) {
		return byTaxonomy.get(key);
	}

	/**
	 * Return a config by it's Id
	 *
	 * @param verticalName
	 * @return
	 */
	public VerticalConfig getConfigById(String verticalName) {
		if (null == verticalName) {
			return null;
		} else {
			return configs.get(verticalName);
		}
	}

	/**
	 * Return a config by it's Id, or the default one if not found
	 *
	 * @param vertical
	 * @return
	 */
	public VerticalConfig getConfigByIdOrDefault(String vertical) {
		// Getting the config for the category, if any
		VerticalConfig vConf = getConfigById(vertical);

		if (null == vConf) {
			vConf = getDefaultConfig();
		}
		return vConf;
	}

	/**
	 * @return all configs, except the _default. Allows filtering on enabled
	 *         verticals,
	 *         and returns the list ordered by the VerticalConfig.order field.
	 */
	public List<VerticalConfig> getConfigsWithoutDefault(boolean onlyEnabled) {
		return getConfigs().values().stream()
				.filter(config -> !onlyEnabled || config.isEnabled())
				.sorted(Comparator.comparingInt(VerticalConfig::getOrder))
				.toList();
	}

	/**
	 *
	 * @return all configs, except the _default.
	 */
	public Collection<VerticalConfig> getConfigsWithoutDefault() {
		return getConfigsWithoutDefault(false);
	}

	/**
	 *
	 * @return all Vertical configs
	 */
	public Map<String, VerticalConfig> getConfigs() {
		return configs;
	}

	/**
	 * Shuts down the ExecutorService gracefully, waiting for existing tasks to
	 * complete.
	 * If the tasks do not complete within the timeout, it forces a shutdown.
	 */
	@PreDestroy
	public void shutdownExecutorService() {
		executorService.shutdown();
		try {
			if (!executorService.awaitTermination(60, TimeUnit.SECONDS)) {
				executorService.shutdownNow();
				if (!executorService.awaitTermination(60, TimeUnit.SECONDS)) {
					logger.error("ExecutorService did not terminate");
				}
			}
		} catch (InterruptedException ie) {
			executorService.shutdownNow();
			Thread.currentThread().interrupt();
		}
	}

}
