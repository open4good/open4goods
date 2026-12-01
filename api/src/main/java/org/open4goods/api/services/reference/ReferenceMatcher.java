package org.open4goods.api.services.reference;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.product.Product;
import org.open4goods.model.util.ProductModelCandidateHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Attaches source records to catalogue products, conservatively: a wrong attachment puts the data of another product
 * on a page, so an ambiguous case is rejected rather than guessed (P0-5,
 * {@code docs/datasources/integration/README.md} section 3.2).
 *
 * <p>{@link #selectUnique} chooses among the candidates of a search made for one product: GTIN, then brand, then
 * model label contained in a whole catalogue label. It is the selection of {@code EprelCompletionService}, extracted
 * unchanged (GOU-3303). What is specific to a source (brand equivalences, preferences between records, rule
 * switches) comes with its {@link CandidateView}.
 */
public class ReferenceMatcher {

	private static final Logger LOGGER = LoggerFactory.getLogger(ReferenceMatcher.class);

	/** Shortest compact model accepted as contained in a longer label without word boundaries. */
	public static final int MIN_COMPACT_MODEL_CONTAINMENT_LENGTH = 7;

	/** Evidence score of an equal model (normalized or compact), see {@link #modelEvidenceScore}. */
	public static final int EQUAL_MODEL_SCORE = 3;

	/**
	 * Checks whether a catalogue brand is compatible with a candidate.
	 *
	 * @param <T> candidate type
	 */
	@FunctionalInterface
	public interface BrandCompatibility<T> {

		/**
		 * @param brand           catalogue brand, {@code null} when the product has none
		 * @param candidate       the candidate
		 * @param modelCandidates product model labels, for an equivalence accepted on an equal model only
		 * @return {@code true} when the brand is compatible with the candidate
		 */
		boolean test(String brand, T candidate, List<String> modelCandidates);
	}

	/**
	 * Narrows the candidates of a product with a rule of the source, before the brand and model steps.
	 *
	 * @param <T> candidate type
	 */
	@FunctionalInterface
	public interface CandidateNarrowing<T> {

		/**
		 * @param product         product being completed
		 * @param candidates      candidates left after the GTIN step
		 * @param modelCandidates product model labels
		 * @return the candidates kept, empty when none can be the product
		 */
		List<T> narrow(Product product, List<T> candidates, List<String> modelCandidates);
	}

	/**
	 * How {@link #selectUnique} reads a candidate type. Build it for the vertical of the selection: the brand
	 * compatibility and the preference can depend on it.
	 *
	 * @param <T>                    candidate type
	 * @param source                 source name, prefixed to the log messages ({@code EPREL})
	 * @param id                     identifier of a candidate in the log messages (EPREL registration number)
	 * @param gtins                  GTINs published by a candidate, raw, {@code null} elements allowed
	 * @param model                  model identifier of a candidate
	 * @param brandFilter            narrows candidates by the catalogue brand
	 * @param compatibleBrand        whether the catalogue brand is compatible with a candidate
	 * @param preference             orders candidates of equal model evidence, the preferred one greatest
	 * @param shortWordEvidenceGuard requires {@value #MIN_COMPACT_MODEL_CONTAINMENT_LENGTH} compact characters for
	 *                               a catalogue label found as a whole word in a candidate model (score 1)
	 * @param narrowing              narrows the candidates without GTIN match; none left is
	 *                               {@link ReferenceMatchStatus#NO_MATCH} (EPREL split systems, GOU-3279)
	 * @param unresolvedTie          whether candidates tied on model evidence are records that no product label
	 *                               tells apart; such a tie is {@link ReferenceMatchStatus#AMBIGUOUS} rather than
	 *                               broken by the preference (EPREL split systems, GOU-3279)
	 */
	public record CandidateView<T>(String source, Function<T, String> id, Function<T, Collection<String>> gtins,
			Function<T, String> model, BiFunction<List<T>, String, List<T>> brandFilter,
			BrandCompatibility<T> compatibleBrand, Comparator<T> preference, boolean shortWordEvidenceGuard,
			CandidateNarrowing<T> narrowing, BiPredicate<List<T>, List<String>> unresolvedTie) {

		/** A view without narrowing nor unresolved tie. */
		public CandidateView(String source, Function<T, String> id, Function<T, Collection<String>> gtins,
				Function<T, String> model, BiFunction<List<T>, String, List<T>> brandFilter,
				BrandCompatibility<T> compatibleBrand, Comparator<T> preference, boolean shortWordEvidenceGuard) {
			this(source, id, gtins, model, brandFilter, compatibleBrand, preference, shortWordEvidenceGuard,
					(product, candidates, modelCandidates) -> candidates, (tied, modelCandidates) -> false);
		}

		int score(T candidate, List<String> modelCandidates) {
			return modelEvidenceScore(model.apply(candidate), modelCandidates, shortWordEvidenceGuard);
		}
	}

	/**
	 * Selects exactly one candidate of a search made for a product, with conservative evidence.
	 *
	 * <p>GTIN matches are authoritative. Otherwise, multiple candidates are first narrowed by brand, then by a
	 * whole-label model containment check. This avoids accepting a broad prefix/wildcard hit unless the catalogue has a
	 * longer model label that uniquely names the variant. The {@link CandidateView#narrowing()} of the source applies
	 * first. Sibling variants ("WAN 280", "WAN 281") and {@link CandidateView#unresolvedTie() unresolved ties} left
	 * equal are rejected; other ties go to the greatest model evidence, then to the greatest {@link CandidateView#preference()}.
	 *
	 * <p>Without a catalogue brand, a candidate naming another GTIN is rejected (GOU-3106): a model label such as
	 * "iPhone 15 128 GB" is also registered by resellers under their own GTIN. A brand only borrowed from a previous
	 * EPREL match ({@link Product#isBrandOnlyFromEprel()}) is not a catalogue brand.
	 *
	 * @param <T>             candidate type
	 * @param product         product being completed
	 * @param modelCandidates product model and alternate model labels
	 * @param results         raw search results
	 * @param view            how to read a candidate
	 * @return the selected candidate ({@link ReferenceMatchStatus#MATCHED_GTIN} or
	 *         {@link ReferenceMatchStatus#MATCHED_BRAND_MODEL}), or {@link ReferenceMatchStatus#AMBIGUOUS} or
	 *         {@link ReferenceMatchStatus#NO_MATCH} without candidate
	 */
	public <T> ReferenceMatch<T> selectUnique(Product product, List<String> modelCandidates, List<T> results,
			CandidateView<T> view) {
		Long productGtin = numericGtin(product.gtin());
		List<T> gtinMatches = results.stream().filter(candidate -> hasSameGtin(productGtin, candidate, view)).toList();
		if (gtinMatches.size() == 1) {
			return new ReferenceMatch<>(ReferenceMatchStatus.MATCHED_GTIN, gtinMatches.getFirst());
		}
		if (gtinMatches.size() > 1) {
			LOGGER.info("{} GTIN matched {} candidates for {}", view.source(), gtinMatches.size(), product);
			return selectDeterministicBest(gtinMatches, modelCandidates, productGtin, product.brand(), view,
					ReferenceMatchStatus.MATCHED_GTIN, product, "GTIN");
		}

		String brand = product.isBrandOnlyFromEprel() ? null : product.brand();
		if (StringUtils.isBlank(brand)) {
			List<T> withoutConflict = results.stream()
					.filter(candidate -> !hasConflictingGtin(productGtin, candidate, view)).toList();
			if (withoutConflict.isEmpty()) {
				LOGGER.warn("Rejecting {} {} results for {}: no catalogue brand and only other GTINs", results.size(),
						view.source(), product);
				return ReferenceMatch.noMatch();
			}
			results = withoutConflict;
		}

		results = view.narrowing().narrow(product, results, modelCandidates);
		if (results.isEmpty()) {
			return ReferenceMatch.noMatch();
		}

		if (results.size() == 1) {
			T onlyResult = results.getFirst();
			if (view.compatibleBrand().test(brand, onlyResult, modelCandidates)
					&& view.score(onlyResult, modelCandidates) > 0) {
				return new ReferenceMatch<>(ReferenceMatchStatus.MATCHED_BRAND_MODEL, onlyResult);
			}
			LOGGER.warn("Rejecting single {} result {} for {}: missing brand or model evidence", view.source(),
					view.id().apply(onlyResult), product);
			return ReferenceMatch.noMatch();
		}

		List<T> narrowed = view.brandFilter().apply(results, brand);
		if (narrowed.size() == 1) {
			LOGGER.info("Brand filter reduced {} {} results to 1 ({}) for {}-{}", results.size(), view.source(),
					view.id().apply(narrowed.getFirst()), product.brand(), product.model());
			return new ReferenceMatch<>(ReferenceMatchStatus.MATCHED_BRAND_MODEL, narrowed.getFirst());
		}

		List<T> modelMatches = narrowed.stream().filter(candidate -> view.score(candidate, modelCandidates) > 0)
				.toList();
		if (modelMatches.size() == 1) {
			LOGGER.info("Model label filter reduced {} {} results to 1 ({}) for {}-{}", results.size(), view.source(),
					view.id().apply(modelMatches.getFirst()), product.brand(), product.model());
			return new ReferenceMatch<>(ReferenceMatchStatus.MATCHED_BRAND_MODEL, modelMatches.getFirst());
		}
		if (modelMatches.size() > 1) {
			int highestScore = modelMatches.stream().mapToInt(candidate -> view.score(candidate, modelCandidates))
					.max().orElse(0);
			List<T> bestMatches = modelMatches.stream()
					.filter(candidate -> view.score(candidate, modelCandidates) == highestScore).toList();
			if (bestMatches.size() == 1) {
				LOGGER.info("Model label filter (best score) reduced {} {} results to 1 ({}) for {}-{}",
						results.size(), view.source(), view.id().apply(bestMatches.getFirst()), product.brand(),
						product.model());
				return new ReferenceMatch<>(ReferenceMatchStatus.MATCHED_BRAND_MODEL, bestMatches.getFirst());
			}
			if (view.unresolvedTie().test(bestMatches, modelCandidates)) {
				LOGGER.warn("Rejecting {} tied {} records {} for {}: no product reference tells them apart",
						bestMatches.size(), view.source(), ids(bestMatches, view), product);
				return ReferenceMatch.ambiguous();
			}
			if (hasSiblingDrift(bestMatches, view)
					&& bestMatches.stream().noneMatch(candidate -> hasSameGtin(productGtin, candidate, view))) {
				LOGGER.warn("Rejecting {} {} model-label matches {} for {} because sibling variants remain ambiguous",
						bestMatches.size(), view.source(), ids(bestMatches, view), product);
				return ReferenceMatch.ambiguous();
			}
			return selectDeterministicBest(bestMatches, modelCandidates, productGtin, brand, view,
					ReferenceMatchStatus.MATCHED_BRAND_MODEL, product, "model label");
		}
		return selectDeterministicBest(narrowed.isEmpty() ? results : narrowed, modelCandidates, productGtin, brand,
				view, ReferenceMatchStatus.MATCHED_BRAND_MODEL, product, "fallback");
	}

	private <T> ReferenceMatch<T> selectDeterministicBest(List<T> candidates, List<String> modelCandidates,
			Long productGtin, String brand, CandidateView<T> view, ReferenceMatchStatus status, Product product,
			String reason) {
		if (candidates == null || candidates.isEmpty()) {
			return ReferenceMatch.noMatch();
		}
		Comparator<T> order = Comparator.<T>comparingInt(candidate -> view.score(candidate, modelCandidates))
				.thenComparing(view.preference()).reversed();
		List<T> eligible = candidates.stream()
				.filter(candidate -> view.compatibleBrand().test(brand, candidate, modelCandidates))
				.filter(candidate -> view.score(candidate, modelCandidates) > 0
						|| hasSameGtin(productGtin, candidate, view))
				.sorted(order).toList();
		if (eligible.isEmpty()) {
			return ReferenceMatch.noMatch();
		}
		int highestScore = view.score(eligible.getFirst(), modelCandidates);
		List<T> highestScoreMatches = eligible.stream()
				.filter(candidate -> view.score(candidate, modelCandidates) == highestScore).toList();
		if (view.unresolvedTie().test(highestScoreMatches, modelCandidates)) {
			LOGGER.warn("Rejecting deterministic {} {} selection {} for {}: tied records that no product reference"
					+ " tells apart", view.source(), reason, ids(highestScoreMatches, view), product);
			return ReferenceMatch.ambiguous();
		}
		if (highestScoreMatches.size() > 1 && hasSiblingDrift(highestScoreMatches, view)
				&& highestScoreMatches.stream().noneMatch(candidate -> hasSameGtin(productGtin, candidate, view))) {
			LOGGER.warn("Rejecting deterministic {} {} selection {} for {} because sibling variants remain ambiguous",
					view.source(), reason, ids(highestScoreMatches, view), product);
			return ReferenceMatch.ambiguous();
		}
		T selected = eligible.getFirst();
		LOGGER.info("Deterministically selected {} result {} for {} from {} {} candidates", view.source(),
				view.id().apply(selected), product, eligible.size(), reason);
		return new ReferenceMatch<>(status, selected);
	}

	/**
	 * Scores how explicitly the catalogue labels name a reference model: 3 for the same model, 2 when a label
	 * contains it, 1 when it contains a label, 0 otherwise. Containment is by whole words, or without spaces from
	 * {@value #MIN_COMPACT_MODEL_CONTAINMENT_LENGTH} characters. With {@code shortWordEvidenceGuard}, a label found
	 * as a whole word in the model scores 1 from {@value #MIN_COMPACT_MODEL_CONTAINMENT_LENGTH} compact characters
	 * only (GOU-3278).
	 *
	 * @param referenceModel         model identifier of the source
	 * @param modelCandidates        catalogue model labels
	 * @param shortWordEvidenceGuard whether the whole-word rule of score 1 has a minimal length
	 * @return the score
	 */
	public static int modelEvidenceScore(String referenceModel, List<String> modelCandidates,
			boolean shortWordEvidenceGuard) {
		String normalizedModel = ProductModelCandidateHelper.normalizePhrase(referenceModel);
		String compactModel = ProductModelCandidateHelper.compactModel(referenceModel);
		if (normalizedModel == null || compactModel == null) {
			return 0;
		}
		int maxScore = 0;
		for (String modelCandidate : modelCandidates) {
			String normalizedCandidate = ProductModelCandidateHelper.normalizePhrase(modelCandidate);
			String compactCandidate = ProductModelCandidateHelper.compactModel(modelCandidate);
			if (normalizedCandidate == null || compactCandidate == null) {
				continue;
			}
			if (normalizedModel.equals(normalizedCandidate) || compactModel.equals(compactCandidate)) {
				maxScore = Math.max(maxScore, EQUAL_MODEL_SCORE);
			} else if (containsWholePhrase(normalizedCandidate, normalizedModel)
					|| (compactModel.length() >= MIN_COMPACT_MODEL_CONTAINMENT_LENGTH
							&& compactCandidate.contains(compactModel))) {
				maxScore = Math.max(maxScore, 2);
			} else if ((containsWholePhrase(normalizedModel, normalizedCandidate)
					&& (compactCandidate.length() >= MIN_COMPACT_MODEL_CONTAINMENT_LENGTH || !shortWordEvidenceGuard))
					|| (compactCandidate.length() >= MIN_COMPACT_MODEL_CONTAINMENT_LENGTH
							&& compactModel.contains(compactCandidate))) {
				maxScore = Math.max(maxScore, 1);
			}
		}
		return maxScore;
	}

	private static <T> boolean hasSiblingDrift(List<T> candidates, CandidateView<T> view) {
		for (int i = 0; i < candidates.size(); i++) {
			for (int j = i + 1; j < candidates.size(); j++) {
				if (ProductModelCandidateHelper.isSiblingDrift(view.model().apply(candidates.get(i)),
						view.model().apply(candidates.get(j)))) {
					return true;
				}
			}
		}
		return false;
	}

	private static <T> List<String> ids(List<T> candidates, CandidateView<T> view) {
		return candidates.stream().map(view.id()).toList();
	}

	private static <T> boolean hasSameGtin(Long productGtin, T candidate, CandidateView<T> view) {
		if (productGtin == null || candidate == null) {
			return false;
		}
		return candidateGtins(candidate, view).contains(productGtin);
	}

	/**
	 * @param <T>         candidate type
	 * @param productGtin product GTIN, {@code null} when unknown
	 * @param candidate   candidate record
	 * @param view        reading of the candidate
	 * @return {@code true} when the candidate publishes a GTIN and it is not the product's; {@code false} when it has
	 *         none
	 */
	public static <T> boolean hasConflictingGtin(Long productGtin, T candidate, CandidateView<T> view) {
		if (candidate == null || candidateGtins(candidate, view).isEmpty()) {
			return false;
		}
		return productGtin != null && !hasSameGtin(productGtin, candidate, view);
	}

	private static <T> List<Long> candidateGtins(T candidate, CandidateView<T> view) {
		Collection<String> gtins = view.gtins().apply(candidate);
		return gtins == null ? List.of()
				: gtins.stream().map(ReferenceMatcher::numericGtin).filter(Objects::nonNull).toList();
	}

	private static boolean containsWholePhrase(String container, String contained) {
		return (" " + container + " ").contains(" " + contained + " ");
	}

	/**
	 * @param value GTIN as published
	 * @return the numeric GTIN, or {@code null} when absent or not a number
	 */
	public static Long numericGtin(String value) {
		if (value == null) {
			return null;
		}
		try {
			return Long.valueOf(value.trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}
}
