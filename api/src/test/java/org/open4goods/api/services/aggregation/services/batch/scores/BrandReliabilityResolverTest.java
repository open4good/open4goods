package org.open4goods.api.services.aggregation.services.batch.scores;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.api.services.aggregation.services.batch.scores.BrandReliabilityResolver.BrandReliability;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.product.Product;
import org.open4goods.services.serialisation.service.SerialisationService;

/**
 * GOU-4405: the {@code BRAND_RELIABILITY} value of a product, read from a real brand referential (study GOU-3874,
 * sections 3 to 5).
 */
class BrandReliabilityResolverTest {

	private static final LocalDate TODAY = LocalDate.parse("2026-12-18");

	/** Own brand of the distributor, excluded through its synonym. */
	private static final Set<String> EXCLUDED = Set.of("House Brand Darty");

	private static final String REFERENTIAL = """
			{ "version": 3,
			  "serviceBarometerEditions": [
			    { "edition": "2026", "publishedAt": "2026-10-08", "publisherBrands": ["PROLINE"],
			      "families": [
			        { "family": "lave-vaisselle", "verticalIds": ["dishwasher"] },
			        { "family": "lave-linge-hublot", "verticalIds": ["washing-machine"],
			          "routing": { "attribute": "LOADING_TYPE", "values": ["FRONT"] } },
			        { "family": "lave-linge-top", "verticalIds": ["washing-machine"],
			          "routing": { "attribute": "LOADING_TYPE", "values": ["TOP"] } },
			        { "family": "tv-led", "verticalIds": ["tv"] },
			        { "family": "tv-oled", "verticalIds": ["tv"] },
			        { "family": "sechant-top", "verticalIds": ["washer-dryer"],
			          "routing": { "attribute": "LOADING_TYPE", "values": ["TOP"] } },
			        { "family": "sechant-hublot", "verticalIds": ["washer-dryer"] },
			        { "family": "sechant-compact", "verticalIds": ["washer-dryer"] },
			        { "family": "overlap-front", "verticalIds": ["overlap"],
			          "routing": { "attribute": "LOADING_TYPE", "values": ["FRONT"] } },
			        { "family": "overlap-any", "verticalIds": ["overlap"],
			          "routing": { "attribute": "LOADING_TYPE", "values": ["FRONT", "TOP"] } } ] },
			    { "edition": "2025", "publishedAt": "2025-10-09",
			      "families": [ { "family": "lave-vaisselle", "verticalIds": ["dishwasher"] } ] }
			  ],
			  "brands": [
			    { "canonicalName": "ACME", "synonyms": ["Acme Appliances"],
			      "serviceBarometer": [
			        { "edition": "2026", "family": "lave-vaisselle", "reliability": 160, "repairability": 120,
			          "durability": 140, "url": "https://example.org/acme-lv", "retrievedAt": "2026-12-16" },
			        { "edition": "2026", "family": "lave-linge-hublot", "reliability": 140, "url": "https://example.org/h" },
			        { "edition": "2026", "family": "lave-linge-top", "reliability": 110, "url": "https://example.org/t" },
			        { "edition": "2026", "family": "tv-led", "reliability": 150, "url": "https://example.org/led" },
			        { "edition": "2026", "family": "tv-oled", "reliability": 150, "url": "https://example.org/oled" },
			        { "edition": "2026", "family": "sechant-top", "reliability": 105, "url": "https://example.org/st" },
			        { "edition": "2026", "family": "sechant-hublot", "reliability": 135, "url": "https://example.org/sh" },
			        { "edition": "2026", "family": "sechant-compact", "reliability": 145, "url": "https://example.org/sc" },
			        { "edition": "2026", "family": "overlap-front", "reliability": 100, "url": "https://example.org/of" },
			        { "edition": "2026", "family": "overlap-any", "reliability": 115, "url": "https://example.org/oa" },
			        { "edition": "2025", "family": "lave-vaisselle", "reliability": 90, "url": "https://example.org/25" } ] },
			    { "canonicalName": "NOTELESS",
			      "serviceBarometer": [ { "edition": "2026", "family": "lave-vaisselle", "repairability": 130,
			                              "durability": 140, "url": "https://example.org/noteless" } ] },
			    { "canonicalName": "OLDONLY",
			      "serviceBarometer": [ { "edition": "2025", "family": "lave-vaisselle", "reliability": 170,
			                              "url": "https://example.org/oldonly" } ] },
			    { "canonicalName": "TWICE",
			      "serviceBarometer": [
			        { "edition": "2026", "family": "lave-vaisselle", "reliability": 120, "url": "https://example.org/a" },
			        { "edition": "2026", "family": "lave-vaisselle", "reliability": 125, "url": "https://example.org/b" } ] },
			    { "canonicalName": "PROLINE", "synonyms": ["Proline Darty"],
			      "serviceBarometer": [ { "edition": "2026", "family": "lave-vaisselle", "reliability": 185,
			                              "url": "https://example.org/proline" } ] },
			    { "canonicalName": "HOUSEBRAND", "synonyms": ["House Brand Darty"],
			      "serviceBarometer": [ { "edition": "2026", "family": "lave-vaisselle", "reliability": 175,
			                              "url": "https://example.org/housebrand" } ] }
			  ] }
			""";

	private final BrandService brandService;

	BrandReliabilityResolverTest() throws Exception {
		brandService = new BrandService(null, new SerialisationService(), () -> REFERENTIAL, id -> "{}");
	}

	@Test
	void theOnlyFamilyOfTheVerticalGivesTheReliabilityNoteWithItsSource() {
		BrandReliability reliability = resolve(TODAY, product("acme", null), "dishwasher");

		assertThat(reliability.outcome()).isEqualTo(BrandReliability.VALUED);
		assertThat(reliability.value()).as("reliability, not repairability nor durability").isEqualTo(160.0);
		assertThat(reliability.edition().getEdition()).isEqualTo("2026");
		assertThat(reliability.family().getFamily()).isEqualTo("lave-vaisselle");
		assertThat(reliability.rating().getUrl()).isEqualTo("https://example.org/acme-lv");
	}

	@Test
	void routingPicksOneFamilyAmongSeveral() {
		BrandReliability front = resolve(TODAY, product("ACME", "FRONT"), "washing-machine");
		BrandReliability top = resolve(TODAY, product("ACME", " top "), "washing-machine");

		assertThat(front.value()).isEqualTo(140.0);
		assertThat(top.value()).as("value compared ignoring case and spaces").isEqualTo(110.0);
		assertThat(top.family().getFamily()).isEqualTo("lave-linge-top");
	}

	@Test
	void severalFamiliesGiveNoValueWhenTheRoutingDoesNotPickOne() {
		assertNone(resolve(TODAY, product("ACME", null), "washing-machine"), "no family");
		assertNone(resolve(TODAY, product("ACME", "SEMI"), "washing-machine"), "no family");
		// Two families without routing: never their average, even with the same note
		assertNone(resolve(TODAY, product("ACME", null), "tv"), "no family");
		assertNone(resolve(TODAY, product("ACME", null), "oven"), "no family");
	}

	@Test
	void familiesWithoutRoutingDoNotBlockTheRoutedFamilyOfTheirVertical() {
		// GOU-4428: three families, only one routed, as washing-machine, refrigerator and oven in the referential
		BrandReliability top = resolve(TODAY, product("ACME", "top"), "washer-dryer");
		assertThat(top.outcome()).isEqualTo(BrandReliability.VALUED);
		assertThat(top.value()).isEqualTo(105.0);
		assertThat(top.family().getFamily()).isEqualTo("sechant-top");

		// A family without routing receives no product, even when the brand has a note for it
		assertNone(resolve(TODAY, product("ACME", "FRONT"), "washer-dryer"), "no family");
		assertNone(resolve(TODAY, product("ACME", null), "washer-dryer"), "no family");
	}

	@Test
	void theOnlyFamilyWithoutRoutingStillCoversTheWholeVertical() {
		assertThat(resolve(TODAY, product("ACME", "TOP"), "dishwasher").value()).isEqualTo(160.0);
		assertThat(resolve(TODAY, product("ACME", null), "dishwasher").family().getFamily()).isEqualTo("lave-vaisselle");
	}

	@Test
	void aValueRoutedToTwoFamiliesGivesNoValue() {
		assertNone(resolve(TODAY, product("ACME", "FRONT"), "overlap"), "no family");
		assertThat(resolve(TODAY, product("ACME", "TOP"), "overlap").family().getFamily()).isEqualTo("overlap-any");
	}

	@Test
	void publisherAndOwnBrandsOfFnacDartyGetNoValue() {
		assertNone(resolve(TODAY, product("PROLINE", null), "dishwasher"), "excluded brand");
		assertNone(resolve(TODAY, product("proline darty", null), "dishwasher"), "excluded brand");
		assertNone(resolve(TODAY, product("HOUSEBRAND", null), "dishwasher"), "excluded brand");

		BrandReliability withoutTheList = new BrandReliabilityResolver(brandService, List.of(), TODAY)
				.resolve(product("HOUSEBRAND", null), "dishwasher");
		assertThat(withoutTheList.value()).isEqualTo(175.0);
	}

	@Test
	void brandWrittenAsASynonymIsResolved() {
		assertThat(resolve(TODAY, product("Acme Appliances", null), "dishwasher").value()).isEqualTo(160.0);
	}

	@Test
	void unknownBrandOrMissingNoteGivesNoValueNeverZero() {
		assertNone(resolve(TODAY, product("NOT A REFERENTIAL BRAND", null), "dishwasher"), "unknown brand");
		assertNone(resolve(TODAY, product(null, null), "dishwasher"), "unknown brand");
		// Repairability and durability never stand in for a missing reliability
		assertNone(resolve(TODAY, product("NOTELESS", null), "dishwasher"), "no note");
		assertNone(resolve(TODAY, product("TWICE", null), "dishwasher"), "conflicting notes");
	}

	@Test
	void anEditionHoldsUntilTheNextOneAndTwentyFourMonthsAtMost() {
		assertThat(resolve(LocalDate.parse("2028-10-08"), product("ACME", null), "dishwasher").value())
				.isEqualTo(160.0);
		assertNone(resolve(LocalDate.parse("2028-10-09"), product("ACME", null), "dishwasher"), "no edition in force");
		// Note of 2025 only, while the 2026 edition is in force
		assertNone(resolve(TODAY, product("OLDONLY", null), "dishwasher"), "no note");

		LocalDate beforeTheNextEdition = LocalDate.parse("2026-10-07");
		BrandReliability acme = resolve(beforeTheNextEdition, product("ACME", null), "dishwasher");
		assertThat(acme.value()).isEqualTo(90.0);
		assertThat(acme.edition().getEdition()).isEqualTo("2025");
		assertThat(resolve(beforeTheNextEdition, product("OLDONLY", null), "dishwasher").value()).isEqualTo(170.0);
	}

	private BrandReliability resolve(LocalDate today, Product product, String verticalId) {
		return new BrandReliabilityResolver(brandService, EXCLUDED, today).resolve(product, verticalId);
	}

	private static void assertNone(BrandReliability reliability, String reason) {
		assertThat(reliability.outcome()).isEqualTo(reason);
		assertThat(reliability.value()).isNull();
		assertThat(reliability.rating()).isNull();
	}

	private static Product product(String brand, String loadingType) {
		Product product = new Product(1L);
		if (brand != null) {
			product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, brand);
		}
		if (loadingType != null) {
			product.getAttributes().getIndexed().put("LOADING_TYPE", new IndexedAttribute("LOADING_TYPE", loadingType));
		}
		return product;
	}
}
