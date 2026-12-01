package org.open4goods.api.services.reference;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiPredicate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.api.services.reference.ReferenceMatcher.BrandCompatibility;
import org.open4goods.api.services.reference.ReferenceMatcher.CandidateView;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.product.Product;

/**
 * {@link ReferenceMatcher#selectUnique} on a record type other than EPREL. The EPREL behaviour is held by
 * {@code EprelCompletionServiceTest} and {@code EprelMatchingRegressionTest}.
 */
class ReferenceMatcherTest {

	private record SourceRecord(String id, String gtin, String brand, String model) {
	}

	private final ReferenceMatcher matcher = new ReferenceMatcher();

	private Product product;

	@BeforeEach
	void setUp() {
		product = new Product(123L);
		product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "Acme");
	}

	@Test
	void theRecordOfTheProductGtinMatchesByGtin() {
		SourceRecord byGtin = new SourceRecord("gtin", "0123", "OTHER", "X1");
		SourceRecord byModel = new SourceRecord("model", null, "ACME", "A500");

		ReferenceMatch<SourceRecord> match = matcher.selectUnique(product, List.of("A500"), List.of(byModel, byGtin),
				view(sameBrand(), false));

		assertThat(match.status()).isEqualTo(ReferenceMatchStatus.MATCHED_GTIN);
		assertThat(match.candidate()).isEqualTo(byGtin);
	}

	@Test
	void siblingVariantsNamedEquallyAreAmbiguous() {
		List<SourceRecord> records = List.of(new SourceRecord("280", null, "ACME", "WAN 280"),
				new SourceRecord("281", null, "ACME", "WAN 281"));

		ReferenceMatch<SourceRecord> match = matcher.selectUnique(product, List.of("WAN"), records,
				view(sameBrand(), false));

		assertThat(match.status()).isEqualTo(ReferenceMatchStatus.AMBIGUOUS);
		assertThat(match.candidate()).isNull();
	}

	@Test
	void theBrandCompatibilityOfTheViewReceivesTheModelCandidates() {
		SourceRecord record = new SourceRecord("aeg", null, "AEG", "L7FEE48S");
		List<List<String>> received = new ArrayList<>();
		BrandCompatibility<SourceRecord> equivalentOnEqualModel = (brand, candidate, models) -> {
			received.add(models);
			return ReferenceMatcher.modelEvidenceScore(candidate.model(), models,
					true) >= ReferenceMatcher.EQUAL_MODEL_SCORE;
		};

		ReferenceMatch<SourceRecord> equal = matcher.selectUnique(product, List.of("L7FEE48S"), List.of(record),
				view(equivalentOnEqualModel, true));
		ReferenceMatch<SourceRecord> contained = matcher.selectUnique(product, List.of("L7FEE48S MY SERIES"),
				List.of(record), view(equivalentOnEqualModel, true));

		assertThat(equal.status()).isEqualTo(ReferenceMatchStatus.MATCHED_BRAND_MODEL);
		assertThat(contained.status()).isEqualTo(ReferenceMatchStatus.NO_MATCH);
		assertThat(received).containsExactly(List.of("L7FEE48S"), List.of("L7FEE48S MY SERIES"));
	}

	@Test
	void theShortWordGuardIsAParameterOfTheView() {
		List<SourceRecord> records = List.of(new SourceRecord("long", null, "ACME", "A5 PRO MAX"));

		assertThat(matcher.selectUnique(product, List.of("A5"), records, view(sameBrand(), false)).status())
				.isEqualTo(ReferenceMatchStatus.MATCHED_BRAND_MODEL);
		assertThat(matcher.selectUnique(product, List.of("A5"), records, view(sameBrand(), true)).status())
				.isEqualTo(ReferenceMatchStatus.NO_MATCH);
	}

	@Test
	void theNarrowingOfTheViewAppliesBeforeTheModelStepAndRejectsWhenNothingIsLeft() {
		SourceRecord kept = new SourceRecord("a-kept", null, "ACME", "AB12345 / CD67890");
		SourceRecord dropped = new SourceRecord("z-dropped", null, "ACME", "AB12345 / EF13579");
		List<SourceRecord> records = List.of(kept, dropped);

		ReferenceMatch<SourceRecord> narrowed = matcher.selectUnique(product, List.of("AB12345"), records,
				view((p, candidates, models) -> candidates.stream().filter(c -> !c.id().equals("z-dropped")).toList(),
						(tied, models) -> false));
		ReferenceMatch<SourceRecord> emptied = matcher.selectUnique(product, List.of("AB12345"), records,
				view((p, candidates, models) -> List.of(), (tied, models) -> false));

		assertThat(narrowed.status()).isEqualTo(ReferenceMatchStatus.MATCHED_BRAND_MODEL);
		assertThat(narrowed.candidate()).isEqualTo(kept);
		assertThat(emptied.status()).isEqualTo(ReferenceMatchStatus.NO_MATCH);
	}

	@Test
	void anUnresolvedTieIsAmbiguousInsteadOfBrokenByThePreference() {
		List<SourceRecord> records = List.of(new SourceRecord("x", null, "ACME", "AB12345 / CD67890"),
				new SourceRecord("y", null, "ACME", "AB12345 / EF13579"));

		ReferenceMatch<SourceRecord> broken = matcher.selectUnique(product, List.of("AB12345"), records,
				view((p, candidates, models) -> candidates, (tied, models) -> false));
		ReferenceMatch<SourceRecord> unresolved = matcher.selectUnique(product, List.of("AB12345"), records,
				view((p, candidates, models) -> candidates, (tied, models) -> tied.size() > 1));

		assertThat(broken.status()).isEqualTo(ReferenceMatchStatus.MATCHED_BRAND_MODEL);
		assertThat(unresolved.status()).isEqualTo(ReferenceMatchStatus.AMBIGUOUS);
		assertThat(unresolved.candidate()).isNull();
	}

	@Test
	void modelEvidenceScoresEqualContainedAndContainingModels() {
		assertThat(ReferenceMatcher.modelEvidenceScore("WAN 280", List.of("wan-280"), true)).isEqualTo(3);
		assertThat(ReferenceMatcher.modelEvidenceScore("WAN 280", List.of("WAN 280 FR"), true)).isEqualTo(2);
		assertThat(ReferenceMatcher.modelEvidenceScore("WAN 280 FR", List.of("WAN 280"), false)).isEqualTo(1);
		assertThat(ReferenceMatcher.modelEvidenceScore("WAN 280", List.of("XWE 81483"), true)).isZero();
	}

	private static BrandCompatibility<SourceRecord> sameBrand() {
		return (brand, candidate, models) -> brand == null || brand.equalsIgnoreCase(candidate.brand());
	}

	private static CandidateView<SourceRecord> view(BrandCompatibility<SourceRecord> compatibleBrand,
			boolean shortWordEvidenceGuard) {
		return new CandidateView<>("TEST", SourceRecord::id,
				candidate -> candidate.gtin() == null ? List.of() : List.of(candidate.gtin()), SourceRecord::model,
				(candidates, brand) -> candidates, compatibleBrand, Comparator.comparing(SourceRecord::id),
				shortWordEvidenceGuard);
	}

	private static CandidateView<SourceRecord> view(ReferenceMatcher.CandidateNarrowing<SourceRecord> narrowing,
			BiPredicate<List<SourceRecord>, List<String>> unresolvedTie) {
		return new CandidateView<>("TEST", SourceRecord::id, candidate -> List.of(), SourceRecord::model,
				(candidates, brand) -> candidates, sameBrand(), Comparator.comparing(SourceRecord::id), true,
				narrowing, unresolvedTie);
	}
}
