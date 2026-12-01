package org.open4goods.api.services.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.api.services.reference.ReferenceMatcher.BrandCompatibility;
import org.open4goods.api.services.reference.ReferenceMatcher.CandidateView;
import org.open4goods.api.services.reference.ReferenceMatcher.VerticalCatalogue;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.product.Product;

/**
 * {@link ReferenceMatcher#matchGtin}, {@link ReferenceMatcher#matchBrandModel}, and
 * {@link ReferenceMatcher#selectUnique} on a record type other than EPREL. The EPREL behaviour is held by
 * {@code EprelCompletionServiceTest} and {@code EprelMatchingRegressionTest}.
 */
class ReferenceMatcherTest {

	private static final String TV = "tv";

	private static final String WASHING_MACHINES = "washing-machines";

	/** Resolution of the tests: "LG ELECTRONICS" is a synonym of "LG", other brands are kept. */
	private static final UnaryOperator<String> BRANDS = brand -> "LG ELECTRONICS".equalsIgnoreCase(brand) ? "LG"
			: brand.toUpperCase();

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

	@Test
	void gtinMatchAttachesTheProductCarryingAGtinOfTheRecord() {
		Product washer = catalogueProduct(4006381333931L, WASHING_MACHINES, "MIELE", "WWD120");

		ReferenceMatch<Product> match = matcher.matchGtin(gtinRequest(Set.of("04006381333931"), WASHING_MACHINES),
				washer);

		assertThat(match.status()).isEqualTo(ReferenceMatchStatus.MATCHED_GTIN);
		assertThat(match.candidate()).isSameAs(washer);
	}

	/** 8698902064415: a Finlux washing machine at ENERGY STAR, a Daewoo TV in the catalogue. */
	@Test
	void gtinMatchIsRejectedWhenTheSourceCategoryContradictsTheVertical() {
		Product daewooTv = catalogueProduct(8698902064415L, TV, "DAEWOO", "D43DM54UANS");

		ReferenceMatch<Product> match = matcher.matchGtin(gtinRequest(Set.of("8698902064415"), WASHING_MACHINES),
				daewooTv);

		assertThat(match.status()).isEqualTo(ReferenceMatchStatus.CATEGORY_CONFLICT);
		assertThat(match.isMatched()).isFalse();
		assertThat(match.candidate()).isSameAs(daewooTv);
	}

	/** A recall or a label has no vertical: the GTIN alone attaches it, without category check. */
	@Test
	void gtinMatchOutsideTheVerticalsSkipsTheCategoryCheck() {
		Product daewooTv = catalogueProduct(8698902064415L, TV, "DAEWOO", "D43DM54UANS");

		ReferenceMatch<Product> match = matcher.matchGtin(gtinRequest(Set.of("8698902064415"), null), daewooTv);

		assertThat(match.status()).isEqualTo(ReferenceMatchStatus.MATCHED_GTIN);
	}

	@Test
	void gtinMatchRejectsAProductWithoutAGtinOfTheRecord() {
		Product washer = catalogueProduct(4006381333931L, WASHING_MACHINES, "MIELE", "WWD120");

		assertThat(matcher.matchGtin(gtinRequest(Set.of("4006381333948"), WASHING_MACHINES), washer).status())
				.isEqualTo(ReferenceMatchStatus.NO_MATCH);
		assertThat(matcher.matchGtin(gtinRequest(Set.of("4006381333931"), WASHING_MACHINES), null).status())
				.isEqualTo(ReferenceMatchStatus.NO_MATCH);
	}

	@Test
	void brandModelMatchAttachesTheOnlyProductNamingTheModel() {
		Product qe55 = catalogueProduct(8806094938001L, TV, "SAMSUNG", "QE55Q80C");
		VerticalCatalogue catalogue = matcher.catalogue(TV,
				List.of(qe55, catalogueProduct(8806094938002L, TV, "SAMSUNG", "QE65Q80C"),
						catalogueProduct(8806084000003L, TV, "LG", "OLED55C3")),
				BRANDS);

		ReferenceMatch<Product> match = matcher.matchBrandModel(brandModelRequest("Samsung", Set.of("QE55Q80C"), TV),
				catalogue);

		assertThat(match.status()).isEqualTo(ReferenceMatchStatus.MATCHED_BRAND_MODEL);
		assertThat(match.candidate()).isSameAs(qe55);
	}

	/** The resolver of the catalogue applies to both brands: either side can carry the synonym. */
	@Test
	void brandModelMatchResolvesTheBrandOfBothSides() {
		Product oled = catalogueProduct(8806084000003L, TV, "LG", "OLED55C3");
		Product nano = catalogueProduct(8806084000010L, TV, "LG Electronics", "55NANO766QA");
		VerticalCatalogue catalogue = matcher.catalogue(TV, List.of(oled, nano), BRANDS);

		assertThat(matcher.matchBrandModel(brandModelRequest("LG Electronics", Set.of("OLED55C3"), TV), catalogue)
				.candidate()).isSameAs(oled);
		assertThat(matcher.matchBrandModel(brandModelRequest("lg", Set.of("55NANO766QA"), TV), catalogue).candidate())
				.isSameAs(nano);
	}

	@Test
	void theBrandResolverIsTheAggregationResolutionWithTheVerticalAliases() {
		BrandService brandService = mock(BrandService.class);
		Map<String, String> aliases = Map.of("LG ELEC", "LG");
		when(brandService.resolve("LG Elec", aliases)).thenReturn(new Brand("LG"));

		assertThat(ReferenceMatcher.brandResolver(brandService, aliases).apply("LG Elec")).isEqualTo("LG");
	}

	@Test
	void brandModelMatchIsRejectedWhenSeveralProductsCarryTheModel() {
		VerticalCatalogue catalogue = matcher.catalogue(TV,
				List.of(catalogueProduct(8806094938001L, TV, "SAMSUNG", "QE55Q80C"),
						catalogueProduct(8806094938018L, TV, "SAMSUNG", "QE55Q80C")),
				BRANDS);

		ReferenceMatch<Product> match = matcher.matchBrandModel(brandModelRequest("Samsung", Set.of("QE55Q80C"), TV),
				catalogue);

		assertThat(match.status()).isEqualTo(ReferenceMatchStatus.AMBIGUOUS);
		assertThat(match.candidate()).isNull();
	}

	@Test
	void brandModelMatchRejectsSiblingVariantsNamedEqually() {
		VerticalCatalogue catalogue = matcher.catalogue(WASHING_MACHINES,
				List.of(catalogueProduct(4242005000280L, WASHING_MACHINES, "BOSCH", "WAN 280"),
						catalogueProduct(4242005000281L, WASHING_MACHINES, "BOSCH", "WAN 281")),
				BRANDS);

		assertThat(matcher.matchBrandModel(brandModelRequest("Bosch", Set.of("WAN 28"), WASHING_MACHINES), catalogue)
				.status()).isEqualTo(ReferenceMatchStatus.NO_MATCH);
		assertThat(matcher.matchBrandModel(brandModelRequest("Bosch", Set.of("WAN 280", "WAN 281"),
				WASHING_MACHINES), catalogue).status()).isEqualTo(ReferenceMatchStatus.AMBIGUOUS);
		assertThat(matcher.matchBrandModel(brandModelRequest("Bosch", Set.of("WAN 281"), WASHING_MACHINES), catalogue)
				.status()).isEqualTo(ReferenceMatchStatus.MATCHED_BRAND_MODEL);
	}

	@Test
	void brandModelMatchRequiresTheBrand() {
		Product borrowedBrand = catalogueProduct(8806094938032L, TV, "SAMSUNG", "QE75Q80C");
		borrowedBrand.getAkaBrands().put("eprel", "SAMSUNG");
		VerticalCatalogue catalogue = matcher.catalogue(TV,
				List.of(catalogueProduct(8806094938001L, TV, "SAMSUNG", "QE55Q80C"), borrowedBrand), BRANDS);

		assertThat(matcher.matchBrandModel(brandModelRequest("Hisense", Set.of("QE55Q80C"), TV), catalogue).status())
				.isEqualTo(ReferenceMatchStatus.NO_MATCH);
		assertThat(matcher.matchBrandModel(brandModelRequest(null, Set.of("QE55Q80C"), TV), catalogue).status())
				.isEqualTo(ReferenceMatchStatus.NO_MATCH);
		assertThat(matcher.matchBrandModel(brandModelRequest("Samsung", Set.of("QE75Q80C"), TV), catalogue).status())
				.isEqualTo(ReferenceMatchStatus.NO_MATCH);
	}

	/** Outside a vertical, or in another one, brand and model attach nothing: GTIN only. */
	@Test
	void brandModelMatchIsLimitedToTheVerticalOfTheRecord() {
		List<Product> products = List.of(catalogueProduct(8806094938001L, TV, "SAMSUNG", "QE55Q80C"),
				catalogueProduct(8806094938025L, WASHING_MACHINES, "SAMSUNG", "WW90T534DAW"));
		VerticalCatalogue tvCatalogue = matcher.catalogue(TV, products, BRANDS);

		assertThat(matcher.matchBrandModel(brandModelRequest("Samsung", Set.of("QE55Q80C"), null), tvCatalogue)
				.status()).isEqualTo(ReferenceMatchStatus.NO_MATCH);
		assertThat(matcher.matchBrandModel(brandModelRequest("Samsung", Set.of("QE55Q80C"), WASHING_MACHINES),
				tvCatalogue).status()).isEqualTo(ReferenceMatchStatus.NO_MATCH);
		assertThat(matcher.matchBrandModel(brandModelRequest("Samsung", Set.of("WW90T534DAW"), TV), tvCatalogue)
				.status()).isEqualTo(ReferenceMatchStatus.NO_MATCH);
	}

	private static ReferenceMatchRequest gtinRequest(Set<String> gtins, String vertical) {
		return new ReferenceMatchRequest(gtins, null, Set.of(), vertical);
	}

	private static ReferenceMatchRequest brandModelRequest(String brand, Set<String> models, String vertical) {
		return new ReferenceMatchRequest(Set.of(), brand, models, vertical);
	}

	private static Product catalogueProduct(long gtin, String vertical, String brand, String model) {
		Product catalogueProduct = new Product(gtin);
		catalogueProduct.setVertical(vertical);
		catalogueProduct.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, brand);
		catalogueProduct.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, model);
		return catalogueProduct;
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
