package org.open4goods.model.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.MasterCanonicalConfig;
import org.open4goods.model.vertical.VerticalConfig;

/**
 * Unit tests for {@link ProductDuplicateGroups}: group key normalisation, every tie-break of the master page, the
 * two-batch stability rule and the index rule combined with D2 (GOU-2733).
 */
class ProductDuplicateGroupsTest {

	private static final long NOW = 1_795_000_000_000L;
	private static final Duration MAX_AGE = Duration.ofDays(2);
	private static final long FRESH = NOW - Duration.ofHours(3).toMillis();

	// Normalisation

	@Test
	void brandKeepsUpperCaseLettersAndDigitsOnly() {
		assertThat(ProductDuplicateGroups.normaliseBrand("Valberg", null)).isEqualTo("VALBERG");
		assertThat(ProductDuplicateGroups.normaliseBrand(" Smeg-Électro  2 ", null)).isEqualTo("SMEGELECTRO2");
		assertThat(ProductDuplicateGroups.normaliseBrand(null, null)).isEmpty();
		assertThat(ProductDuplicateGroups.normaliseBrand("  ", null)).isEmpty();
	}

	@Test
	void brandAliasesOfTheGroupMergeTheSpellingsOfTheSameBrand() {
		assertThat(ProductDuplicateGroups.normaliseBrand("HOTPOINT/ARISTON", null)).isEqualTo("HOTPOINT");
		assertThat(ProductDuplicateGroups.normaliseBrand("Hotpoint", null)).isEqualTo("HOTPOINT");
		assertThat(ProductDuplicateGroups.normaliseBrand("MIELE & CIE KG", null)).isEqualTo("MIELE");
		assertThat(ProductDuplicateGroups.normaliseBrand("Medion AG", null)).isEqualTo("MEDION");
	}

	@Test
	void verticalBrandAliasesApplyBeforeTheNormalisation() {
		Map<String, String> aliases = Map.of("LG ELECTRONICS INC.", "LG");

		assertThat(ProductDuplicateGroups.normaliseBrand("lg electronics inc.", aliases)).isEqualTo("LG");
		assertThat(ProductDuplicateGroups.normaliseBrand("LG", aliases)).isEqualTo("LG");
	}

	@Test
	void baseModelIsCutAtTheFirstDistributorOrRegionalSuffix() {
		assertThat(ProductDuplicateGroups.baseModel("BTWHS 6261 FR/EF")).isEqualTo("BTWHS6261FR");
		assertThat(ProductDuplicateGroups.baseModel("NV7B41307AK.AEU")).isEqualTo("NV7B41307AK");
		assertThat(ProductDuplicateGroups.baseModel("SM-S931B/DS")).isEqualTo("SMS931B");
		assertThat(ProductDuplicateGroups.baseModel("97537014S40BXAD929C#1")).isEqualTo("97537014S40BXAD929C");
		assertThat(ProductDuplicateGroups.baseModel("wm-14n2")).isEqualTo("WM14N2");
		assertThat(ProductDuplicateGroups.baseModel(null)).isEmpty();
	}

	@Test
	void groupKeyNeedsABrandAndAModel() {
		VerticalConfig vertical = vertical("washing-machine", true);

		assertThat(ProductDuplicateGroups.groupKey(page(1L, "Indesit", "BTWHS 6261 FR/EF"), vertical))
				.isEqualTo("washing-machine|INDESIT|BTWHS6261FR");
		assertThat(ProductDuplicateGroups.groupKey(page(1L, null, "BTWHS 6261"), vertical)).isNull();
		assertThat(ProductDuplicateGroups.groupKey(page(1L, "Indesit", null), vertical)).isNull();
	}

	@Test
	void shortOrNumericEprelModelNeverGroupsWithoutBrand() {
		// GOU-4248: a model taken as is from the EPREL record (G6, Cecotec 02428) groups only with its brand
		VerticalConfig vertical = vertical("washing-machine", true);

		assertThat(ProductDuplicateGroups.groupKey(page(1L, null, "02428"), vertical)).isNull();
		assertThat(ProductDuplicateGroups.groupKey(page(1L, null, "G6"), vertical)).isNull();
		assertThat(ProductDuplicateGroups.groupKey(page(1L, "Cecotec", "02428"), vertical))
				.isEqualTo("washing-machine|CECOTEC|02428");
		assertThat(ProductDuplicateGroups.groupKey(page(1L, "Cecotec", "02428"), vertical))
				.isNotEqualTo(ProductDuplicateGroups.groupKey(page(2L, "Beko", "02428"), vertical));
	}

	@Test
	void akaModelsNeverExtendAGroup() {
		VerticalConfig vertical = vertical("washing-machine", true);
		Product a = offered(page(3_000_000_000_001L, "Candy", "CELV1044"), 1);
		Product b = offered(page(3_000_000_000_002L, "Candy", "CELV1244"), 1);
		b.getAkaModels().add("CELV1044");

		ProductDuplicateGroups.Report report = ProductDuplicateGroups.assign(List.of(a, b), vertical, NOW, MAX_AGE);

		assertThat(report.groups()).isZero();
		assertThat(a.getDuplicateGroup()).isNull();
		assertThat(b.getDuplicateGroup()).isNull();
	}

	// Master page tie-breaks

	@Test
	void theMostActiveOffersWin() {
		Product few = offered(page(4_000_000_000_001L, "Valberg", "975370"), 1);
		Product many = offered(page(4_000_000_000_009L, "Valberg", "975370"), 3);

		assertThat(winner(few, many)).isSameAs(many);
	}

	@Test
	void staleOffersAreNotCounted() {
		Product stale = offered(page(4_000_000_000_001L, "Valberg", "975370"), 1);
		stale.getPrice().getOffers().add(offer("stale-1", NOW - Duration.ofDays(5).toMillis()));
		stale.getPrice().getOffers().add(offer("stale-2", NOW - Duration.ofDays(5).toMillis()));
		Product fresh = offered(page(4_000_000_000_009L, "Valberg", "975370"), 2);

		assertThat(winner(stale, fresh)).isSameAs(fresh);
	}

	@Test
	void theOffersOfAnotherMarketNeitherCountNorMakeAPageEligible() {
		Product austrian = page(8_000_000_000_001L, "Valberg", "975370");
		for (int i = 0; i < 3; i++) {
			AggregatedPrice offer = offer("shop-at-" + i, FRESH);
			offer.setPrice(400.0 + i);
			offer.setMarket(Market.AT);
			austrian.getPrice().addOffer(offer);
		}
		austrian.setOffersCount(0);
		Product french = offered(page(8_000_000_000_009L, "Valberg", "975370"), 1);

		assertThat(winner(austrian, french)).isSameAs(french);
		ProductDuplicateGroups.assign(List.of(austrian, french), vertical("dishwasher", true), NOW, MAX_AGE);
		assertThat(austrian.getDuplicateGroup().getMasterId()).isEqualTo(french.getId());

		french.getPrice().getOffers().clear();
		french.setOffersCount(0);
		ProductDuplicateGroups.assign(List.of(austrian, french), vertical("dishwasher", true), NOW, MAX_AGE);
		assertThat(austrian.getDuplicateGroup().getMasterId()).as("no page eligible on the French offers").isNull();
	}

	@Test
	void onEqualOffersAScoreOfTheCurrentMethodologyBeatsAnotherOne() {
		Product v1 = scored(offered(page(4_000_000_000_001L, "Valberg", "975370"), 1), 1, 19.0);
		Product v2 = scored(offered(page(4_000_000_000_009L, "Valberg", "975370"), 1), 2, 8.0);

		assertThat(winner(v1, v2)).isSameAs(v2);
	}

	@Test
	void onTheSameMethodologyTheHighestScoreWins() {
		Product low = scored(offered(page(4_000_000_000_001L, "Valberg", "975370"), 1), 2, 9.0);
		Product high = scored(offered(page(4_000_000_000_009L, "Valberg", "975370"), 1), 2, 12.5);
		Product none = offered(page(4_000_000_000_000L, "Valberg", "975370"), 1);

		assertThat(winner(low, high, none)).isSameAs(high);
	}

	@Test
	void thenAManufacturerGtinBeatsADistributorOne() {
		Product distributor = offered(page(3_701_693_518_557L, "Indesit", "BTWHS 6261"), 1);
		Product manufacturer = offered(page(8_050_147_000_000L, "Indesit", "BTWHS 6261"), 1);

		assertThat(winner(distributor, manufacturer)).isSameAs(manufacturer);
	}

	@Test
	void gtinPrefix3660IsAManufacturerOne() {
		assertThat(ProductDuplicateGroups.isManufacturerGtin(3_660_000_000_001L)).isTrue();
		assertThat(ProductDuplicateGroups.isManufacturerGtin(3_666_749_000_000L)).isFalse();
		assertThat(ProductDuplicateGroups.isManufacturerGtin(3_701_693_000_000L)).isFalse();
		assertThat(ProductDuplicateGroups.isManufacturerGtin(8_806_094_000_000L)).isTrue();
		assertThat(ProductDuplicateGroups.isManufacturerGtin(36_000_000_000L)).isTrue();

		Product french = offered(page(3_660_000_000_009L, "Brandt", "BWF8"), 1);
		Product distributor = offered(page(3_700_000_000_001L, "Brandt", "BWF8"), 1);
		assertThat(winner(french, distributor)).isSameAs(french);
	}

	@Test
	void thenASlugWithTheModelBeatsAGenericSlug() {
		Product generic = offered(page(8_000_000_000_001L, "Indesit", "BTWHS 6261 FR/EF"), 1);
		generic.getNames().getUrl().put("fr", "8000000000001-machine-a-laver-indesit");
		Product named = offered(page(8_000_000_000_009L, "Indesit", "BTWHS 6261 FR"), 1);
		named.getNames().getUrl().put("fr", "8000000000009-machine-a-laver-indesit-btwhs-6261-fr");

		assertThat(winner(generic, named)).isSameAs(named);
	}

	@Test
	void theGtinOfTheSlugDoesNotCountAsTheModel() {
		Product numeric = page(9_753_700_000_001L, "Valberg", "975370");
		numeric.getNames().getUrl().put("fr", "9753700000001-lave-vaisselle-valberg");

		assertThat(ProductDuplicateGroups.slugHasModel(numeric, "975370")).isFalse();
	}

	@Test
	void finallyTheSmallestGtinWins() {
		Product big = offered(page(8_000_000_000_009L, "Valberg", "975370"), 1);
		Product small = offered(page(8_000_000_000_001L, "Valberg", "975370"), 1);

		assertThat(winner(big, small)).isSameAs(small);
	}

	@Test
	void theMasterIsChosenAmongIndexablePagesOnly() {
		VerticalConfig vertical = vertical("dishwasher", true);
		// A V1 score is not shown in a V2 vertical: without offer, the smaller GTIN is not indexable (D2)
		Product notIndexable = scored(page(8_000_000_000_001L, "Valberg", "975370"), 1, 18.0);
		Product indexable = offered(page(8_000_000_000_009L, "Valberg", "975370"), 1);

		ProductDuplicateGroups.assign(List.of(notIndexable, indexable), vertical, NOW, MAX_AGE);

		assertThat(indexable.getDuplicateGroup().getMasterId()).isEqualTo(indexable.getId());
		assertThat(ProductDuplicateGroups.isCanonicalisedDuplicate(notIndexable, vertical, null)).isTrue();
		assertThat(ProductDuplicateGroups.isCanonicalisedDuplicate(indexable, vertical, null)).isFalse();
	}

	// Stored group and stability

	@Test
	void everyMemberStoresTheGroupWithTheMasterSlugAndAllGtins() {
		VerticalConfig vertical = vertical("dishwasher", true);
		Product a = offered(page(8_000_000_000_009L, "Valberg", "975370"), 1);
		Product b = offered(page(8_000_000_000_001L, "Valberg", "975370"), 2);
		b.getNames().getUrl().put("fr", "8000000000001-lave-vaisselle-valberg-975370");
		Product alone = offered(page(8_000_000_000_005L, "Valberg", "966565"), 1);

		ProductDuplicateGroups.Report report = ProductDuplicateGroups.assign(List.of(a, b, alone), vertical, NOW,
				MAX_AGE);

		assertThat(report).isEqualTo(new ProductDuplicateGroups.Report(1, 2, 1, 0, 0, 0));
		assertThat(alone.getDuplicateGroup()).isNull();
		for (Product member : List.of(a, b)) {
			ProductDuplicateGroup group = member.getDuplicateGroup();
			assertThat(group.getKey()).isEqualTo("dishwasher|VALBERG|975370");
			assertThat(group.getVertical()).isEqualTo("dishwasher");
			assertThat(group.getMasterId()).isEqualTo(b.getId());
			assertThat(group.getMasterGtin()).isEqualTo("8000000000001");
			assertThat(group.getMasterUrl()).containsEntry("fr", "8000000000001-lave-vaisselle-valberg-975370");
			assertThat(group.getChallengerId()).isNull();
			assertThat(group.getGtins()).containsExactly("8000000000001", "8000000000009");
		}
		assertThat(a.getDuplicateGroup().isCanonicalised()).isTrue();
		assertThat(b.getDuplicateGroup().isCanonicalised()).isFalse();
	}

	@Test
	void theNonMasterFlagIsWrittenWhateverTheVerticalFlag() {
		// GOU-3326: the product lists read it from the index and apply the flag themselves
		VerticalConfig vertical = vertical("dishwasher", false);
		Product a = offered(page(7_676_716_856_748L, "Zhongshan", "QLK-T18"), 1);
		Product b = offered(page(7_676_716_858_490L, "Zhongshan", "QLK-T18"), 1);

		ProductDuplicateGroups.assign(List.of(a, b), vertical, NOW, MAX_AGE);

		assertThat(a.getDuplicateGroup().getMasterId()).isEqualTo(a.getId());
		assertThat(a.getDuplicateGroup().isCanonicalised()).isFalse();
		assertThat(b.getDuplicateGroup().isCanonicalised()).isTrue();
		assertThat(ProductDuplicateGroups.isCanonicalisedDuplicate(b, vertical, null)).isFalse();
	}

	@Test
	void aGroupWithoutIndexablePageHasNoMasterAndStaysUnderD2() {
		VerticalConfig vertical = vertical("dishwasher", true);
		Product a = page(8_000_000_000_001L, "Valberg", "975370");
		Product b = page(8_000_000_000_009L, "Valberg", "975370");

		ProductDuplicateGroups.Report report = ProductDuplicateGroups.assign(List.of(a, b), vertical, NOW, MAX_AGE);

		assertThat(report.groupsWithoutMaster()).isEqualTo(1);
		assertThat(report.canonicalisedPages()).isZero();
		assertThat(a.getDuplicateGroup().getMasterId()).isNull();
		assertThat(ProductDuplicateGroups.activeGroup(a)).isNull();
		assertThat(ProductDuplicateGroups.isCanonicalisedDuplicate(a, vertical, null)).isFalse();
		assertThat(ProductDuplicateGroups.isCanonicalisedDuplicate(b, vertical, null)).isFalse();
		assertThat(a.getDuplicateGroup().isCanonicalised()).isFalse();
		assertThat(b.getDuplicateGroup().isCanonicalised()).isFalse();
	}

	@Test
	void aNewWinnerBecomesTheMasterOnlyAfterTwoBatchesInARow() {
		VerticalConfig vertical = vertical("dishwasher", true);
		Product a = offered(page(8_000_000_000_001L, "Valberg", "975370"), 2);
		Product b = offered(page(8_000_000_000_009L, "Valberg", "975370"), 1);
		List<Product> group = List.of(a, b);

		ProductDuplicateGroups.assign(group, vertical, NOW, MAX_AGE);
		assertThat(a.getDuplicateGroup().getMasterId()).isEqualTo(a.getId());

		// b now has more offers: first win, a stays the master
		addOffers(b, 2);
		ProductDuplicateGroups.Report first = ProductDuplicateGroups.assign(group, vertical, NOW, MAX_AGE);
		assertThat(first.pendingChallengers()).isEqualTo(1);
		assertThat(first.masterChanges()).isZero();
		assertThat(b.getDuplicateGroup().getMasterId()).isEqualTo(a.getId());
		assertThat(b.getDuplicateGroup().getChallengerId()).isEqualTo(b.getId());

		// second win in a row: b becomes the master
		ProductDuplicateGroups.Report second = ProductDuplicateGroups.assign(group, vertical, NOW, MAX_AGE);
		assertThat(second.masterChanges()).isEqualTo(1);
		assertThat(a.getDuplicateGroup().getMasterId()).isEqualTo(b.getId());
		assertThat(a.getDuplicateGroup().getChallengerId()).isNull();
	}

	@Test
	void aSingleWinDoesNotChangeTheMaster() {
		assertThat(ProductDuplicateGroups.elect(1L, null, 2L, Set.of(1L, 2L)))
				.isEqualTo(new ProductDuplicateGroups.Election(1L, 2L));
		// the master wins again: the challenger is forgotten
		assertThat(ProductDuplicateGroups.elect(1L, 2L, 1L, Set.of(1L, 2L)))
				.isEqualTo(new ProductDuplicateGroups.Election(1L, null));
		// another page wins: it becomes the challenger, counted from one again
		assertThat(ProductDuplicateGroups.elect(1L, 2L, 3L, Set.of(1L, 2L, 3L)))
				.isEqualTo(new ProductDuplicateGroups.Election(1L, 3L));
		assertThat(ProductDuplicateGroups.elect(1L, 2L, 2L, Set.of(1L, 2L)))
				.isEqualTo(new ProductDuplicateGroups.Election(2L, null));
	}

	@Test
	void theMasterChangesAtOnceWhenItIsGoneOrNoLongerIndexable() {
		assertThat(ProductDuplicateGroups.elect(null, null, 2L, Set.of(2L)))
				.isEqualTo(new ProductDuplicateGroups.Election(2L, null));
		assertThat(ProductDuplicateGroups.elect(1L, null, 2L, Set.of(2L)))
				.isEqualTo(new ProductDuplicateGroups.Election(2L, null));
		assertThat(ProductDuplicateGroups.elect(1L, 2L, null, Set.of()))
				.isEqualTo(new ProductDuplicateGroups.Election(null, null));
	}

	// Index rule combined with D2

	@Test
	void aNonMasterPageIsCanonicalisedOnlyInAnEnabledVertical() {
		VerticalConfig enabled = vertical("dishwasher", true);
		VerticalConfig disabled = vertical("dishwasher", false);
		Product master = offered(page(8_000_000_000_001L, "Valberg", "975370"), 2);
		Product other = page(8_000_000_000_009L, "Valberg", "975370");
		ProductDuplicateGroups.assign(List.of(master, other), enabled, NOW, MAX_AGE);

		assertThat(ProductDuplicateGroups.isCanonicalisedDuplicate(other, enabled, null)).isTrue();
		assertThat(ProductDuplicateGroups.isCanonicalisedDuplicate(master, enabled, null)).isFalse();
		assertThat(ProductDuplicateGroups.isCanonicalisedDuplicate(other, disabled, null)).isFalse();
		assertThat(ProductDuplicateGroups.isCanonicalisedDuplicate(other, disabled, Set.of("dishwasher"))).isTrue();
		assertThat(ProductDuplicateGroups.isCanonicalisedDuplicate(other, disabled, Set.of("tv"))).isFalse();
	}

	@Test
	void aPageMovedToAnotherVerticalIgnoresItsStaleGroup() {
		VerticalConfig dishwasher = vertical("dishwasher", true);
		Product master = offered(page(8_000_000_000_001L, "Valberg", "975370"), 2);
		Product other = page(8_000_000_000_009L, "Valberg", "975370");
		ProductDuplicateGroups.assign(List.of(master, other), dishwasher, NOW, MAX_AGE);

		other.setVertical("oven");

		assertThat(ProductDuplicateGroups.activeGroup(other)).isNull();
		assertThat(ProductDuplicateGroups.isCanonicalisedDuplicate(other, vertical("oven", true), null)).isFalse();
	}

	@Test
	void smartphonesAreNeverConcerned() {
		VerticalConfig smartphones = vertical("smartphones", true);
		Product a = offered(page(8_000_000_000_001L, "Apple", "A3090"), 2);
		Product b = offered(page(8_000_000_000_009L, "Apple", "A3090"), 1);
		b.setDuplicateGroup(new ProductDuplicateGroup());

		ProductDuplicateGroups.Report report = ProductDuplicateGroups.assign(List.of(a, b), smartphones, NOW, MAX_AGE);

		assertThat(report).isEqualTo(ProductDuplicateGroups.Report.EMPTY);
		assertThat(a.getDuplicateGroup()).isNull();
		assertThat(b.getDuplicateGroup()).isNull();
		assertThat(ProductDuplicateGroups.isEnabled(smartphones, Set.of("smartphones"))).isFalse();
	}

	@Test
	void theFlagIsOffByDefault() {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId("tv");

		assertThat(vertical.getMasterCanonical().isEnabled()).isFalse();
		assertThat(ProductDuplicateGroups.isEnabled(vertical, null)).isFalse();
		assertThat(ProductDuplicateGroups.isEnabled(null, Set.of("tv"))).isFalse();
	}

	// Helpers

	private static Product winner(Product... pages) {
		VerticalConfig vertical = vertical("dishwasher", true);
		String base = ProductDuplicateGroups.baseModel(pages[0].model());
		return ProductDuplicateGroups.electWinner(List.of(pages), base, vertical, NOW, MAX_AGE);
	}

	private static Product page(long id, String brand, String model) {
		Product product = new Product(id);
		product.setVertical("dishwasher");
		if (brand != null) {
			product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, brand);
		}
		if (model != null) {
			product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, model);
		}
		product.setScores(new HashMap<>());
		return product;
	}

	private static Product offered(Product product, int offers) {
		addOffers(product, offers);
		return product;
	}

	private static void addOffers(Product product, int offers) {
		int existing = product.getPrice().getOffers().size();
		for (int i = 0; i < offers; i++) {
			product.getPrice().getOffers().add(offer("shop-" + (existing + i), FRESH));
		}
		product.setOffersCount(product.getPrice().getOffers().size());
	}

	private static Product scored(Product product, int methodologyVersion, double value) {
		product.getScores().put(Product.ECOSCORE_NAME, new Score(Product.ECOSCORE_NAME, value));
		ImpactScoreMeta meta = new ImpactScoreMeta();
		meta.setMethodologyVersion(methodologyVersion);
		product.setImpactScoreMeta(meta);
		return product;
	}

	private static AggregatedPrice offer(String datasource, long timeStamp) {
		AggregatedPrice offer = new AggregatedPrice();
		offer.setPrice(499.0);
		offer.setDatasourceName(datasource);
		offer.setTimeStamp(timeStamp);
		return offer;
	}

	private static VerticalConfig vertical(String id, boolean enabled) {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId(id);
		ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
		impactScoreConfig.setMethodologyVersionOverride(ImpactScoreConfig.METHODOLOGY_V2);
		vertical.setImpactScoreConfig(impactScoreConfig);
		MasterCanonicalConfig masterCanonical = new MasterCanonicalConfig();
		masterCanonical.setEnabled(enabled);
		vertical.setMasterCanonical(masterCanonical);
		return vertical;
	}
}
