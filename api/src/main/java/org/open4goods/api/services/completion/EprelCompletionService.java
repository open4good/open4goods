package org.open4goods.api.services.completion;

import java.lang.reflect.Array;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.EprelMatchingProperties;
import org.open4goods.commons.services.AbstractCompletionService;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.commons.exceptions.AggregationSkipException;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.eprel.EprelModelAliasTable;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.util.ProductModelCandidateHelper;
import org.open4goods.model.util.ProductModelCandidateHelper.ModelCandidateSource;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.eprelservice.service.EprelSearchService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;

/**
 * Enriches catalogue products with EPREL (EU energy label) data.
 *
 * <p>Search flow per product: {@link EprelSearchService#search} runs the tiered
 * GTIN → model strategy; {@link #selectUniqueResult} then narrows candidates
 * conservatively (GTIN → brand → model-label containment) to guard against false
 * positives. A wrong EPREL match would corrupt energy-class and category attributes,
 * so the selection deliberately rejects ambiguous results rather than guessing.
 *
 * <p>Re-processing is throttled via {@code getDatasourceCodes()} timestamps: a product
 * associated with an EPREL record is searched again after {@code api.eprelRefreshDays}
 * (default 1 day), a product without association after {@code api.eprelMissRefreshDays}
 * (default 7 days) or as soon as its search inputs change (GOU-2099), see
 * {@link #shouldProcess(VerticalConfig, Product)}.
 *
 * <p>Known debt: EPREL category attributes are applied without per-vertical
 * filtering — see the inline TODO for details.
 */
public class EprelCompletionService extends AbstractCompletionService {

	public static final String EPREL_DS_NAME = "eprel";

	/**
	 * Key of {@code datasourceCodes} holding the {@link #searchSignature signature} of the inputs of the last
	 * EPREL search (GOU-2099). Not a datasource: {@link Product#removeDatasourceData(String)} keeps it.
	 */
	public static final String EPREL_SEARCH_SIGNATURE_CODE = Product.EPREL_SEARCH_SIGNATURE_CODE;

	private static final long DAY_MS = 24L * 3600 * 1000;
	private static final int MIN_COMPACT_MODEL_CONTAINMENT_LENGTH = 7;
	/** Evidence score of an equal model (normalized or compact), see {@link #getModelEvidenceScore}. */
	private static final int EQUAL_MODEL_SCORE = 3;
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
	/** Indoor unit sold as the product, named in a normalized offer title (French, Italian, Spanish, English, German). */
	private static final Pattern INDOOR_UNIT = Pattern.compile(UNIT_NOT_THE_PRODUCT_BEFORE
			+ "\\b(unite interieure|unita interna|unidad interior|indoor unit|innengerat|innenteil)\\b"
			+ UNIT_NOT_INCLUDED_AFTER);
	/** Outdoor unit sold as the product, named in a normalized offer title. */
	private static final Pattern OUTDOOR_UNIT = Pattern.compile(UNIT_NOT_THE_PRODUCT_BEFORE
			+ "\\b(unite exterieure|unita esterna|unidad exterior|outdoor unit|aussengerat|groupe exterieur)\\b"
			+ UNIT_NOT_INCLUDED_AFTER);

	private final EprelSearchService eprelSearchService;
	private final ApiProperties apiProperties;
	private final StandardAggregator aggregator;

	public EprelCompletionService(VerticalsConfigService verticalConfigService, ProductRepository dataRepository, ApiProperties apiProperties, EprelSearchService eprelSearchService, AggregationFacadeService aggregationFacade) {

		// TODO(p3,conf) : Should set a specific log level here (not "agg(regation)" one)
		super(dataRepository, verticalConfigService, apiProperties.logsFolder(), apiProperties.aggLogLevel());

		this.apiProperties = apiProperties;
		this.eprelSearchService = eprelSearchService;
		this.aggregator = aggregationFacade.getStandardAggregator();
	}

	/**
	 * Decides whether the product is searched in EPREL again (GOU-2099).
	 *
	 * <ul>
	 * <li>never searched: {@code true};</li>
	 * <li>associated with an EPREL record at the last search: {@code true} once {@code api.eprelRefreshDays} have
	 * elapsed, to follow the new label versions;</li>
	 * <li>left without association at the last search: {@code true} as soon as its GTIN, its model candidates or
	 * the EPREL groups of the vertical changed since that search (new identifiers can match), otherwise once
	 * {@code api.eprelMissRefreshDays} have elapsed (records added to the catalogue). Such a search runs every
	 * model strategy on every candidate, contains and regular expression queries included, and most products of
	 * some verticals have no EPREL record (smartphones sold before the 2025 regulation): searching them again on
	 * each daily batch made it last hours.</li>
	 * </ul>
	 *
	 * <p>Excluded products follow the same rule: the exclusion depends on the EPREL association
	 * ({@code missing_eprel}), so their search is what can bring them back.
	 *
	 * <p>A product searched before the signature was recorded has none: its inputs are deemed unchanged.
	 */
	@Override
	public boolean shouldProcess(VerticalConfig vertical, Product data) {
		Long lastProcessed = data.getDatasourceCodes().get(getDatasourceName());
		if (lastProcessed == null) {
			return true;
		}
		long age = System.currentTimeMillis() - lastProcessed;
		if (data.getEprelDatas() != null) {
			return age > apiProperties.getEprelRefreshDays() * DAY_MS;
		}
		Long signature = data.getDatasourceCodes().get(EPREL_SEARCH_SIGNATURE_CODE);
		if (signature != null && signature.longValue() != searchSignature(vertical, data)) {
			return true;
		}
		return age > apiProperties.getEprelMissRefreshDays() * DAY_MS;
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
		List<String> models = withEprelModelAlias(vertical, data, modelCandidates(data));
		return searchSignature(data.gtin(), models, vertical == null ? null : vertical.getEprelGroupNames());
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
	 * Searches EPREL for the product's GTIN and model candidates, selects a unique
	 * match, resolves the latest label version, and applies the resulting energy-class
	 * and category attributes via the standard aggregation pipeline.
	 *
	 * @param vertical vertical context (used for EPREL category restriction)
	 * @param data     product to enrich (mutated in place)
	 */
	@Override
	public void processProduct(VerticalConfig vertical, Product data) {

		List<String> models = withEprelModelAlias(vertical, data, modelCandidates(data));
		data.getDatasourceCodes().put(EPREL_SEARCH_SIGNATURE_CODE,
				searchSignature(data.gtin(), models, vertical.getEprelGroupNames()));

		List<EprelProduct> results = eprelSearchService.search(data.gtin(), models, vertical.getEprelGroupNames());

		if (null == results || results.size() == 0) {
			logger.warn("No EPREL results when completing {}-{}", data.brand(), data.model());
			data.setEprelDatas(null);
			data.getExternalIds().setEprel(null);
			data.removeDatasourceData(getDatasourceName());
			markCompletionAttempt(data);
			return;
		}
		Optional<EprelProduct> selected = selectUniqueResult(results, data, models, vertical);
		if (selected.isPresent() && !hasSameGtin(data.gtin(), selected.get())
				&& apiProperties.getEprelMatching().isPreferTitledSibling()) {
			selected = preferTitledSibling(selected.get(), data, models, vertical);
		}
		if (selected.isEmpty()) {
			logger.warn("No safe unique EPREL result ({} candidates) when completing {}", results.size(), data);
			data.removeDatasourceData(getDatasourceName());
			markCompletionAttempt(data);
			return;
		}
		{
			logger.info("Completing product {} with EPREL datas", data);

			boolean strongEvidence = hasSameGtin(data.gtin(), selected.get())
					|| getModelEvidenceScore(selected.get(), models) >= EQUAL_MODEL_SCORE;
			EprelProduct eprelData = resolveLatestVersion(selected.get(), vertical);

			data.setEprelDatas(eprelData);
			data.getExternalIds().setEprel(eprelData.getEprelRegistrationNumber());
			if (strongEvidence || !apiProperties.getEprelMatching().isPromoteModelOnStrongEvidenceOnly()) {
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

			// TODO : Filter per vertical

			// Setting the computed flag
			markCompletionAttempt(data);

			logger.info("product {} completed with EPREL datas ", data);

		}
	}

	/**
	 * Records a completion attempt, including safe negative outcomes, so the
	 * configured refresh window prevents the same product from being queried on
	 * every batch run.
	 *
	 * @param data product whose EPREL lookup completed
	 */
	private void markCompletionAttempt(Product data) {
		data.getDatasourceCodes().put(getDatasourceName(), System.currentTimeMillis());
	}

    /**
     * Selects exactly one EPREL candidate with conservative evidence.
     *
     * <p>GTIN matches are authoritative. Otherwise, multiple candidates are first
     * narrowed by brand, then by a whole-label model containment check. This avoids
     * accepting a broad prefix/wildcard EPREL hit unless the catalogue has a longer
     * model label that uniquely names the EPREL variant.
     *
     * <p>Without a catalogue brand, a candidate naming another GTIN is rejected (GOU-3106):
     * a model label such as "iPhone 15 128 GB" is also registered by resellers under their
     * own GTIN. A brand only borrowed from a previous EPREL match
     * ({@link Product#isBrandOnlyFromEprel()}) is not a catalogue brand.
     *
     * @param results raw EPREL search results
     * @param product product being completed
     * @param modelCandidates product model and alternate model labels
     * @return selected candidate, or empty when selection is ambiguous
     */
    private Optional<EprelProduct> selectUniqueResult(List<EprelProduct> results, Product product,
            List<String> modelCandidates, VerticalConfig vertical) {
        List<EprelProduct> gtinMatches = results.stream()
                .filter(candidate -> hasSameGtin(product.gtin(), candidate))
                .toList();
        if (gtinMatches.size() == 1) {
            return Optional.of(gtinMatches.getFirst());
        }
        if (gtinMatches.size() > 1) {
            logger.info("EPREL GTIN matched {} candidates for {}", gtinMatches.size(), product);
            return selectDeterministicBest(gtinMatches, modelCandidates, vertical, product, product.brand(), "GTIN");
        }

        String brand = product.isBrandOnlyFromEprel() ? null : product.brand();
        if (StringUtils.isBlank(brand)) {
            List<EprelProduct> withoutConflict = results.stream()
                    .filter(candidate -> !hasConflictingGtin(product.gtin(), candidate))
                    .toList();
            if (withoutConflict.isEmpty()) {
                logger.warn("Rejecting {} EPREL results for {}: no catalogue brand and only other GTINs",
                        results.size(), product);
                return Optional.empty();
            }
            results = withoutConflict;
        }

        if (apiProperties.getEprelMatching().isSplitSystemReferences()) {
            results = narrowSplitSystems(results, product, modelCandidates);
            if (results.isEmpty()) {
                return Optional.empty();
            }
        }

        if (results.size() == 1) {
            EprelProduct onlyResult = results.getFirst();
            if (hasCompatibleBrand(brand, onlyResult, modelCandidates, vertical)
                    && hasModelEvidence(onlyResult, modelCandidates)) {
                return Optional.of(onlyResult);
            }
            logger.warn("Rejecting single EPREL result {} for {}: missing brand or model evidence",
                    onlyResult.getEprelRegistrationNumber(), product);
            return Optional.empty();
        }

        List<EprelProduct> narrowed = eprelSearchService.filterByBrand(results, brand);
        if (narrowed.size() == 1) {
            logger.info("Brand filter reduced {} EPREL results to 1 for {}-{}", results.size(), product.brand(),
                    product.model());
            return Optional.of(narrowed.getFirst());
        }

        List<EprelProduct> modelMatches = narrowed.stream()
                .filter(candidate -> hasModelEvidence(candidate, modelCandidates))
                .toList();
        if (modelMatches.size() == 1)
        {
            logger.info("Model label filter reduced {} EPREL results to 1 for {}-{}", results.size(), product.brand(),
                    product.model());
            return Optional.of(modelMatches.getFirst());
        }
        if (modelMatches.size() > 1)
        {
            int highestScore = modelMatches.stream()
                    .mapToInt(c -> getModelEvidenceScore(c, modelCandidates))
                    .max()
                    .orElse(0);

            List<EprelProduct> bestMatches = modelMatches.stream()
                    .filter(c -> getModelEvidenceScore(c, modelCandidates) == highestScore)
                    .toList();

            if (bestMatches.size() == 1)
            {
                logger.info("Model label filter (best score) reduced {} EPREL results to 1 for {}-{}",
                        results.size(), product.brand(), product.model());
                return Optional.of(bestMatches.getFirst());
            }
            if (isUnresolvedSplitTie(bestMatches, modelCandidates))
            {
                logger.warn("Rejecting {} tied EPREL split-system records for {}: no part equals a product reference",
                        bestMatches.size(), product);
                return Optional.empty();
            }
            if (hasSiblingDrift(bestMatches) && !bestMatches.stream().anyMatch(candidate -> hasSameGtin(product.gtin(), candidate)))
            {
                logger.warn("Rejecting {} EPREL model-label matches for {} because sibling variants remain ambiguous",
                        bestMatches.size(), product);
                return Optional.empty();
            }
            return selectDeterministicBest(bestMatches, modelCandidates, vertical, product, brand, "model label");
        }
        return selectDeterministicBest(narrowed.isEmpty() ? results : narrowed, modelCandidates, vertical, product,
                brand, "fallback");
    }

    private Optional<EprelProduct> selectDeterministicBest(List<EprelProduct> candidates,
            List<String> modelCandidates, VerticalConfig vertical, Product product, String brand, String reason)
    {
        if (candidates == null || candidates.isEmpty())
        {
            return Optional.empty();
        }
        List<EprelProduct> eligible = candidates.stream()
                .filter(candidate -> hasCompatibleBrand(brand, candidate, modelCandidates, vertical))
                .filter(candidate -> hasModelEvidence(candidate, modelCandidates) || hasSameGtin(product.gtin(), candidate))
                .sorted((left, right) -> compareDeterministicCandidate(right, left, modelCandidates, vertical))
                .toList();
        if (eligible.isEmpty())
        {
            return Optional.empty();
        }
        int highestScore = getModelEvidenceScore(eligible.getFirst(), modelCandidates);
        List<EprelProduct> highestScoreMatches = eligible.stream()
                .filter(candidate -> getModelEvidenceScore(candidate, modelCandidates) == highestScore)
                .toList();
        if (isUnresolvedSplitTie(highestScoreMatches, modelCandidates))
        {
            logger.warn("Rejecting deterministic EPREL {} selection for {}: tied split-system records, no part equals a"
                    + " product reference", reason, product);
            return Optional.empty();
        }
        if (highestScoreMatches.size() > 1
                && hasSiblingDrift(highestScoreMatches)
                && !highestScoreMatches.stream().anyMatch(candidate -> hasSameGtin(product.gtin(), candidate)))
        {
            logger.warn("Rejecting deterministic EPREL {} selection for {} because sibling variants remain ambiguous",
                    reason, product);
            return Optional.empty();
        }
        EprelProduct selected = eligible.getFirst();
        logger.info("Deterministically selected EPREL result {} for {} from {} {} candidates",
                selected.getEprelRegistrationNumber(), product, eligible.size(), reason);
        return Optional.of(selected);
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
     * the system. Its system records are removed.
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
            logger.warn("Leaving {} EPREL system records for {}: its titles name an indoor or outdoor unit sold alone",
                    systems.size(), product);
            return results.stream().filter(candidate -> !isInSplitSystemGroup(candidate)).toList();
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
                            || (compactPart.length() >= MIN_COMPACT_MODEL_CONTAINMENT_LENGTH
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

    private boolean hasSiblingDrift(List<EprelProduct> candidates)
    {
        for (int i = 0; i < candidates.size(); i++)
        {
            for (int j = i + 1; j < candidates.size(); j++)
            {
                if (ProductModelCandidateHelper.isSiblingDrift(candidates.get(i).getModelIdentifier(),
                        candidates.get(j).getModelIdentifier()))
                {
                    return true;
                }
            }
        }
        return false;
    }

    private int compareDeterministicCandidate(EprelProduct left, EprelProduct right,
            List<String> modelCandidates, VerticalConfig vertical)
    {
        int comparison = Integer.compare(getModelEvidenceScore(left, modelCandidates),
                getModelEvidenceScore(right, modelCandidates));
        if (comparison != 0)
        {
            return comparison;
        }
        comparison = Boolean.compare(Boolean.TRUE.equals(left.getLastVersion()), Boolean.TRUE.equals(right.getLastVersion()));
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
        return ProductModelCandidateHelper.expandedCandidates(product);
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
        labels.add(product.model());
        labels.addAll(product.getAkaModels() == null ? Set.of() : product.getAkaModels());
        if (product.getExternalIds() != null && product.getExternalIds().getMpn() != null)
        {
            labels.addAll(product.getExternalIds().getMpn());
        }
        for (EprelModelAliasTable table : vertical.getEprelModelAliases())
        {
            Optional<String> resolved = table.resolveEprelModel(product.brand(), labels);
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
     * Checks whether an EPREL candidate publishes a GTIN other than the product's.
     *
     * @param productGtin product GTIN
     * @param candidate EPREL candidate
     * @return true when the candidate has a known GTIN and it differs; false when it publishes none
     */
    private boolean hasConflictingGtin(String productGtin, EprelProduct candidate) {
        if (candidate == null || (candidate.getNumericGtin() == null && numericValue(candidate.getGtinIdentifier()) == null)) {
            return false;
        }
        return numericValue(productGtin) != null && !hasSameGtin(productGtin, candidate);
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
        logger.info("EPREL supplier {} of {} accepted for brand {} on an equal model",
                candidate.getSupplierOrTrademark(), candidate.getEprelRegistrationNumber(), brand);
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
        String normalizedBrand = ProductModelCandidateHelper.normalizePhrase(brand);
        String normalizedSupplier = ProductModelCandidateHelper.normalizePhrase(
                candidate == null ? null : candidate.getSupplierOrTrademark());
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
     * Checks whether an EPREL model is explicitly named by one product model label.
     *
     * @param candidate EPREL candidate
     * @param modelCandidates product model labels
     * @return true when model identifiers match exactly or by safe containment
     */
    private boolean hasModelEvidence(EprelProduct candidate, List<String> modelCandidates)
    {
        return getModelEvidenceScore(candidate, modelCandidates) > 0;
    }

    private int getModelEvidenceScore(EprelProduct candidate, List<String> modelCandidates)
    {
        String eprelModel = candidate == null ? null : candidate.getModelIdentifier();
        String normalizedEprelModel = ProductModelCandidateHelper.normalizePhrase(eprelModel);
        String compactEprelModel = ProductModelCandidateHelper.compactModel(eprelModel);
        if (normalizedEprelModel == null || compactEprelModel == null)
        {
            return 0;
        }

        int maxScore = 0;
        for (String modelCandidate : modelCandidates)
        {
            String normalizedCandidate = ProductModelCandidateHelper.normalizePhrase(modelCandidate);
            String compactCandidate = ProductModelCandidateHelper.compactModel(modelCandidate);
            if (normalizedCandidate == null || compactCandidate == null)
            {
                continue;
            }
            if (normalizedEprelModel.equals(normalizedCandidate)
                    || compactEprelModel.equals(compactCandidate))
            {
                maxScore = Math.max(maxScore, 3);
            }
            else if (containsWholePhrase(normalizedCandidate, normalizedEprelModel)
                    || (compactEprelModel.length() >= MIN_COMPACT_MODEL_CONTAINMENT_LENGTH
                            && compactCandidate.contains(compactEprelModel)))
            {
                maxScore = Math.max(maxScore, 2);
            }
            else if ((containsWholePhrase(normalizedEprelModel, normalizedCandidate)
                            && (compactCandidate.length() >= MIN_COMPACT_MODEL_CONTAINMENT_LENGTH
                                    || !apiProperties.getEprelMatching().isShortWordEvidenceGuard()))
                    || (compactCandidate.length() >= MIN_COMPACT_MODEL_CONTAINMENT_LENGTH
                            && compactEprelModel.contains(compactCandidate)))
            {
                maxScore = Math.max(maxScore, 1);
            }
        }
        return maxScore;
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

	private DataFragment initDataFragment(Product data) {
		DataFragment df = new DataFragment();
		df.setDatasourceName(EPREL_DS_NAME);
		df.setDatasourceConfigName(EPREL_DS_NAME);
		df.setLastIndexationDate(System.currentTimeMillis());
		df.setCreationDate(System.currentTimeMillis());
		df.addReferentielAttribute(ReferentielKey.GTIN, String.valueOf(data.getId()));
		return df;
	}

}
