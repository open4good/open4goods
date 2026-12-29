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

		assertThat(report).isEqualTo(new ProductDuplicateGroups.Report(1, 2, 1, 0, 0, 0, 0));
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

	// Pages of a key that are not the product of the group (GOU-5381, titles and prices read in production)

	@Test
	void aBundleLeavesTheGroupOfItsAppliance() {
		Product appliance = sold(8_806_096_116_470L, "LG", "F94N15WHS", 399,
				"Lg - Ll 9 Kg - 1400 Tr/min - Blanc F94n15whs",
				"LL FRONT 9 kg - 1400 tours - Moteur Direct Drive énergie A vapeur to LG - F94N15WHS");
		Product compact = sold(3_497_670_252_209L, "LG", "F94N15WHS", 429,
				"Lg - Lave Linge Compact F94n15whs - 9 Kg - 1400 Tr/Min - Classe A - Moteur Induction");
		// More offers than the appliance: it was the master
		Product pack = offered(sold(3_665_476_719_534L, "LG", "F94N15WHS", 1179,
				"Pack Lave-linge F94N15WHS 9 kg 1400 tr/min + Sèche-linge LG RH8N15WH 8 kg Pompe à Chaleur",
				"PACK LG Lave-linge 9kg 1400trs/min + Sèche-linge 8kg Pompe à Chaleur + Kit de superposition"), 5);
		Product otherPack = sold(3_665_476_919_675L, "LG", "F94N15WHS", 1039,
				"PACK Lave-linge 9kg 1400trs/min Smart Inverter + Sèche-linge 8kg Pompe à Chaleur",
				"Lave linge hublot F94N15WHS 9 kg 1350 tr/min 60 cm");

		ProductDuplicateGroups.Report report = assign("washing-machine", appliance, compact, pack, otherPack);

		assertGrouped(appliance, compact);
		assertAlone(pack, otherPack);
		assertThat(appliance.getDuplicateGroup().getMasterId()).isNotEqualTo(pack.getId());
		assertThat(report.outsiders()).isEqualTo(2);
	}

	@Test
	void aSecondModelCodeAfterTheApplianceIsABundle() {
		Product oven = sold(746_052_588_416L, "KAISER", "EH 6427 ELFAD", 1350,
				"Four encastrable multifonction 66 L pyrolyse blanc EH 6427 ElfAD",
				"Four à encastrer - Kaiser - EH 6427 ElfAD - 73L - Verre ivoire - Pyrolyse");
		Product sameOven = sold(735_654_857_334L, "KAISER", "EH 6427 ELFAD", 1350,
				"Four encastrable 66 L EH 6427 ElfAD. Blanc");
		Product plus = offered(sold(9_507_267_419_923L, "KAISER", "EH 6427 ELFAD", 1837,
				"multifonction 66 L blanc EH 6427 ElfAD",
				"Four encastrable - KAISER - EH 6427 ElfAD+KCT 6715 F - 73L - Pyrolyse - Ivoire"), 4);
		Product et = sold(9_504_848_886_235L, "KAISER", "EH 6427 ELFAD", 2198,
				"Four à encastrer EH 6427 ElfAD et KCT 7797 FI Table de cuisson à induction");
		Product set = sold(746_052_588_607L, "KAISER", "EH 6427 ELFAD", 1828,
				"Four Set EH 6427 ElfAD et KG 6325 ElfEm Retro Pyrolyse");

		assign("oven", oven, sameOven, plus, et, set);

		assertGrouped(oven, sameOven);
		assertAlone(plus, et, set);
	}

	@Test
	void aConnectorWithoutASecondModelIsNotABundle() {
		Product a = sold(4_000_000_000_001L, "BOSCH", "KGN33NLEB", 599,
				"Bosch KGN33NLEB Réfrigérateur combiné avec congélateur 60 cm");
		Product b = sold(4_000_000_000_002L, "BOSCH", "KGN33NLEB", 650,
				"Réfrigérateur KGN33NLEB + livraison", "BOSCH KGN33NLEB froid ventilé et LED, 14 couverts");

		assign("refrigerator", a, b);

		assertGrouped(a, b);
	}

	@Test
	void aPageOfAnotherNatureIsNeverTheMasterOfATv() {
		// The barcode is the one of a CD: its only offer carries the titles of the TV
		Product cd = sold(602_508_412_882L, "PHILIPS", "65PUS8600/12", 15.34,
				"Téléviseur Philips Ambilight 65PUS8600 65 pouces 4K Ultra HD Wifi Gris");
		Product tv = scored(page(8_718_863_046_630L, "PHILIPS", "65PUS8600/12"), 2, 11);
		tv.setOfferNames(Set.of("Television philips 65PUS8600/12 65 pouces 4K QLEDLCD"));
		Product sameTv = sold(8_718_863_046_647L, "PHILIPS", "65PUS8600/12", 799, "Philips 65PUS8600/12");
		Product another = sold(8_806_096_000_001L, "LG", "55UA75006LA", 449, "LG 55UA75006LA");

		assign("tv", cd, tv, sameTv, another);

		assertAlone(cd);
		assertGrouped(tv, sameTv);
	}

	@Test
	void aLowPriceAloneNeverSeparatesAPage() {
		Product isNew = sold(8_806_096_000_010L, "LG", "55UA75006LA", 899, "LG 55UA75006LA");
		Product higher = sold(8_806_096_000_027L, "LG", "65UA75006LA", 999, "LG 65UA75006LA");
		// Same company prefix as a page at a normal price
		Product veryCheap = sold(8_806_096_000_034L, "LG", "55UA75006LA", 49, "LG 55UA75006LA - Reconditionné");
		// Another company, far under the price of the new one but not under a tenth of the usual price
		Product refurbished = sold(3_701_693_515_495L, "LG", "55UA75006LA", 129, "LG 55UA75006LA - Reconditionné");

		assign("tv", isNew, higher, veryCheap, refurbished);

		assertGrouped(isNew, veryCheap, refurbished);
	}

	@Test
	void aFinishCodeSharedByARangeIsNotTheModel() {
		String model = "967847 SBS 532 F X625C";
		Product sbs548 = sold(3_497_670_037_394L, "VALBERG", model, 450, "Refrigerateur Americain Valberg Sbs 548 E X625c");
		Product fourDoors = sold(3_497_670_071_510L, "VALBERG", model, 780, "Refrigerateur 4 Portes Valberg 4d 513 D Wd X625c");
		Product combined = sold(3_497_670_151_861L, "VALBERG", model, 500, "Refrigerateur Combine Valberg Cnf 443 C X625c");
		Product sbs592 = sold(3_497_679_907_377L, "VALBERG", model, 930, "Refrigerateur Americain Valberg Sbs 592 A X625c");

		assign("refrigerator", sbs548, fourDoors, combined, sbs592);
		assertThat(List.of(sbs548, fourDoors, combined, sbs592)).filteredOn(page -> page.getDuplicateGroup() != null)
				.isEmpty();

		// The page that carries the designation of the model stays with its duplicate
		Product sbs532 = sold(3_497_670_000_015L, "VALBERG", model, 600, "Réfrigérateur américain VALBERG SBS 532 F X625C");
		Product sameSbs532 = sold(3_497_670_000_022L, "VALBERG", model, 620, "Valberg SBS532F X625C 532 L");
		assign("refrigerator", sbs548, fourDoors, combined, sbs592, sbs532, sameSbs532);
		assertGrouped(sbs532, sameSbs532);
		assertAlone(sbs548, fourDoors, combined, sbs592);
	}

	@Test
	void aModelReducedToItsFinishCodeOnlyGroupsTheSameDesignation() {
		Product wf714 = sold(3_497_670_000_114L, "VALBERG", "W566C", 330, "Lave linge hublot VALBERG WF 714 A W566C");
		Product sameWf714 = sold(3_497_670_000_121L, "VALBERG", "W566C", 340, "Valberg WF 714 A W566C 7 kg");
		Product wf914 = sold(3_497_670_000_138L, "VALBERG", "W566C", 380, "Lave linge hublot VALBERG WF 914 B W566C");

		assign("washing-machine", wf714, sameWf714, wf914);

		assertGrouped(wf714, sameWf714);
		assertAlone(wf914);
	}

	@Test
	void aCharacteristicBeforeAModelShapedLikeAFinishCodeIsNotAnotherModel() {
		// GOU-5494: "60 cm" and "44dB" were read as two designations of a range whose finish code is STL262D
		Product width = sold(8_017_709_000_018L, "SMEG", "STL262D", 799, "Lave-vaisselle encastrable SMEG 60 cm STL262D");
		Product noise = sold(8_017_709_000_025L, "SMEG", "STL262D", 819, "Lave-vaisselle SMEG 44dB STL262D");
		Product several = sold(8_017_709_000_032L, "SMEG", "STL262D", 829, "SMEG L 60 cm 13 kg 44 dB STL262D",
				"SMEG largeur de 60 cm STL262D");
		Product volume = sold(8_017_709_000_049L, "SMEG", "STL262D", 809, "SMEG 262 L STL262D");
		Product bare = sold(8_017_709_000_056L, "SMEG", "STL262D", 789, "SMEG STL262D");

		assertThat(assign("dishwasher", width, noise, several, volume, bare).outsiders()).isZero();

		assertGrouped(width, noise, several, volume, bare);
	}

	@Test
	void aDesignationThatLooksLikeACharacteristicStillSeparatesTheProductsOfARange() {
		// "2D", "548 E", "513 D" and "443 L" are designations here, next to a real characteristic
		Product twoDoors = sold(3_497_670_000_213L, "VALBERG", "967527 2D 248 F X742C", 330, "Valberg 2D 248 F X742C");
		Product sameTwoDoors = sold(3_497_670_000_220L, "VALBERG", "967527 2D 248 F X742C", 340,
				"Refrigerateur 2 portes VALBERG 2D 248 F X742C 55 cm");
		Product combined = sold(3_497_670_000_237L, "VALBERG", "967527 2D 248 F X742C", 450, "Valberg CNF 443 L X742C");
		assign("refrigerator", twoDoors, sameTwoDoors, combined);
		assertGrouped(twoDoors, sameTwoDoors);
		assertAlone(combined);

		Product sbs532 = sold(3_497_670_000_312L, "VALBERG", "X625C", 600, "Valberg SBS 532 F 90 cm X625C");
		Product sameSbs532 = sold(3_497_670_000_329L, "VALBERG", "X625C", 620, "Valberg 41 dB SBS 532F X625C");
		Product sbs548 = sold(3_497_670_000_336L, "VALBERG", "X625C", 650, "Valberg SBS 548E X625C");
		Product fourDoors = sold(3_497_670_000_343L, "VALBERG", "X625C", 780, "Valberg 4D 513 D X625C");
		Product cnf443 = sold(3_497_670_000_350L, "VALBERG", "X625C", 500, "Valberg CNF 443 L X625C");
		assign("refrigerator", sbs532, sameSbs532, sbs548, fourDoors, cnf443);
		assertGrouped(sbs532, sameSbs532);
		assertAlone(sbs548, fourDoors, cnf443);
	}

	@Test
	void aTvModelThatStartsLikeACharacteristicIsAnotherModel() {
		// GOU-5494: "85P8L", "50V6D" and "32LK500B" were read as a definition, a voltage and a volume
		Product p8k = sold(5_901_292_525_866L, "TCL", "85P8K", 979, "Tcl 85P8K", "TV 4K QLED 85'' (216 cm) 85P8K TCL");
		Product sameP8k = sold(5_901_292_526_269L, "TCL", "85P8K", 1059, "Tcl – Tv Qled 85 Pouces 4k Ultra Hd");
		Product p8l = sold(5_901_292_530_174L, "TCL", "85P8K", 1089, "TCL 85P8L", "TV QLED Smart TV P8L 85P8L 85\" 4K");
		assign("tv", p8k, sameP8k, p8l);
		assertGrouped(p8k, sameP8k);
		assertAlone(p8l);

		Product c805 = sold(5_901_292_521_509L, "TCL", "55C805X1", 667, "TCL 55C805");
		Product v6d = sold(5_901_292_530_303L, "TCL", "55C805X1", 386, "Tcl - Tv Led 50v6d (2026) 50\" (127 Cm)");
		assign("tv", c805, v6d);
		assertAlone(c805, v6d);

		Product lj510 = sold(8_806_084_548_542L, "LG", "32LJ510BZA", 899, "LG 32LJ510B TV LED HD 80 cm (32)");
		Product lk500 = sold(8_806_098_178_940L, "LG", "32LJ510BZA", 749, "LG 32LK500B - Classe de diagonale 32\"");
		assign("tv", lj510, lk500);
		assertAlone(lj510, lk500);
	}

	@Test
	void measuresWrittenInOneWordDoNotSeparateTheSameProduct() {
		Product tv = sold(5_901_292_525_866L, "TCL", "85P8K", 979, "Tcl 85P8K");
		Product electric = sold(5_901_292_525_873L, "TCL", "85P8K", 989, "TV TCL 230V50HZ", "TV TCL 220V240V",
				"TV TCL 24V230V", "TV TCL 60W220V50HZ");
		Product sound = sold(5_901_292_525_880L, "TCL", "85P8K", 999, "TV TCL 20W2X10W", "TV TCL 20W2CH", "TV TCL 40W4K");
		Product definition = sold(5_901_292_525_897L, "TCL", "85P8K", 999, "TV TCL 720P60HZ", "TV TCL 144HZ4K",
				"TV TCL 1080P50HZ", "TV TCL 85LED4K", "TV TCL 43X51X95CM");
		assertThat(assign("tv", tv, electric, sound, definition).outsiders()).isZero();

		Product fridge = sold(8_435_484_000_017L, "CECOTEC", "BOLERO12V", 60, "Cecotec Bolero12V");
		Product sameFridge = sold(8_435_484_000_024L, "CECOTEC", "BOLERO12V", 62, "Cecotec 12V24V", "Cecotec 90L55W3KG");
		assertThat(assign("refrigerator", fridge, sameFridge).outsiders()).isZero();
	}

	@Test
	void aPageWhoseTitlesNameAnotherModelLeavesTheGroup() {
		Product rf65 = sold(8_806_095_000_019L, "SAMSUNG", "RF65DG9H0ESR", 1999, "Samsung RF65DG9H0ESR multi-portes");
		Product sameRf65 = sold(8_806_095_000_026L, "SAMSUNG", "RF65DG9H0ESR", 2099, "SAMSUNG RF65DG9H0ESR/EF");
		Product rf48 = sold(8_806_095_057_934L, "SAMSUNG", "RF65DG9H0ESR", 1299, "Samsung RF48A401EB4 488 L",
				"SAMSUNGRF48A401EB4 Réfrigérateur 4 portes", "Samsung RF65DG9H0ESR");

		assign("refrigerator", rf65, sameRf65, rf48);

		assertGrouped(rf65, sameRf65);
		assertAlone(rf48);
	}

	@Test
	void suffixesProductNumbersAndSpecificationsDoNotSeparateTheSameProduct() {
		Product bare = sold(7_332_543_000_016L, "ELECTROLUX", "ESM48310SX 911434567", 520, "Electrolux ESM48310SX");
		Product withNumber = sold(7_332_543_000_023L, "ELECTROLUX", "ESM48310SX 911434567", 540,
				"Lave-vaisselle 911434567 ESM48310SX 14 couverts 1950W 44dB");
		Product split = sold(7_332_543_000_030L, "ELECTROLUX", "ESM48310SX 911434567", 540, "ELECTROLUX ESM 48310 SX-EU");
		Product shortened = sold(7_332_543_000_047L, "ELECTROLUX", "ESM48310SX 911434567", 540, "ELECTROLUX ESM48310 60cm");
		Product specifications = sold(7_332_543_000_054L, "ELECTROLUX", "ESM48310SX 911434567", 540,
				"Lave-vaisselle encastrable 14COUVERTS 1400TRMIN 60X60CM");
		Product untitled = page(7_332_543_000_061L, "ELECTROLUX", "ESM48310SX 911434567");

		assertThat(assign("dishwasher", bare, withNumber, split, shortened, specifications, untitled).outsiders()).isZero();

		assertGrouped(bare, withNumber, split, shortened, specifications, untitled);
	}

	@Test
	void theTechnicalNameWrittenNextToTheModelIsAnAlias() {
		Product both = sold(8_003_437_000_010L, "WHIRLPOOL", "ZENTDLRBX6252BSFR", 420,
				"Whirlpool ZENTDLRBX6252BSFR (TDLRBX6252)");
		Product technical = sold(8_003_437_000_027L, "WHIRLPOOL", "ZENTDLRBX6252BSFR", 410, "Whirlpool Z6252BSX",
				"Lave-linge Z6252BSX 6 kg");
		Product link = sold(8_003_437_000_034L, "WHIRLPOOL", "ZENTDLRBX6252BSFR", 415,
				"Whirlpool ZENTDLRBX6252BSFR Z6252BSX");

		assign("washing-machine", both, technical, link);

		assertGrouped(both, technical, link);
	}

	@Test
	void aMasterThatIsNotTheProductIsReplacedAtOnce() {
		Product appliance = offered(sold(8_806_096_116_470L, "LG", "F94N15WHS", 399), 1);
		Product same = sold(3_497_670_252_209L, "LG", "F94N15WHS", 429);
		Product pack = offered(sold(3_665_476_719_534L, "LG", "F94N15WHS", 1179), 5);
		assign("washing-machine", appliance, same, pack);
		assertThat(appliance.getDuplicateGroup().getMasterId()).isEqualTo(pack.getId());

		pack.setOfferNames(Set.of("PACK LG Lave-linge F94N15WHS + Sèche-linge RH8N15WH"));
		assign("washing-machine", appliance, same, pack);

		assertThat(appliance.getDuplicateGroup().getMasterId()).isEqualTo(appliance.getId());
		assertThat(appliance.getDuplicateGroup().getChallengerId()).isNull();
		assertAlone(pack);
	}

	// Helpers

	private static ProductDuplicateGroups.Report assign(String vertical, Product... pages) {
		List.of(pages).forEach(page -> page.setVertical(vertical));
		return ProductDuplicateGroups.assign(List.of(pages), vertical(vertical, true), NOW, MAX_AGE);
	}

	private static void assertGrouped(Product... pages) {
		String[] gtins = List.of(pages).stream().map(Product::gtin).toArray(String[]::new);
		assertThat(pages).allSatisfy(page -> {
			assertThat(page.getDuplicateGroup()).isNotNull();
			assertThat(page.getDuplicateGroup().getGtins()).containsExactlyInAnyOrder(gtins);
		});
	}

	private static void assertAlone(Product... pages) {
		assertThat(pages).allSatisfy(page -> assertThat(page.getDuplicateGroup()).isNull());
	}

	/** A page with one active offer at a price, and the titles of its offers. */
	private static Product sold(long id, String brand, String model, double price, String... titles) {
		Product product = offered(page(id, brand, model), 1);
		AggregatedPrice offer = product.getPrice().getOffers().iterator().next();
		offer.setPrice(price);
		product.getPrice().setMinPrice(offer);
		product.setOfferNames(Set.of(titles));
		return product;
	}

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
