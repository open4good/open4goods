package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.EprelMatchingProperties;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.util.ProductModelCandidateHelper;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.eprelservice.config.EprelServiceProperties;
import org.open4goods.services.eprelservice.service.EprelSearchService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;

import ch.qos.logback.classic.Level;

/**
 * Cases of the EPREL lever 1 (GOU-3283): references read in the offer titles, among the EPREL models of the catalogue
 * brand.
 *
 * <p>Catalogue inputs (brand, MODEL, offer titles) are the "titles" cases of the GOU-3271 annex
 * {@code analyse-echantillons}, read in {@code products-moustik} on 05/12/2026. EPREL records are read in
 * {@code eprel-products} on 05/12/2026: every model of the brand whose words can be read in the titles (all the
 * {@code FIDCP}, {@code EH 93} and {@code LTV 32} records, the Oukitel {@code G}, {@code C1} and {@code WP17}
 * records, among 193); records marked synthetic stand for the siblings a rule must tell apart. The first search
 * emulates the exact and compact tiers of {@link EprelSearchService#search(String, List, Collection)}; the annex
 * established that the other tiers find nothing for these products.
 */
class EprelTitleReferenceMatchingTest {

	private static final String SMARTPHONES = "smartphonestablets20231669";
	private static final String OVENS = "ovens";
	private static final String DISPLAYS = "electronicdisplays";
	private static final String FRIDGES = "refrigeratingappliances2019";
	private static final String DISHWASHERS = "dishwashers2019";
	private static final String WASHERS = "washingmachines2019";
	private static final String WASHER_DRIERS = "washerdriers2019";

	private static final List<EprelProduct> RECORDS = List.of(
			record("2383628", "OUKITEL", "C1", SMARTPHONES, 2386067L),
			record("2445115", "OUKITEL", "C1 Plus", SMARTPHONES, 2447549L),
			record("2384172", "OUKITEL", "C1 Pro", SMARTPHONES, 2386595L),
			record("2394507", "OUKITEL", "G1", SMARTPHONES, 2396911L),
			record("2615948", "OUKITEL", "G1", SMARTPHONES, 2618406L),
			record("2538486", "OUKITEL", "G1 S", SMARTPHONES, 2540936L),
			record("2710666", "OUKITEL", "G2", SMARTPHONES, 2713157L),
			record("2400970", "OUKITEL", "G3", SMARTPHONES, 2403405L),
			record("2400979", "OUKITEL", "G5", SMARTPHONES, 2403410L),
			record("2648894", "OUKITEL", "G6", SMARTPHONES, 2651355L),
			record("2648920", "OUKITEL", "G7", SMARTPHONES, 2651373L),
			record("2595974", "OUKITEL", "Industry", SMARTPHONES, 2598425L),
			record("2392041", "OUKITEL", "WP17", SMARTPHONES, 2394468L),
			// Another brand registers G7 too.
			record("2466010", "GOODTEL", "G7", SMARTPHONES, 2466010L),
			record("2392621", "ulefone", "Armor  X32 Pro", SMARTPHONES, 2392621L),
			record("2368936", "ulefone", "Armor X31 Pro ", SMARTPHONES, 2371358L),
			record("1268957", "Candy", "FIDCP N615 L", OVENS, 1270865L),
			record("1269781", "Candy", "FIDCP N625 L", OVENS, 1271689L),
			record("1268393", "Candy", "FIDCP X200", OVENS, 1270301L),
			record("1268552", "Candy", "FIDCP X625 L", OVENS, 1270460L),
			record("2065159", "Candy", "FIDCP X625 LIT", OVENS, 2067330L),
			record("1269799", "Candy", "FIDCP X696", OVENS, 1271707L),
			record("1404700", "Kaiser", "EH 9309", OVENS, 1406671L),
			record("2904539", "Kaiser", "EH 9341", OVENS, 2907301L),
			record("2904541", "Kaiser", "EH 9361 AD", OVENS, 2907303L),
			record("1069596", "TREVI", "LTV 3204 SAT", DISPLAYS, 1071307L),
			record("424925", "TREVI", "LTV 3206 SA2", DISPLAYS, 425322L),
			record("2025914", "TREVI", "LTV 3207 SA1", DISPLAYS, 2028085L),
			record("588859", "TREVI", "LTV 3208 SMART", DISPLAYS, 589349L),
			record("623738", "TREVI", "LTV 3209 S2 SMART", DISPLAYS, 624228L),
			record("2199916", "Bomann", "KS 7257", FRIDGES, 2199916L),
			record("2101183", "Gurari", "GCH E 911 R", OVENS, 2101183L),
			record("1109128", "Daan Tech", "Bob 3 couverts", DISHWASHERS, 1109128L),
			record("1110328", "Daan Tech", "Bob 2 couverts", DISHWASHERS, 1110328L),
			// Synthetic: a model and its longer sibling (Doogee Blade10 / Blade10 Pro, GOU-3278).
			record("900601", "DOOGEE", "Blade10", SMARTPHONES, 900601L),
			record("900602", "DOOGEE", "Blade10 Pro", SMARTPHONES, 900602L),
			// Synthetic: a wine cooler whose catalogue MODEL is one of its titles (GOU-3413, 02/12).
			record("900701", "CREATE", "WCR XL45", FRIDGES, 900701L),
			// Electro Depot: article number, model, finish code of the range (GOU-4943, eprel-products prod, 23/12/2026).
			record("1450128", "VALBERG", "978931 WF 714 A W566C", WASHERS, 1452118L),
			record("2458538", "VALBERG", "10011546 WF 714 A-30 F W566C", WASHERS, 2460972L),
			record("2459082", "VALBERG", "10012651 WD 12814 A/E W566C", WASHER_DRIERS, 2461488L),
			record("2188800", "VALBERG", "992246 WD 8614 A-10/D W566C", WASHER_DRIERS, 2191054L),
			record("880278", "VALBERG", "971683 WF 714 B B566C", WASHERS, 880278L),
			record("2011265", "VALBERG", "988864 10S49 D WAD929C", DISHWASHERS, 2011265L),
			record("2203334", "VALBERG", "10001405 12S47 D KAD929C ", DISHWASHERS, 2203334L),
			record("1440123", "VALBERG", "978217 FBI 14S40 B KAD929C", DISHWASHERS, 1440123L),
			record("2203336", "VALBERG", "10001406 14S40 B WAD929C", DISHWASHERS, 2203336L),
			record("2203337", "VALBERG", "992210 14S40 B WAD929C", DISHWASHERS, 2203337L),
			// Candy: one code after two range prefixes (GOU-4943, eprel-products prod, 23/12/2026).
			record("2608906", "Candy", "BP 410BL10UC-S", WASHERS, 2611356L),
			record("2609015", "Candy", "BR 410BL10UC-S", WASHERS, 2611483L),
			record("2577363", "Candy", "EWY 474SG7-S", WASHER_DRIERS, 2579813L),
			record("1295587", "Candy", "CI 3E7L0W", DISHWASHERS, 1297497L),
			record("1295650", "Candy", "CF 3E7L0W", DISHWASHERS, 1297560L),
			record("1950079", "Candy", "CI 3E7L0W2", DISHWASHERS, 1952145L));

	@Test
	void oukitelG7IsReadInItsTitleBesideTheBrand() {
		Product product = product("6941749896650", "OUKITEL", "6.52HD", "OUKITEL G7 Téléphone Portable Incassable "
				+ "Android 16 10600mAh 16(4+12)Go + 128Go/ TF 1To 6.52HD+ 90Hz 64MP+8MP NFC/OTG/GPS Noir");

		complete(product, SMARTPHONES, matching(p -> {
		}));

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2648920");
		assertThat(product.model()).isEqualTo("6.52HD");
	}

	@Test
	void oukitelG6IsReadInItsTitle() {
		Product product = product("6941749863065", "OUKITEL", "GO/256", "Smartphone Oukitel G6 robuste 8 Go/256 Go");

		assertThat(complete(product, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isEqualTo("2648894");
	}

	@Test
	void ulefoneArmorX32ProIsReadDespiteTheDoubleSpaceOfTheRecord() {
		Product product = product("6975326660150", "ULEFONE", "IP68/IP69K", "Smartphone - ULEFONE - Armor X32 Pro 5G - "
				+ "5 65 HD+ IPS - 64 MP triple caméra - IP68/IP69K 5500 mAh");

		assertThat(complete(product, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isEqualTo("2392621");
	}

	@Test
	void candyFidcpX625LitIsNamedByAMajorityOfTitlesAndWinsOverX625L() {
		Product product = product("8059019101378", "CANDY", "IDEA FIDCP X625 LIT 70 L NOIR, ACIER INOXYDABLE",
				"Candy Idea FIDCP X625 LIT", "Candy Idea FIDCP X625 LIT 70 L Noir et Acier inoxydable",
				"Candy Idea 33704283 four 70 L Acier inoxydable", "Candy Idea 33704283 oven", "33704283",
				"Candy Idea Fidcp X625 Lit 70 L Noir, Acier Inoxydable", "FIDCP X625 LIT",
				"Candy Idea FIDCP X625 LIT 70 L Noir, Acier inoxydable", "Idea FIDCP X625 LIT 70 L Noir, Acier inoxydable",
				"Four encastrable Candy fidcp x625 70L");

		complete(product, OVENS, matching(p -> {
		}));

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2065159");
		assertThat(product.model()).isEqualTo("IDEA FIDCP X625 LIT 70 L NOIR, ACIER INOXYDABLE");
	}

	@Test
	void kaiserEh9309IsReadAndTheHobAfterAvecIsIgnored() {
		Product product = product("9509766872575", "KAISER",
				"FOUR ENCASTRABLE 90 CM 105L EH 9309 AVEC KCT 777 FI LA PERLE",
				"Four Kaiser Four encastrable 90 cm 105L EH 9309 avec KCT 777 FI La Perle",
				"Four encastrable 90 cm 105L EH 9309 avec KCT 777 FI La Perle");

		assertThat(complete(product, OVENS, matching(p -> {
		})).getExternalIds().getEprel()).isEqualTo("1404700");
	}

	@Test
	void treviLtv3207Sa1IsReadInItsTitles() {
		Product product = product("8011000041360", "TREVI", "3207S100", "Trevi LTV 3207 SA1 32\" HD Noir",
				"Trevi LTV 3207 SA1 81,3 cm (32\") HD Noir", "Trevi Ltv 3207 Sa1 81,3 Cm (32\") Hd Noir",
				"Trevi LTV 3207 SA1", "LTV 3207 SA1", "Téléviseur Trevi Ltv 3207 Sa1 32 Pouces Noir Led");

		assertThat(complete(product, DISPLAYS, matching(p -> {
		})).getExternalIds().getEprel()).isEqualTo("2025914");
	}

	@Test
	void bomannKs7257IsReadInItsTitlesWithoutTheSuffixRule() {
		Product product = product("4004470772579", "BOMANN", "KS7257-BLANC",
				"Bomann Ks 7257 Réfrigérateur Pose Libre Noir", "Réfrigérateur 83L Blanc KS7257-Blanc",
				"Réfrigérateur 83L Blanc Bomann KS7257-Blanc", "Réfrigérateur 83l Blanc Bomann Ks7257-blanc");

		assertThat(complete(product, FRIDGES, matching(p -> p.setReferenceSuffixes(false))).getExternalIds()
				.getEprel()).isEqualTo("2199916");
	}

	@Test
	void switchOffLeavesTheTitlesUnread() {
		Product product = product("6941749863065", "OUKITEL", "GO/256", "Smartphone Oukitel G6 robuste 8 Go/256 Go");

		assertThat(complete(product, SMARTPHONES, matching(p -> p.setTitleReferences(false))).getExternalIds()
				.getEprel()).isNull();
	}

	@Test
	void truncatedBrandIsNotTheSupplier() {
		Product product = product("9507892939742", "GU",
				"GCH E 911 R ROUGE CUISINIÈRE ÉLECTRIQUE À GAZ 90 CM RANGE COOCKER",
				"Gurari GCH E 911 R Rouge Cuisinière électrique à gaz 90 cm Range Coocker",
				"GCH E 911 R Rouge Cuisinière électrique à gaz 90 cm Range Coocker");

		assertThat(complete(product, OVENS, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
	}

	@Test
	void modelNamedByAMinorityOfTitlesIsNotKept() {
		Product product = product("3760390101967", "DAAN TECH", "BOK0015SWH1DCRMVUVC",
				"Mini Lave-vaisselle Daan Tech Bob Cuivre Full Pack Orange Hxlxp : 49x34x49cm",
				"Mini lave-vaisselle - DAAN TECH - Bob - 3 couverts - Orange - 43 dB",
				"Mini Lave-vaisselle Daan Tech Bob 3 Couverts Orange", "Lave-vaisselle Daan Tech Bob 3 Couverts 43 Db Orange",
				"Lave-vaisselle Compact Daan Tech Bob Cuivre 3 Couverts 43 Db", "Bob Cuivre full pack Orange",
				"Mini lave-vaisselle Daan Tech Bob Cuivre full pack Orange");

		assertThat(complete(product, DISHWASHERS, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
	}

	@Test
	void siblingNamedByOneTitleRejectsTheMatch() {
		Product product = product("6941749896651", "OUKITEL", "6.52HD", "OUKITEL G7 Téléphone Portable Incassable",
				"Oukitel G7 Smartphone 128 Go", "Oukitel G6 Smartphone robuste");

		assertThat(complete(product, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
	}

	@Test
	void longerSiblingNamedByTheTitlesWins() {
		Product product = product("9344458417426", "DOOGEE", "6.56HD", "Doogee Blade10 Pro 8Go/256Go - Noir",
				"DOOGEE Blade 10 Pro Smartphone Incassable", "Doogee Blade 10 Smartphone");

		assertThat(complete(product, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isEqualTo("900602");
	}

	@Test
	void shortModelNeedsItsOwnWordsBesideTheBrand() {
		Product withoutBrand = product("6941749896652", "OUKITEL", "6.52HD", "Smartphone G7 robuste Noir");
		Product glued = product("6941749896653", "OUKITEL", "6.52HD", "Oukitel WP17 Smartphone USB Type C 1 port");

		assertThat(complete(withoutBrand, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
		assertThat(complete(glued, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).as("C1 is not read in 'type c 1'").isEqualTo("2392041");
	}

	@Test
	void accessoryTitlesDoNotNameTheModel() {
		Product product = product("6941749896654", "OUKITEL", "COQUE", "Coque pour Oukitel G7 noire",
				"Verre trempé compatible Oukitel G7");

		assertThat(complete(product, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
	}

	@Test
	void longCatalogueModelNamesTheModelWhenTheTitlesDoNot() {
		Product product = product("8059019101379", "CANDY", "IDEA FIDCP X625 LIT 70 L NOIR, ACIER INOXYDABLE",
				"Four encastrable Candy 70 L", "Candy four multifonction inox");

		assertThat(complete(product, OVENS, matching(p -> {
		})).getExternalIds().getEprel()).isEqualTo("2065159");
	}

	@Test
	void titleTakenForTheModelIsNoSecondEvidence() {
		Product product = product("8435572607570", "CREATE", "WCR XL45 - CAVE À VIN 45 BOUTEILLES - INOX",
				"WCR XL45 - Cave à vin 45 bouteilles - Inox", "Cave à vin Create 45 bouteilles",
				"Cave à vin électrique Create inox");

		assertThat(complete(product, FRIDGES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
	}

	@Test
	void brandWithTooManyRecordsGivesNoModel() {
		Product product = product("6941749863065", "OUKITEL", "GO/256", "Smartphone Oukitel G6 robuste 8 Go/256 Go");

		assertThat(complete(product, SMARTPHONES, matching(p -> p.setTitleReferenceBrandModelLimit(5)))
				.getExternalIds().getEprel()).isNull();
	}

	@Test
	void failedBrandModelReadLeavesTheProductUnmatchedAndIsNotKept() {
		AtomicBoolean failing = new AtomicBoolean(true);
		EprelCompletionService service = service(matching(p -> {
		}), new FrozenEprelSearchService(RECORDS) {
			@Override
			public Optional<List<EprelProduct>> searchModelsBySupplier(Collection<String> suppliers,
					Collection<String> eprelCategories, int limit) {
				if (failing.get()) {
					throw new IllegalStateException("Result window is too large");
				}
				return super.searchModelsBySupplier(suppliers, eprelCategories, limit);
			}
		});
		Product first = product("6941749863065", "OUKITEL", "GO/256", "Smartphone Oukitel G6 robuste 8 Go/256 Go");
		Product second = product("6941749863065", "OUKITEL", "GO/256", "Smartphone Oukitel G6 robuste 8 Go/256 Go");

		service.processProduct(vertical(SMARTPHONES), first);
		long failedReads = service.failedBrandModelReads();
		failing.set(false);
		service.processProduct(vertical(SMARTPHONES), second);

		// The EPREL replay writes nothing after such a read (GOU-5867)
		assertThat(failedReads).isPositive();
		assertThat(service.failedBrandModelReads()).isEqualTo(failedReads);

		assertThat(first.getExternalIds().getEprel()).isNull();
		assertThat(second.getExternalIds().getEprel()).isEqualTo("2648894");
	}

	@Test
	void switchChangesTheSearchSignatureOfAProductWithTitles() {
		Product product = product("6941749863065", "OUKITEL", "GO/256", "Smartphone Oukitel G6 robuste 8 Go/256 Go");
		Product withoutTitles = product("6941749863066", "OUKITEL", "GO/256");
		VerticalConfig vertical = vertical(SMARTPHONES);

		EprelCompletionService on = service(matching(p -> {
		}));
		EprelCompletionService off = service(matching(p -> p.setTitleReferences(false)));

		assertThat(on.searchSignature(vertical, product)).isNotEqualTo(off.searchSignature(vertical, product));
		assertThat(on.searchSignature(vertical, withoutTitles)).isEqualTo(off.searchSignature(vertical, withoutTitles));
	}

	@Test
	void finishCodeOfTheRangeKeepsTheRecordOfAnotherModelWithTheGuardOff() {
		Product product = valbergAsInProd("3497670126517",
				"Lave-linge Sechant 12 Kg / 8 Kg Valberg Wd 12814 A/e W566c");

		completeWasher(product, matching(p -> p.setSharedCodeGuard(false)));

		assertThat(product.getExternalIds().getEprel()).as("the learned model finds its own record again")
				.isEqualTo("1450128");
	}

	@Test
	void titleNamesTheModelBehindTheFinishCode() {
		Product washerDrier = valbergAsInProd("3497670126517",
				"Lave-linge Sechant 12 Kg / 8 Kg Valberg Wd 12814 A/e W566c");
		Product otherSeparators = valbergAsInProd("3497679922462",
				"Lave-linge Sechant 8 Kg / 6 Kg Valberg Wd 8614 A-10/d W566c",
				"Lave-linge Sechant 8 Kg / 6 Kg Valberg Wd 8614 A 10/d W566c");
		Product longerSibling = valbergAsInProd("3497670115467", "Lave-linge hublot VALBERG WF714A-30FW566C",
				"Lave-linge Hublot 7 Kg Valberg Wf 714 A-30 F W566c");
		longerSibling.getExternalIds().getMpn().add("WF714A-30FW566C");

		List.of(washerDrier, otherSeparators, longerSibling).forEach(p -> completeWasher(p, matching(m -> {
		})));

		assertThat(washerDrier.getExternalIds().getEprel()).isEqualTo("2459082");
		assertThat(washerDrier.getEprelDatas().getProductGroup()).isEqualTo(WASHER_DRIERS);
		assertThat(washerDrier.model()).as("the model of the wrong record is forgotten").isEqualTo("W566C");
		assertThat(otherSeparators.getExternalIds().getEprel()).isEqualTo("2188800");
		assertThat(longerSibling.getExternalIds().getEprel()).as("not WF 714 A").isEqualTo("2458538");
	}

	@Test
	void finishCodeAloneRemovesTheStoredMatch() {
		Product product = valbergAsInProd("3497670126518", "Lave-linge Hublot 10kg Valberg Wf 1014 A-10 W566c");
		EprelCompletionService service = service(matching(p -> {
		}));
		product.getDatasourceCodes().put(EprelCompletionService.EPREL_DS_NAME, System.currentTimeMillis());

		assertThat(service.shouldProcess(washers(), product)).as("without waiting for the refresh day").isTrue();
		service.processProduct(washers(), product);

		assertThat(product.getExternalIds().getEprel()).isNull();
		assertThat(product.getEprelDatas()).isNull();
		assertThat(product.model()).isEqualTo("W566C");
		assertThat(service.shouldProcess(washers(), product)).as("settled until the next refresh").isFalse();
	}

	@Test
	void matchNamedByTheTitleIsKeptAndNotSearchedAgain() {
		Product product = valbergAsInProd("3497670126519", "Lave-linge Hublot 7 Kg Valberg Wf 714 A W566c");
		EprelCompletionService service = service(matching(p -> {
		}));

		service.processProduct(washers(), product);

		assertThat(product.getExternalIds().getEprel()).isEqualTo("1450128");
		assertThat(product.model()).isEqualTo("978931 WF 714 A W566C");
		assertThat(service.shouldProcess(washers(), product)).isFalse();
	}

	@Test
	void brandBorrowedFromTheWrongRecordDoesNotProtectIt() {
		Product product = valbergAsInProd("3497670126517",
				"Lave-linge Sechant 12 Kg / 8 Kg Valberg Wd 12814 A/e W566c");
		product.getAkaBrands().clear();
		assertThat(product.isBrandOnlyFromEprel()).isTrue();

		completeWasher(product, matching(p -> {
		}));

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2459082");
	}

	@Test
	void codeOfOneModelOnlyStillMatches() {
		// WAD929C is shared, KAD929C too; without its sibling, a long code still proves its only record.
		Product product = product("3497670014050", "VALBERG", "KAD929C", "Lave-vaisselle 12 Couverts Valberg");
		List<EprelProduct> single = RECORDS.stream()
				.filter(r -> !"1440123".equals(r.getEprelRegistrationNumber())).toList();
		FrozenEprelSearchService containing = new FrozenEprelSearchService(single) {
			@Override
			public List<EprelProduct> search(String gtin, List<String> models, Collection<String> eprelCategories) {
				return searchByModelContaining(models, eprelCategories);
			}
		};

		service(matching(p -> {
		}), containing).processProduct(vertical(DISHWASHERS), product);

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2203334");
	}

	@Test
	void sharedCodeIsNoEvidenceForAProductWithoutBrand() {
		FrozenEprelSearchService containing = new FrozenEprelSearchService(RECORDS) {
			@Override
			public List<EprelProduct> search(String gtin, List<String> models, Collection<String> eprelCategories) {
				return searchByModelContaining(models, eprelCategories);
			}
		};
		Product named = product("3497670014050", "", "KAD929C",
				"Lave-vaisselle 12 Couverts 60 Cm Valberg 12s47 D Kad929c");
		Product unnamed = product("3497670014051", "", "KAD929C", "Lave-vaisselle 12 Couverts Kad929c");

		EprelCompletionService service = service(matching(p -> {
		}), containing);
		service.processProduct(vertical(DISHWASHERS), named);
		service.processProduct(vertical(DISHWASHERS), unnamed);

		assertThat(named.getExternalIds().getEprel()).as("trailing space of the record ignored").isEqualTo("2203334");
		assertThat(unnamed.getExternalIds().getEprel()).isNull();
	}

	@Test
	void modelMostTitlesNameComesBeforeTheCodeOfAnotherAppliance() {
		// Its titles mix two appliances; 474SG7-S has one model only and wins the search.
		Product product = product("8059019127880", "CANDY", "BP 410BL10UC-S", "EWY 474SG7-S",
				"Lave-linge Hublot Candy Br 410bl10uc-s 10 Kg 1400 Tr/min Blanc", "BR 410BL10UC-S");
		product.getAkaModels().addAll(List.of("410BL10UC-S", "474SG7-S"));
		FrozenEprelSearchService containing = new FrozenEprelSearchService(RECORDS) {
			@Override
			public List<EprelProduct> search(String gtin, List<String> models, Collection<String> eprelCategories) {
				return searchByModelContaining(models, eprelCategories);
			}
		};

		Product mostlyOther = product("8059019127881", "CANDY", "474SG7-S", "EWY 474SG7-S", "Candy EWY 474SG7-S",
				"BR 410BL10UC-S");
		mostlyOther.getAkaModels().add("410BL10UC-S");

		EprelCompletionService service = service(matching(p -> {
		}), containing);
		service.processProduct(washers(), product);
		service.processProduct(washers(), mostlyOther);

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2609015");
		assertThat(mostlyOther.getExternalIds().getEprel()).as("the record found is named more").isEqualTo("2577363");
	}

	@Test
	void titleOfTheLongerModelDoesNotNameItsSibling() {
		Product product = product("8059019094199", "CANDY", "CI 3E7L0W2",
				"Lave vaisselle encastrable candy CI 3E7L0W 13.0 couverts 60.0 cm", "Candy RapidO CI 3E7L0W2 13 couverts");
		product.getAkaModels().add("3E7L0W");

		complete(product, DISHWASHERS, matching(p -> {
		}));

		assertThat(product.getExternalIds().getEprel()).isEqualTo("1950079");
	}

	@Test
	void sameModelUnderTwoArticleNumbersIsNotGuessed() {
		Product product = product("3497670014067", "VALBERG", "WAD929C",
				"Lave-vaisselle 14 Couverts Valberg 14s40 B Wad929c");

		assertThat(complete(product, DISHWASHERS, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
	}

	@Test
	void modelHeldByAnotherReferenceOfTheProductIsKept() {
		Product product = valbergAsInProd("3497670126520", "Lave-linge Valberg 7 Kg");
		product.getExternalIds().getMpn().add("WF714A-W566C");

		completeWasher(product, matching(p -> {
		}));

		assertThat(product.getExternalIds().getEprel()).isEqualTo("1450128");
	}

	/** GOU-4964: a source gives the MPN, never the EPREL record: it proves the model even written the same way. */
	@Test
	void modelWrittenTheSameWayInTheMpnIsKept() {
		Product proven = valbergAsInProd("3497670126520", "Lave-linge Valberg 7 Kg");
		proven.getExternalIds().getMpn().add("978931 WF 714 A W566C");
		Product learned = valbergAsInProd("3497670126521", "Lave-linge Valberg 7 Kg");
		learned.getAkaModels().add("978931 wf 714 a w566c");

		EprelCompletionService service = service(matching(p -> {
		}));

		service.processProduct(washers(), proven);
		service.processProduct(washers(), learned);

		assertThat(proven.getExternalIds().getEprel()).isEqualTo("1450128");
		assertThat(proven.model()).isEqualTo("978931 WF 714 A W566C");
		assertThat(service.shouldProcess(washers(), proven)).as("not forgotten, then searched, at each batch").isFalse();
		assertThat(learned.getExternalIds().getEprel()).as("the alternate model is learned too").isNull();
		assertThat(learned.model()).isEqualTo("W566C");
	}

	@Test
	void sharedCodesFollowDifferentTextsAndAreNotModels() {
		SharedModelCodes codes = SharedModelCodes.of(List.of("978931 WF 714 A W566C", "10012651 WD 12814 A/E W566C",
				"971683 WF 714 B B566C", "QW-NI15I47D34X-FR", "QW-NI15I47D34X-IT", "CA6 N3B3HTX", "CA7 N3B3HTX",
				"N3B3HTX"));

		assertThat(codes.models("w566c")).containsExactlyInAnyOrder("978931 WF 714 A W566C",
				"10012651 WD 12814 A/E W566C");
		assertThat(codes.models("B566C")).as("one model").isEmpty();
		assertThat(codes.models("NI15I47D34X")).as("variants after one text").isEmpty();
		assertThat(codes.models("N3B3HTX")).as("a registered model").isEmpty();
		assertThat(codes.withoutSharedCodes(List.of("W566C", "B566C"))).containsExactly("B566C");
		assertThat(SharedModelCodes.withoutArticleNumber("10018444 - 14S44 C WAD929C3")).isEqualTo("14S44 C WAD929C3");
		assertThat(SharedModelCodes.withoutArticleNumber("10011182_HI3231HD-EL")).isEqualTo("HI3231HD-EL");
		assertThat(SharedModelCodes.withoutArticleNumber("WF 714 A W566C")).isEqualTo("WF 714 A W566C");
	}

	@Test
	void matcherKeepsTheOnlyModelNamedByAMajority() {
		TitleReferenceMatcher matcher = new TitleReferenceMatcher(4);
		List<String> models = List.of("G6", "G7", "Industry", "70");

		assertThat(matcher.match("OUKITEL", List.of("Oukitel G7 noir", "Oukitel G7 bleu", "Smartphone"), null, models)
				.model()).isEqualTo("G7");
		assertThat(matcher.match("OUKITEL", List.of("Oukitel G7 noir", "Smartphone", "Téléphone"), null, models)
				.reason()).isEqualTo("G7 named by 1 of 3 titles only");
		assertThat(matcher.match("OUKITEL", List.of("Oukitel Industry 70 pouces"), null, models).matched())
				.as("names without digit and plain numbers are no reference").isFalse();
	}

	@Test
	void matcherWithNameEndKeepsAModelOnlyWhenItEndsTheName() {
		TitleReferenceMatcher matcher = new TitleReferenceMatcher(4, true);
		List<String> models = List.of("Note 56", "G7");

		assertThat(matcher.match("DOOGEE", List.of("DOOGEE Note 56 Plus, Android 16, 256 Go"), null, models).reason())
				.isEqualTo("no model of the brand named");
		assertThat(new TitleReferenceMatcher(4).match("DOOGEE", List.of("DOOGEE Note 56 Plus, Android 16, 256 Go"),
				null, models).model()).as("without the guard, Note 56 is read in Note 56 Plus").isEqualTo("Note 56");
		assertThat(matcher.match("DOOGEE", List.of("DOOGEE Note 56, 128 Go", "Doogee Note56 Smartphone"), null, models)
				.model()).isEqualTo("Note 56");
		assertThat(matcher.match("OUKITEL", List.of("OUKITEL G7 Téléphone Portable Incassable"), null, models)
				.model()).isEqualTo("G7");
		assertThat(matcher.match("DOOGEE", List.of("Smartphone DOOGEE"), "DOOGEE NOTE 56 PLUS 8GB", models).matched())
				.as("the long catalogue model is read with the same guard").isFalse();
	}

	static EprelMatchingProperties matching(Consumer<EprelMatchingProperties> customizer) {
		EprelMatchingProperties matching = new EprelMatchingProperties();
		customizer.accept(matching);
		return matching;
	}

	static Product product(String gtin, String brand, String model, String... offerNames) {
		Product product = new Product(Long.valueOf(gtin));
		product.getAttributes().addReferentielAttribute(ReferentielKey.GTIN, gtin);
		product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, brand);
		product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, model);
		product.getOfferNames().addAll(List.of(offerNames));
		return product;
	}

	static EprelProduct record(String number, String supplier, String model, String group, Long modelCoreId) {
		EprelProduct record = new EprelProduct();
		record.setEprelRegistrationNumber(number);
		record.setSupplierOrTrademark(supplier);
		record.setModelIdentifier(model);
		record.setProductGroup(group);
		record.setProductModelCoreId(modelCoreId);
		record.setVersionId(modelCoreId);
		record.setLastVersion(true);
		return record;
	}

	static VerticalConfig vertical(String eprelGroup) {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setEprelGroupNames(List.of(eprelGroup));
		return vertical;
	}

	static EprelCompletionService service(EprelMatchingProperties matching) {
		return service(matching, new FrozenEprelSearchService(RECORDS));
	}

	static EprelCompletionService service(EprelMatchingProperties matching, EprelSearchService search) {
		ApiProperties apiProperties = mock(ApiProperties.class);
		when(apiProperties.logsFolder()).thenReturn(System.getProperty("java.io.tmpdir"));
		when(apiProperties.aggLogLevel()).thenReturn(Level.WARN);
		when(apiProperties.getEprelMatching()).thenReturn(matching);
		when(apiProperties.getEprelRefreshDays()).thenReturn(2);
		when(apiProperties.getEprelMissRefreshDays()).thenReturn(7);
		AggregationFacadeService aggregationFacade = mock(AggregationFacadeService.class);
		when(aggregationFacade.getStandardAggregator()).thenReturn(mock(StandardAggregator.class));
		return new EprelCompletionService(mock(VerticalsConfigService.class), mock(ProductRepository.class),
				apiProperties, search, aggregationFacade);
	}

	/** Electro Depot product as in products-moustik (prod, 23/12/2026): the wrong record gave it its model. */
	static Product valbergAsInProd(String gtin, String... offerNames) {
		Product product = product(gtin, "VALBERG", "978931 WF 714 A W566C", offerNames);
		product.getAkaBrands().put("electrodepot.fr", "VALBERG");
		product.getAkaModels().add("W566C");
		EprelProduct wrong = RECORDS.stream().filter(r -> "1450128".equals(r.getEprelRegistrationNumber())).findFirst()
				.orElseThrow();
		product.setEprelDatas(wrong);
		product.getExternalIds().setEprel(wrong.getEprelRegistrationNumber());
		return product;
	}

	static VerticalConfig washers() {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setEprelGroupNames(List.of(WASHERS, WASHER_DRIERS));
		return vertical;
	}

	private static void completeWasher(Product product, EprelMatchingProperties matching) {
		service(matching).processProduct(washers(), product);
	}

	private static Product complete(Product product, String eprelGroup, EprelMatchingProperties matching) {
		service(matching).processProduct(vertical(eprelGroup), product);
		return product;
	}

	/** EPREL search over fixed records: exact then compact model, brand lookup by case-insensitive supplier. */
	static class FrozenEprelSearchService extends EprelSearchService {

		private static final EprelServiceProperties PROPERTIES = new EprelServiceProperties();

		private final List<EprelProduct> records;

		FrozenEprelSearchService(List<EprelProduct> records) {
			super(null, PROPERTIES);
			this.records = records;
		}

		@Override
		public List<EprelProduct> search(String gtin, List<String> models, Collection<String> eprelCategories) {
			List<String> candidates = ProductModelCandidateHelper.sanitise(models, PROPERTIES.getExcludeIfSpaces(),
					PROPERTIES.getMinAlnumLength());
			for (String model : candidates) {
				List<EprelProduct> results = searchByExactModel(model, eprelCategories);
				if (!results.isEmpty()) {
					return results;
				}
			}
			for (String model : candidates) {
				String compact = ProductModelCandidateHelper.compactModel(model);
				List<EprelProduct> results = inGroups(eprelCategories)
						.filter(r -> Objects.equals(ProductModelCandidateHelper.compactModel(r.getModelIdentifier()),
								compact))
						.toList();
				if (!results.isEmpty()) {
					return results;
				}
			}
			return new ArrayList<>();
		}

		@Override
		public List<EprelProduct> searchByExactModel(String model, Collection<String> eprelCategories) {
			return inGroups(eprelCategories).filter(r -> r.getModelIdentifier().equalsIgnoreCase(model.trim()))
					.toList();
		}

		@Override
		public List<EprelProduct> searchByRegistrationNumber(String registrationNumber,
				Collection<String> eprelCategories) {
			return inGroups(eprelCategories).filter(r -> r.getEprelRegistrationNumber().equals(registrationNumber))
					.toList();
		}

		@Override
		public List<EprelProduct> searchByModelPrefix(String modelPrefix, Collection<String> eprelCategories) {
			String prefix = modelPrefix.trim().toLowerCase(Locale.ROOT);
			return inGroups(eprelCategories)
					.filter(r -> r.getModelIdentifier().toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
		}

		/** Lucene regexp of the GOU-3640 fallback, on the lowercase model as the keyword query does. */
		@Override
		public List<EprelProduct> searchByModelRegexp(String regex, Collection<String> eprelCategories) {
			return inGroups(eprelCategories).filter(r -> r.getModelIdentifier().toLowerCase(Locale.ROOT).matches(regex))
					.toList();
		}

		@Override
		public List<EprelProduct> searchByProductModelCoreId(Long modelCoreId, Collection<String> eprelCategories) {
			return inGroups(eprelCategories).filter(r -> Objects.equals(r.getProductModelCoreId(), modelCoreId))
					.toList();
		}

		@Override
		public Optional<List<EprelProduct>> searchModelsBySupplier(Collection<String> suppliers,
				Collection<String> eprelCategories, int limit) {
			List<EprelProduct> records = inGroups(eprelCategories)
					.filter(r -> suppliers.stream().anyMatch(s -> s.equalsIgnoreCase(r.getSupplierOrTrademark().trim())))
					.toList();
			return records.size() > limit ? Optional.empty() : Optional.of(records);
		}

		/** The last tier of {@link EprelSearchService#search(String, List, Collection)}: {@code *model*}. */
		List<EprelProduct> searchByModelContaining(List<String> models, Collection<String> eprelCategories) {
			return models.stream().map(model -> inGroups(eprelCategories).filter(r -> r.getModelIdentifier()
					.toLowerCase(Locale.ROOT).contains(model.toLowerCase(Locale.ROOT))).toList())
					.filter(found -> !found.isEmpty()).findFirst().orElse(List.of());
		}

		private Stream<EprelProduct> inGroups(Collection<String> eprelCategories) {
			return records.stream().filter(r -> eprelCategories == null || eprelCategories.contains(r.getProductGroup()));
		}
	}
}
