package org.open4goods.model.vertical;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.open4goods.model.StandardiserService;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.localization.Market;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.scoring.ScoreDerivationMethod;
import org.open4goods.model.vertical.scoring.ScoreScoringConfig;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * ImpactScore configuration of a vertical, read from {@code verticals/impactscores/<vertical>.yml}.
 *
 * <p>The file holds the frozen V1 matrix ({@link #getCriteriasPonderation()}) and, optionally, the {@code v2} and
 * {@code v3} blocks ({@link #getV2()}, {@link #getV3()}); {@link #effectiveMethodologyVersion()} selects the active one.
 * Every reader of the ImpactScore goes through the accessors ({@link #activeCriteriasPonderation()},
 * {@link #isEprelRequired()}...), never through the raw blocks, except the configuration generation which stays on V1.
 * A rule kept by the versions after 2 asks {@link #isAtLeastV2()}, never an equality with 2. Design:
 * {@code docs/impactscore/v2-design.md}, section 1.2, and {@code docs/impactscore/v3-design.md}.
 */
public class ImpactScoreConfig {

	/** The ImpactScore methodology of the audit of 2026-11-08 and before: imputed means, EPREL required. */
	public static final int METHODOLOGY_V1 = 1;

	/** The ImpactScore V2 methodology: no imputation, coverage threshold, position labels. */
	public static final int METHODOLOGY_V2 = 2;

	/** The ImpactScore V3 methodology: V2 with frozen scales and a published low value for an unknown criterion. */
	public static final int METHODOLOGY_V3 = 3;

	/** Methodology versions a configuration may declare or an environment override may force. */
	public static final List<Integer> SUPPORTED_METHODOLOGY_VERSIONS = List.of(METHODOLOGY_V1, METHODOLOGY_V2,
			METHODOLOGY_V3);

	/**
	 * Active methodology version declared by the file: 1 (default), 2 or 3. The only key a switch of version changes.
	 */
	private Integer methodologyVersion = METHODOLOGY_V1;

	/**
	 * The pondered criterias, composing the eco score: the V1 matrix, frozen. Read it through
	 * {@link #activeCriteriasPonderation()}.
	 */
	private Map<String, Double> criteriasPonderation = new HashMap<>();

	/** The V2 methodology, applied when the effective version is 2; version 3 keeps its thresholds and labels. */
	private ImpactScoreV2Config v2;

	/** What the V3 methodology changes from the {@code v2} block, applied only when the effective version is 3. */
	private ImpactScoreV3Config v3;

	/** Frozen scale of the vertical, set at load time in version 3 only. Never read from this file. */
	@JsonIgnore
	private ImpactScoreScale scale;

	/** Fingerprint of the frozen scale, see {@link #getScaleRevision()}. Computed, never read from the file. */
	@JsonIgnore
	private String scaleRevision;

	/**
	 * Version forced by the environment ({@code impactscore.methodology-version-overrides}), set at load time.
	 * Never read from nor written to the file.
	 */
	@JsonIgnore
	private Integer methodologyVersionOverride;

	/**
	 * Whether the brand criteria of the active block enter the active matrix: the vertical is listed by
	 * {@code impactscore.brand-reliability-verticals} (GOU-4406), set at load time. Never read from the file.
	 */
	@JsonIgnore
	private boolean brandCriteriaEnabled;

	/**
	 * Whether the {@code v2.reservedPlaces} block applies: the vertical is listed by
	 * {@code impactscore.reserved-places-verticals} (GOU-5744), set at load time. Never read from the file.
	 */
	@JsonIgnore
	private boolean reservedPlacesEnabled;

	/**
	 * Whether the batch scores every product without offers, rated or not, in version 3 only: the vertical is listed by
	 * {@code impactscore.score-without-offers-verticals} (GOU-5820), set at load time. Never read from the file.
	 */
	@JsonIgnore
	private boolean scoredWithoutOffers;

	/**
	 * Markets whose offers bring a product into the cohort, from {@link VerticalConfig#getImpactScoreCohortMarkets()},
	 * set at load time. Never read from the file, and not part of {@link #getMethodologyRevision()}: a market entering
	 * the cohort changes neither the criteria nor their weights (ADR 0025, section 9).
	 */
	@JsonIgnore
	private Set<Market> cohortMarkets = EnumSet.of(Market.FR);

	/** Fingerprint of the active matrix, see {@link #getMethodologyRevision()}. Computed, never read from the file. */
	@JsonIgnore
	private String methodologyRevision;

	/**
	 * Minimum number of distinct values required to use sigma scoring.
	 * When the distribution is too discrete (lower than this threshold),
	 * percentile scoring is used to preserve meaningful separation.
	 */
	private Integer minDistinctValuesForSigma;

	////////////////////////
	// Audit / justification
	///////////////////////


	// For auditability. Strange in config file, but to be marbered with with criterias generation
	private String yamlPrompt;

	private String aiJsonResponse;

	/**
	 * Short SHA-256 fingerprint (16 hex chars) of {@link #yamlPrompt} captured at
	 * generation time. Lets reviewers detect when the impactscore YAML was produced
	 * by an outdated prompt template; a mismatch between this revision and the
	 * hash of the current resolved prompt means the file should be regenerated.
	 * Populated by VerticalsGenerationService; do not edit by hand.
	 */
	private String promptRevision;

	private org.open4goods.model.ai.ImpactScoreAiResult aiResult;

	/**
	 * Market-dependent texts of {@link #aiResult} for the editions other than the default one, key = edition tag
	 * ({@code fr-BE}, ADR 0025 section 3). An edition without entry shows no audit. Not generated: written by hand, and
	 * to be kept when the file is generated again (GOU-5238).
	 */
	private Map<String, ImpactScoreAuditTexts> auditTextsByEdition = new HashMap<>();

	/**
	 * The version applied to the vertical: the environment override, else {@link #getMethodologyVersion()}, else 1.
	 *
	 * @return 1, 2 or 3 once the configuration is validated
	 */
	public int effectiveMethodologyVersion() {
		if (methodologyVersionOverride != null) {
			return methodologyVersionOverride;
		}
		return methodologyVersion == null ? METHODOLOGY_V1 : methodologyVersion;
	}

	/**
	 * The methodology versions a score may have to be current under an effective version: that version, and under
	 * version 3 version 2 too. A deployment changes the configuration at once and the scores at the next batch only:
	 * without version 2, a whole vertical would read "Not rated" in between ({@code docs/impactscore/v3-design.md}, 8).
	 *
	 * @param effectiveVersion {@link #effectiveMethodologyVersion()} of the vertical
	 * @return the accepted versions, the effective one first
	 */
	public static List<Integer> currentMethodologyVersions(int effectiveVersion) {
		return effectiveVersion == METHODOLOGY_V3 ? List.of(METHODOLOGY_V3, METHODOLOGY_V2) : List.of(effectiveVersion);
	}

	/**
	 * Whether an ImpactScore of the given methodology version may be shown: only a score of one of the
	 * {@link #currentMethodologyVersions(int)} is (design {@code docs/impactscore/v2-design.md}, 4.2). Not enough for a
	 * product without offers: see {@link #isCurrentMethodology(ImpactScoreConfig, Product)}.
	 *
	 * @param config             the vertical's configuration, {@code null} when unknown (no rule applied)
	 * @param methodologyVersion the version the product was assessed with ({@code Product.impactScoreMethodologyVersion()})
	 * @return {@code true} when the score may be shown
	 */
	public static boolean isCurrentMethodology(ImpactScoreConfig config, int methodologyVersion) {
		return config == null
				|| currentMethodologyVersions(config.effectiveMethodologyVersion()).contains(methodologyVersion);
	}

	/**
	 * Whether the ImpactScore of a product may be shown: a score of a version the vertical accepts
	 * ({@link #currentMethodologyVersions(int)}) and, for a product without offers, of the revision
	 * {@link #requiredRevisionWithoutOffers()} asks for (GOU-4734). "Offers" are those of a market of the cohort
	 * ({@link #isInCohort}, GOU-4375). The batch rescores both (GOU-5912): between a revision change and that batch, a
	 * product with offers stays current, so that a configuration deployed before its batch does not hide a whole
	 * vertical; one without offers is stale, unless {@link #isScoredWithoutOffers()}. A revision belongs to one version:
	 * under version 3, a score of version 2 is otherwise never current without offers.
	 *
	 * <p>{@code ProductRepository.currentImpactScoreQuery} and {@code currentImpactScoreSort} hold the same rule for
	 * Elasticsearch.
	 *
	 * @param config  the vertical's configuration, {@code null} when unknown (no rule applied)
	 * @param product the product, its methodology read from {@code impactScoreMeta}
	 * @return {@code true} when the score may be shown
	 */
	public static boolean isCurrentMethodology(ImpactScoreConfig config, Product product) {
		if (!isCurrentMethodology(config, product.impactScoreMethodologyVersion())) {
			return false;
		}
		if (config == null || config.isInCohort(product)) {
			return true;
		}
		String required = config.requiredRevisionWithoutOffers();
		ImpactScoreMeta meta = product.getImpactScoreMeta();
		return required == null || meta != null && required.equals(meta.getMethodologyRevision());
	}

	/**
	 * The revision the score of a product without offers must have to be current: the only source of that rule, for
	 * {@link #isCurrentMethodology(ImpactScoreConfig, Product)} and the Elasticsearch readers.
	 *
	 * @return {@link #getMethodologyRevision()}, or {@code null} for any revision when {@link #isScoredWithoutOffers()}:
	 *         the score then stays shown until the next batch, as for a product with offers
	 */
	public String requiredRevisionWithoutOffers() {
		return isScoredWithoutOffers() ? null : getMethodologyRevision();
	}

	/**
	 * Whether a product is in the cohort the ImpactScore is computed on: offered on a market of the cohort (ADR 0025,
	 * section 9). A product offered only on a market out of the cohort is treated as a product without offers.
	 *
	 * @param product the product
	 * @return {@code true} when the batch scores and ranks it
	 */
	public boolean isInCohort(Product product) {
		return product.isOfferedIn(cohortMarkets);
	}

	/**
	 * @return the markets of the cohort, never empty
	 */
	public Set<Market> getCohortMarkets() {
		return cohortMarkets;
	}

	/**
	 * @param cohortMarkets the markets of the cohort; {@code null} or empty is France alone
	 */
	public void setCohortMarkets(Set<Market> cohortMarkets) {
		this.cohortMarkets = cohortMarkets == null || cohortMarkets.isEmpty() ? EnumSet.of(Market.FR)
				: EnumSet.copyOf(cohortMarkets);
	}

	/**
	 * Whether the effective version follows the rules introduced by V2 and kept since: no imputation by the mean,
	 * thresholds, shared ranks, position labels, value tables.
	 *
	 * @return {@code true} when {@link #effectiveMethodologyVersion()} is 2 or more
	 */
	@JsonIgnore
	public boolean isAtLeastV2() {
		return effectiveMethodologyVersion() >= METHODOLOGY_V2;
	}

	/**
	 * Whether the effective version is V3: {@code v3} matrix, frozen scale, low value of an unknown criterion.
	 *
	 * @return {@code true} when {@link #effectiveMethodologyVersion()} is 3
	 */
	@JsonIgnore
	public boolean isV3Active() {
		return effectiveMethodologyVersion() == METHODOLOGY_V3;
	}

	/**
	 * The matrix of the effective version: the V1 matrix, or the {@code criteriasPonderation} of the {@code v2} or
	 * {@code v3} block. There is no fallback to another version when the block is missing (rejected at load time): the
	 * matrix is then empty. From V2, when {@link #isBrandCriteriaEnabled()}, the brand criteria weighted above 0 are
	 * added and the other weights are taken pro rata (each times {@code 1 - } their sum, GOU-4406); otherwise the
	 * matrix is the file's.
	 *
	 * @return the active weights, never {@code null}
	 */
	public Map<String, Double> activeCriteriasPonderation() {
		Map<String, Double> active;
		if (isV3Active()) {
			active = v3 == null ? null : withBrandCriteria(v3.getCriteriasPonderation());
		} else if (isAtLeastV2()) {
			active = v2 == null ? null : withBrandCriteria(v2.getCriteriasPonderation());
		} else {
			active = criteriasPonderation;
		}
		return active == null ? Map.of() : active;
	}

	/** The brand criteria of the block of the effective version, listed or not in the active matrix; empty in V1. */
	private Map<String, Double> brandCriteriasPonderation() {
		Map<String, Double> brand = null;
		if (isV3Active()) {
			brand = v3 == null ? null : v3.getBrandCriteriasPonderation();
		} else if (isAtLeastV2()) {
			brand = v2 == null ? null : v2.getBrandCriteriasPonderation();
		}
		return brand == null ? Collections.emptyMap() : brand;
	}

	private Map<String, Double> withBrandCriteria(Map<String, Double> matrix) {
		Map<String, Double> brand = new LinkedHashMap<>();
		if (brandCriteriaEnabled && matrix != null) {
			brandCriteriasPonderation().forEach((key, weight) -> {
				if (weight != null && weight > 0.0) {
					brand.put(key, weight);
				}
			});
		}
		if (brand.isEmpty()) {
			return matrix;
		}
		double share = 1.0 - brand.values().stream().mapToDouble(Double::doubleValue).sum();
		Map<String, Double> active = new LinkedHashMap<>();
		matrix.forEach((key, weight) -> active.put(key, weight == null ? null : weight * share));
		active.putAll(brand);
		return Collections.unmodifiableMap(active);
	}

	/**
	 * The brand criteria of the active matrix with their weight (GOU-4406): weighted above 0 in
	 * {@code brandCriteriasPonderation} of the active block, for a vertical whose {@link #isBrandCriteriaEnabled()}.
	 *
	 * @return the active brand criteria, empty when the brand criteria do not enter the matrix; never {@code null}
	 */
	public Map<String, Double> activeBrandCriteriasPonderation() {
		Map<String, Double> brand = new LinkedHashMap<>();
		activeCriteriasPonderation().forEach((key, weight) -> {
			if (weight != null && weight > 0.0 && isOutOfCoverage(key)) {
				brand.put(key, weight);
			}
		});
		return Collections.unmodifiableMap(brand);
	}

	/**
	 * Whether a criterion stays out of the coverage C and of the real criteria count: a brand criterion of the active
	 * block (study GOU-3874, rule R1). When it is in the active matrix, it still enters the score of a rated product.
	 *
	 * @param key the criterion
	 * @return true for a key of the {@code brandCriteriasPonderation} of the active block, false in V1
	 */
	public boolean isOutOfCoverage(String key) {
		return brandCriteriasPonderation().containsKey(key);
	}

	/**
	 * Whether a criterion does not apply to a product ({@code v3.notApplicable}): it then leaves the total of its
	 * weights and its coverage. Always {@code false} before V3, where such a criterion counts as unknown.
	 *
	 * @param criterion the criterion
	 * @param product   the product, read with its {@code attributes.all}
	 * @return {@code true} when a rule of the criterion matches the product; {@code false} when nothing tells
	 */
	public boolean isNotApplicable(String criterion, Product product) {
		return isV3Active() && v3 != null && v3.getNotApplicable() != null && v3.getNotApplicable().stream()
				.anyMatch(rule -> criterion.equals(rule.getCriterion()) && rule.matches(product));
	}

	/**
	 * Whether a product without EPREL data is excluded: always in V1, {@code v2.eprelRequired} (default
	 * {@code true}) from V2. The filter cannot be lifted without V2, and going back to V1 restores it.
	 *
	 * @return {@code true} when the EPREL data is required
	 */
	@JsonIgnore
	public boolean isEprelRequired() {
		if (!isAtLeastV2() || v2 == null || v2.getEprelRequired() == null) {
			return true;
		}
		return v2.getEprelRequired();
	}

	/**
	 * The EPREL categories excluded from the vertical (GOU-2165), whatever the effective version: a scope rule of
	 * the vertical, not a rating rule, so it also applies in V1 (GOU-3490). The list is read from the {@code v2}
	 * block, where it is validated.
	 *
	 * @return {@code v2.excludedEprelCategories}, an empty list without {@code v2} block or list
	 */
	public List<String> excludedEprelCategories() {
		if (v2 == null || v2.getExcludedEprelCategories() == null) {
			return List.of();
		}
		return v2.getExcludedEprelCategories();
	}

	/**
	 * The models excluded from the vertical, by brand (GOU-5744): a scope rule, read whatever the effective version as
	 * {@link #excludedEprelCategories()}.
	 *
	 * @return {@code v2.excludedModels}, an empty map without {@code v2} block or list
	 */
	public Map<String, List<String>> excludedModels() {
		if (v2 == null || v2.getExcludedModels() == null) {
			return Map.of();
		}
		return v2.getExcludedModels();
	}

	/**
	 * The coverage threshold of the effective version.
	 *
	 * @return {@code v2.minRealWeightCoverage} from V2, {@code null} in V1 (no threshold)
	 */
	public Double minRealWeightCoverage() {
		return isAtLeastV2() && v2 != null ? v2.getMinRealWeightCoverage() : null;
	}

	/**
	 * The minimal number of criteria actually filled in of the effective version.
	 *
	 * @return {@code v2.minRealCriteriaCount} from V2, {@code null} in V1 (no minimum)
	 */
	public Integer minRealCriteriaCount() {
		return isAtLeastV2() && v2 != null ? v2.getMinRealCriteriaCount() : null;
	}

	/**
	 * The position labels of the effective version, best first.
	 *
	 * @return {@code v2.positionLabels} from V2, an empty list in V1 (no label)
	 */
	public List<ImpactScorePositionLabel> positionLabels() {
		if (!isAtLeastV2() || v2 == null || v2.getPositionLabels() == null) {
			return List.of();
		}
		return v2.getPositionLabels();
	}

	/**
	 * The smallest rated cohort for which a position label is exposed, in the effective version.
	 *
	 * @return {@code v2.minRatedForPositionLabel} from V2 (default
	 *         {@value ImpactScoreV2Config#DEFAULT_MIN_RATED_FOR_POSITION_LABEL}), {@code null} in V1 (no label)
	 */
	public Integer minRatedForPositionLabel() {
		if (!isAtLeastV2() || v2 == null) {
			return null;
		}
		return v2.getMinRatedForPositionLabel() == null ? ImpactScoreV2Config.DEFAULT_MIN_RATED_FOR_POSITION_LABEL
				: v2.getMinRatedForPositionLabel();
	}

	/**
	 * The position label of a rated product (design section 2.4): the first label, best first, whose threshold the
	 * product reaches, provided the rated cohort reaches {@code v2.minRatedForPositionLabel}. It only reads the
	 * product's rank, not the score, so it also applies in V1, with the labels and minimum of the {@code v2} block
	 * (GOU-3883, {@code docs/design/note-et-score.md} section 3): the colour of the score follows the rank in every
	 * vertical.
	 *
	 * @param betterThan share of rated products ranked below the product, between 0 and 1
	 * @param ratedCount number of rated products of the vertical
	 * @return the label key, {@code null} without {@code v2} block or when the rated cohort is too small
	 */
	public String positionLevel(double betterThan, long ratedCount) {
		if (v2 == null || v2.getPositionLabels() == null) {
			return null;
		}
		int minRated = v2.getMinRatedForPositionLabel() == null
				? ImpactScoreV2Config.DEFAULT_MIN_RATED_FOR_POSITION_LABEL
				: v2.getMinRatedForPositionLabel();
		if (ratedCount < minRated) {
			return null;
		}
		for (ImpactScorePositionLabel label : v2.getPositionLabels()) {
			if (label != null && label.getMinBetterThan() != null && label.getMinBetterThan() <= betterThan) {
				return label.getLevel();
			}
		}
		return null;
	}

	/**
	 * The first places reserved to the products whose criteria are filled in enough (GOU-5744). Not part of
	 * {@link #getMethodologyRevision()}: the order changes, no score does.
	 *
	 * @return {@code v2.reservedPlaces} in V2 when the environment lists the vertical, {@code null} otherwise: V3
	 *         reserves no place
	 */
	public ImpactScoreReservedPlaces reservedPlaces() {
		return reservedPlacesEnabled && isAtLeastV2() && !isV3Active() && v2 != null ? v2.getReservedPlaces() : null;
	}

	/**
	 * The scoring override of a criterion in the effective version.
	 *
	 * @param key the criterion
	 * @return {@code v2.criteriaScoring[key]} in V2, {@code null} in V1, without override, and in V3, whose bounds are
	 *         those of {@link #getScale()}
	 */
	public ScoreScoringConfig criteriaScoring(String key) {
		if (!isAtLeastV2() || isV3Active() || v2 == null || v2.getCriteriaScoring() == null) {
			return null;
		}
		return v2.getCriteriaScoring().get(key);
	}

	/**
	 * The value table of a criterion in the effective version (GOU-3096).
	 *
	 * @param key the criterion
	 * @return {@code v2.criteriaValueTables[key]} in V2; in V3, for a criterion of its matrix,
	 *         {@code v3.criteriaValueTables[key]}, else the table of the {@code v2} block; {@code null} in V1 or without
	 *         table
	 */
	public ImpactScoreCriterionValueTable criterionValueTable(String key) {
		if (isV3Active()) {
			if (!isInV3Matrix(key)) {
				return null;
			}
			ImpactScoreCriterionValueTable own = v3.getCriteriaValueTables() == null ? null
					: v3.getCriteriaValueTables().get(key);
			if (own != null) {
				return own;
			}
		}
		if (!isAtLeastV2() || v2 == null || v2.getCriteriaValueTables() == null) {
			return null;
		}
		return v2.getCriteriaValueTables().get(key);
	}

	/**
	 * Why a criterion has its weight, in V3 (GOU-5825): for the pages and the API only, part of neither revision.
	 *
	 * @param key the criterion
	 * @return {@code v3.criteriaRationales[key]} in V3, {@code null} before V3 or when nothing is written for it
	 */
	public ImpactScoreCriterionRationale criterionRationale(String key) {
		return isV3Active() && v3 != null ? v3.getCriteriaRationales().get(key) : null;
	}

	/**
	 * The post-batch checks of the criteria in the effective version (GOU-4773), read by the api guard only: no score
	 * and no {@link #getMethodologyRevision()} depends on them.
	 *
	 * @return the {@code v2.criteriaChecks} of the criteria of the active matrix from V2; empty in V1 or without checks
	 */
	public Map<String, ImpactScoreCriterionCheck> criteriaChecks() {
		if (!isAtLeastV2() || v2 == null || v2.getCriteriaChecks() == null) {
			return Map.of();
		}
		Map<String, ImpactScoreCriterionCheck> checks = new LinkedHashMap<>(v2.getCriteriaChecks());
		checks.keySet().retainAll(activeCriteriasPonderation().keySet());
		return checks;
	}

	private boolean isInV3Matrix(String key) {
		return v3 != null && v3.getCriteriasPonderation() != null && v3.getCriteriasPonderation().containsKey(key);
	}

	/**
	 * Short SHA-256 fingerprint (8 hex characters) of the active methodology: the effective version and the active
	 * matrix, entries sorted by criterion, then, from V2, the value tables of the criteria, if any
	 * ({@link #criterionValueTable(String)}). Neither the scoring bounds nor the {@code numericMapping} of the
	 * attributes are part of it: in V3, {@link #getScaleRevision()} follows them. Stored on every assessed product
	 * ({@code impactScoreMeta}) to trace the matrix that produced a score. Computed at load time by
	 * {@link #refreshMethodologyRevision()}, and on first read for configurations built in code.
	 *
	 * @return the fingerprint
	 */
	public String getMethodologyRevision() {
		if (methodologyRevision == null) {
			refreshMethodologyRevision();
		}
		return methodologyRevision;
	}

	/**
	 * Recomputes {@link #getMethodologyRevision()}, after the matrix or the effective version changed.
	 */
	public void refreshMethodologyRevision() {
		StringBuilder canonical = new StringBuilder("v").append(effectiveMethodologyVersion());
		new TreeMap<>(activeCriteriasPonderation())
				.forEach((key, weight) -> canonical.append('|').append(key).append('=').append(decimal(weight)));
		revisionValueTables().forEach((key, table) -> {
			canonical.append("|table:").append(key).append('<').append(table == null ? "null" : table.getSource());
			if (table != null && table.getValues() != null) {
				appendSorted(canonical, table.getValues());
			}
		});
		methodologyRevision = fingerprint(canonical);
	}

	/** The value tables of the effective version, by criterion: none in V1, those of {@code v2} in V2. */
	private Map<String, ImpactScoreCriterionValueTable> revisionValueTables() {
		Map<String, ImpactScoreCriterionValueTable> tables = new TreeMap<>();
		if (isV3Active()) {
			activeCriteriasPonderation().keySet().forEach(key -> {
				ImpactScoreCriterionValueTable table = criterionValueTable(key);
				if (table != null) {
					tables.put(key, table);
				}
			});
		} else if (isAtLeastV2() && v2 != null && v2.getCriteriaValueTables() != null) {
			tables.putAll(v2.getCriteriaValueTables());
		}
		return tables;
	}

	/**
	 * Short SHA-256 fingerprint (8 hex characters) of the frozen scale of a vertical in V3: for each criterion of the
	 * matrix, its bounds, its low value and every setting of the attributes that turns an indexed value into a note
	 * (direction, transform, output range, {@code numericMapping}, derivation and its sources, mappings read by a value
	 * table), then the "not applicable" rules and the thresholds. The brand criteria, which have no frozen scale, the
	 * date, the counts and the name of the low value rule are not part of it. Set at load time.
	 *
	 * @return the fingerprint, {@code null} before V3 or without scale
	 */
	public String getScaleRevision() {
		return isV3Active() ? scaleRevision : null;
	}

	/**
	 * The frozen bounds and the low value of a weighted criterion in V3.
	 *
	 * @param key the criterion
	 * @return its entry in {@link #getScale()}
	 * @throws IllegalStateException without scale, or when the scale does not hold the criterion: refused at load time,
	 *                               so only a configuration built in code can reach it
	 */
	public ImpactScoreScale.Criterion frozenCriterion(String key) {
		ImpactScoreScale.Criterion criterion = scale == null ? null : scale.getCriteria().get(key);
		if (criterion == null) {
			throw new IllegalStateException("ImpactScore version 3 has no frozen scale for " + key);
		}
		return criterion;
	}

	/**
	 * The note of a value on the frozen scale of its criterion, in V3: its place between the bounds, clamped, in the
	 * direction of the criterion. The batch stores it in {@code scores.<KEY>.relativ.value}. Not for a brand criterion,
	 * which has its own scale.
	 *
	 * @param criterion the attribute configuration of the criterion
	 * @param rawValue  the value, in the unit of {@code scores.<KEY>.value}: for a class its value in
	 *                  {@code numericMapping}, for a value table the value of the table
	 * @return the note, from 0 to 5, 5 for the best
	 * @throws IllegalStateException before version 3, where no scale is loaded, and when the scale does not hold the
	 *                               criterion
	 */
	public double relative(AttributeConfig criterion, double rawValue) {
		ImpactScoreScale.Criterion bounds = frozenCriterion(criterion.getKey());
		double best = StandardiserService.DEFAULT_MAX_RATING;
		double place = ImpactScoreScale.place(rawValue, bounds.getMin(), bounds.getMax(), 0.0, best);
		return criterion.getImpactBetterIs() == AttributeComparisonRule.LOWER ? best - place : place;
	}

	/**
	 * Recomputes {@link #getScaleRevision()} from {@link #getScale()}, once the scale is validated.
	 *
	 * @param attributesConfig the attributes of the vertical, once merged
	 */
	public void refreshScaleRevision(AttributesConfig attributesConfig) {
		scaleRevision = scale == null ? null : scaleFingerprint(attributesConfig);
	}

	private String scaleFingerprint(AttributesConfig attributesConfig) {
		StringBuilder canonical = new StringBuilder("scale|coverage=").append(decimal(minRealWeightCoverage()))
				.append("|count=").append(minRealCriteriaCount());
		new TreeMap<>(activeCriteriasPonderation()).forEach((key, weight) -> {
			ImpactScoreScale.Criterion criterion = scale.getCriteria().get(key);
			if (weight == null || weight <= 0.0 || isOutOfCoverage(key) || criterion == null) {
				return;
			}
			canonical.append('|').append(key).append('=').append(decimal(criterion.getMin())).append("..")
					.append(decimal(criterion.getMax())).append(";low=").append(decimal(criterion.getLowValue()));
			AttributeConfig attribute = attributesConfig == null ? null : attributesConfig.getAttributeConfigByKey(key);
			if (attribute != null) {
				ScoreScoringConfig scoring = attribute.getScoring() == null ? new ScoreScoringConfig()
						: attribute.getScoring();
				canonical.append(';').append(attribute.getImpactBetterIs()).append(';').append(scoring.getTransform())
						.append(';').append(decimal(scoring.getScale().getMin())).append("..")
						.append(decimal(scoring.getScale().getMax()));
				appendReading(canonical, key, attribute, attributesConfig);
			}
		});
		if (v3 != null && v3.getNotApplicable() != null) {
			v3.getNotApplicable().stream()
					.map(rule -> "|notApplicable:" + rule.getCriterion() + '<' + rule.getAttribute()
							+ rule.getValues().stream().sorted().map(ImpactScoreConfig::delimited).collect(Collectors.joining()))
					.sorted().forEach(canonical::append);
		}
		return fingerprint(canonical);
	}

	/**
	 * Appends how the raw value of a criterion is read, by the same three ways as the scoring: from its value table,
	 * from the sources of a derived attribute, or from the attribute itself.
	 */
	private void appendReading(StringBuilder canonical, String key, AttributeConfig attribute,
			AttributesConfig attributesConfig) {
		ImpactScoreCriterionValueTable table = criterionValueTable(key);
		if (table != null) {
			// The table itself is part of the methodology revision
			AttributeConfig source = attributesConfig.getAttributeConfigByKey(table.getSource());
			if (source != null && source.getMappings() != null) {
				canonical.append(";mappings");
				new TreeMap<>(source.getMappings())
						.forEach((from, to) -> canonical.append(delimited(from)).append(delimited(to)));
			}
			return;
		}
		if (!attribute.isDerivedScore()) {
			appendNumericReading(canonical, attribute);
			return;
		}
		canonical.append(";derived=").append(attribute.scoreDerivationMethod());
		if (attribute.scoreDerivationMethod() == ScoreDerivationMethod.SCREEN_AREA_DENSITY) {
			canonical.append(';').append(decimal(attribute.getScoreDerivation().getAspectRatioWidth())).append(':')
					.append(decimal(attribute.getScoreDerivation().getAspectRatioHeight()));
		}
		for (String sourceKey : attribute.getScoreSources()) {
			canonical.append(";source").append(delimited(sourceKey));
			AttributeConfig source = attributesConfig.getAttributeConfigByKey(sourceKey);
			if (source != null) {
				appendNumericReading(canonical, source);
			}
		}
	}

	/** A numeric attribute is read as it is, any other one through its {@code numericMapping}. */
	private static void appendNumericReading(StringBuilder canonical, AttributeConfig attribute) {
		if (attribute.getFilteringType() == AttributeType.NUMERIC) {
			canonical.append(";numeric");
			return;
		}
		canonical.append(";mapped");
		if (attribute.getNumericMapping() != null) {
			new TreeMap<>(attribute.getNumericMapping())
					.forEach((value, number) -> canonical.append(delimited(value)).append(decimal(number)));
		}
	}

	/** A free text preceded by its length: {@code [a, b]} and {@code [a,b]} never give the same characters. */
	private static String delimited(String text) {
		return text == null ? ",null" : "," + text.length() + ':' + text;
	}

	private static void appendSorted(StringBuilder canonical, Map<String, Double> values) {
		new TreeMap<>(values).forEach((key, value) -> canonical.append(',').append(key).append('=').append(decimal(value)));
	}

	private static String decimal(Double value) {
		return value == null ? "null" : BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
	}

	private static String fingerprint(StringBuilder canonical) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest).substring(0, 8);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is not available", e);
		}
	}

	public Integer getMethodologyVersion() {
		return methodologyVersion;
	}
	public void setMethodologyVersion(Integer methodologyVersion) {
		this.methodologyVersion = methodologyVersion;
		this.methodologyRevision = null;
	}
	public ImpactScoreV2Config getV2() {
		return v2;
	}
	public void setV2(ImpactScoreV2Config v2) {
		this.v2 = v2;
		this.methodologyRevision = null;
	}
	public ImpactScoreV3Config getV3() {
		return v3;
	}
	public void setV3(ImpactScoreV3Config v3) {
		this.v3 = v3;
		this.methodologyRevision = null;
	}
	/**
	 * @return the frozen scale of a vertical in V3, {@code null} otherwise
	 */
	public ImpactScoreScale getScale() {
		return scale;
	}
	/**
	 * @param scale the scale of the vertical, {@code null} for none; {@link #refreshScaleRevision} follows
	 */
	public void setScale(ImpactScoreScale scale) {
		this.scale = scale;
		this.scaleRevision = null;
	}
	public boolean isBrandCriteriaEnabled() {
		return brandCriteriaEnabled;
	}
	/**
	 * Lets the brand criteria of the active block enter the active matrix. The revision is recomputed on next read.
	 *
	 * @param brandCriteriaEnabled true when {@code impactscore.brand-reliability-verticals} lists the vertical
	 */
	public void setBrandCriteriaEnabled(boolean brandCriteriaEnabled) {
		this.brandCriteriaEnabled = brandCriteriaEnabled;
		this.methodologyRevision = null;
	}
	/**
	 * @param reservedPlacesEnabled true when {@code impactscore.reserved-places-verticals} lists the vertical
	 */
	public void setReservedPlacesEnabled(boolean reservedPlacesEnabled) {
		this.reservedPlacesEnabled = reservedPlacesEnabled;
	}
	/**
	 * Whether the batch scores every product without offers, out of the ranking, and not only those that hold a score
	 * (GOU-5912). Never before version 3: a first score would depend on the products of the batch.
	 *
	 * @return {@code true} in version 3 when {@code impactscore.score-without-offers-verticals} lists the vertical
	 */
	public boolean isScoredWithoutOffers() {
		return scoredWithoutOffers && isV3Active();
	}
	/**
	 * @param scoredWithoutOffers true when {@code impactscore.score-without-offers-verticals} lists the vertical
	 */
	public void setScoredWithoutOffers(boolean scoredWithoutOffers) {
		this.scoredWithoutOffers = scoredWithoutOffers;
	}
	public Integer getMethodologyVersionOverride() {
		return methodologyVersionOverride;
	}
	/**
	 * Forces the methodology version from the environment. The revision is recomputed on next read.
	 *
	 * @param methodologyVersionOverride the forced version, {@code null} to follow the file
	 */
	public void setMethodologyVersionOverride(Integer methodologyVersionOverride) {
		this.methodologyVersionOverride = methodologyVersionOverride;
		this.methodologyRevision = null;
	}

	/**
	 * The raw V1 matrix, as read from the file. Readers use {@link #activeCriteriasPonderation()}; only loading and
	 * the configuration generation (which stays on V1) read it directly.
	 *
	 * @return the V1 matrix
	 */
	public Map<String, Double> getCriteriasPonderation() {
		return criteriasPonderation;
	}
	public void setCriteriasPonderation(Map<String, Double> criteriasPonderation) {
		this.criteriasPonderation = criteriasPonderation;
		this.methodologyRevision = null;
	}
	public Integer getMinDistinctValuesForSigma() {
		return minDistinctValuesForSigma;
	}
	public void setMinDistinctValuesForSigma(Integer minDistinctValuesForSigma) {
		this.minDistinctValuesForSigma = minDistinctValuesForSigma;
	}
	public String getYamlPrompt() {
		return yamlPrompt;
	}
	public void setYamlPrompt(String yamlPrompt) {
		this.yamlPrompt = yamlPrompt;
	}
	public String getAiJsonResponse() {
		return aiJsonResponse;
	}
	public void setAiJsonResponse(String aiJsonResponse) {
		this.aiJsonResponse = aiJsonResponse;
	}
	public String getPromptRevision() {
		return promptRevision;
	}
	public void setPromptRevision(String promptRevision) {
		this.promptRevision = promptRevision;
	}
	public org.open4goods.model.ai.ImpactScoreAiResult getAiResult() {
		return aiResult;
	}
	public void setAiResult(org.open4goods.model.ai.ImpactScoreAiResult aiResult) {
		this.aiResult = aiResult;
	}

	public Map<String, ImpactScoreAuditTexts> getAuditTextsByEdition() {
		return auditTextsByEdition;
	}

	public void setAuditTextsByEdition(Map<String, ImpactScoreAuditTexts> auditTextsByEdition) {
		this.auditTextsByEdition = auditTextsByEdition;
	}


}
