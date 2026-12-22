package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.matching;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.product;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.vertical;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;
import org.open4goods.api.config.yml.EprelMatchingProperties;
import org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.FrozenEprelSearchService;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Deterministic smartphone references of the EPREL lever 9 (GOU-4047): the 7 cases of the GOU-4025 trial (§4).
 *
 * <p>Catalogue inputs (brand, MODEL, alternate models, offer titles) are read in {@code products-moustik} (prod,
 * connector, 09/12/2026). EPREL records are read in {@code eprel-products} (prod, connector, 09/12/2026): the
 * records of the trial and every sibling model of the same prefix ({@code Note 56}, {@code V Max}, {@code KINGKONG},
 * {@code SM-S948}…);
 * records marked synthetic stand for the variants a rule must tell apart.
 */
class EprelSmartphoneReferenceMatchingTest {

	private static final String SMARTPHONES = "smartphonestablets20231669";
	private static final String DISPLAYS = "electronicdisplays";

	private static final Instant NOW = Instant.parse("2026-12-22T03:00:00Z");

	/** Samsung records the alias table gives (prod, connector, 22/12/2026), read by the tests of GOU-4854. */
	private static final List<EprelProduct> ALIASED_RECORDS = List.of(
			record("2302932", "Samsung", "SM-A166B/DS", SMARTPHONES),
			record("2302934", "Samsung", "SM-A165F/DSB", SMARTPHONES),
			record("2339790", "Samsung", "SM-S931B/DS", SMARTPHONES),
			record("2339793", "Samsung", "SM-S936B/DS", SMARTPHONES));

	private static VerticalsConfigService realVerticals;

	@BeforeAll
	static void loadRealVerticals() {
		realVerticals = new VerticalsConfigService(new SerialisationService(), Mockito.mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver());
	}

	private static final List<EprelProduct> RECORDS = List.of(
			record("2785606", "CUBOT", "KINGKONG Dura", SMARTPHONES),
			record("2400666", "CUBOT", "KINGKONG ES", SMARTPHONES),
			record("2418359", "CUBOT", "KINGKONG ES 3", SMARTPHONES),
			record("2758714", "CUBOT", "KINGKONG ES 5", SMARTPHONES),
			record("2399602", "CUBOT", "KINGKONG 8", SMARTPHONES),
			record("2469204", "DOOGEE", "Note 56", SMARTPHONES),
			record("2469206", "DOOGEE", "Note 56 Pro", SMARTPHONES),
			record("2469208", "DOOGEE", "Note 56 Plus", SMARTPHONES),
			record("2502884", "DOOGEE", "Note56 X", SMARTPHONES),
			record("2884732", "DOOGEE", "Note56X Plus", SMARTPHONES),
			record("2761582", "DOOGEE", "Note56 Lite", SMARTPHONES),
			record("2724829", "Anyreal", "Note56 Plus", SMARTPHONES),
			record("2453452", "DOOGEE", "V Max Play", SMARTPHONES),
			record("2406230", "DOOGEE", "V Max Plus", SMARTPHONES),
			record("2406205", "DOOGEE", "V Max Pro", SMARTPHONES),
			record("2623336", "DOOGEE", "V Max 2", SMARTPHONES),
			record("2402609", "ulefone", "Armor X16", SMARTPHONES),
			record("2284559", "Samsung", "SM-F966B/DS", SMARTPHONES),
			record("2488593", "Samsung", "SM-S948B/DS", SMARTPHONES),
			record("2526633", "Samsung", "SM-A576B/DS", SMARTPHONES),
			// Synthetic: a single SIM record beside the dual SIM one, and a model registered without /DS only.
			record("900801", "Samsung", "SM-S948B", SMARTPHONES),
			record("900802", "Samsung", "SM-A175B", SMARTPHONES),
			// Synthetic: a code and a commercial name registered in another EPREL group only.
			record("900803", "Samsung", "SM-X999B/DS", DISPLAYS),
			record("900804", "DOOGEE", "V Max Ultra", DISPLAYS));

	@Test
	void cubotKingkongDuraIsTheCommercialNameAfterTheBrand() {
		Product product = product("6221300289474", "CUBOT", "5000MAHX2",
				"CUBOT KingKong Dura Smartphone - 128Go - 5000mAhx2 - 6.88 120Hz - Caméra 64MP - NFC/GPS - Vert");

		complete(product, SMARTPHONES, matching(p -> {
		}));

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2785606");
		assertThat(product.model()).isEqualTo("5000MAHX2");
	}

	@Test
	void doogeeNote56PlusIsNotNote56AndTheStoreBrandNamesDoogee() {
		Product product = product("6942654900418", "DOOGEE OFFICIAL STORE", "56---",
				"Téléphones Portables DOOGEE Note 56 Plus, Android 16 , 48 Go + 256 Go/2 To, 6150 mAh & 6,56 HD+, 50 MP, "
						+ "4G Double SIM Gratuits Débloqués",
				"Téléphones Portables DOOGEE Note 56 Plus, Android 16 , 48 Go + 256 Go/2 To, 6150 mAh & 6,56 HD+, 50 MP, "
						+ "4G Double SIM Gratuits Débloqués violet");

		assertThat(complete(product, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isEqualTo("2469208");
	}

	@Test
	void ulefoneArmorX16IsNamedByThreeTitlesOfSeven() {
		Product product = product("6975326660570", "ULEFONE", "ULEARX16DA",
				"Ulefone Armor X16 128GB/6GB Dual SIM Sand Dune",
				"Smartphone Ulefone Armor X16 6,52\" Mediatek Helio G35 6 Gb Ram 128 Gb Sable",
				"Smartphone - ULEFONE - ULEARX16DA - 652 - 6 Go RAM - 128 Go - Résistant à leau",
				"Smartphone - ULEFONE - ULEARX16DA - 6,52\" - 6 Go RAM - 128 Go - Résistant à l'eau",
				"Smartphone - - ULEARX16DA - 6,52\" - 6 Go RAM - 128 Go - Résistant à l'eau",
				"Smartphone - ULEFONE - ULEARX16DA - 6 52 - 6 Go RAM - 128 Go - Résistant à leau",
				"Ulefone Armor X16 128gb/6gb Dual Sim Sand Dune");
		product.getAkaModels().add("MS2 DIGITAL");

		assertThat(complete(product, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isEqualTo("2402609");
	}

	@Test
	void doogeeVMaxPlayHasNoDigitAndIsNotVMaxPlus() {
		Product product = product("6923740273678", "DOOGEE", "PLAY-6.78-36GO",
				"Smartphone Incassable D00GEE V Max Play - 20500mAh/45W 6.72” FHD+ Smartphone Robuste Android 15 - "
						+ "36Go+512Go - 200MP+32MP - Noir",
				"Smartphone - DOOGEE - V MAX PLAY - 6.78 - 200MP - 20500mAh - Android 15 - IP68 - 5G",
				"Telephone Robustee DOOGEE V MAX PLAY-6.78-36Go+512Go-200MP-20500mAh-Android 15 Smartphon "
						+ "Incassable-IP68-Double SIM 5G-Noir",
				"Smartphone Incassable DOOGEE V Max Play - 20500mAh/45W 6.72” FHD+ Smartphone Robuste Android 15 - "
						+ "36Go+512Go - 200MP+32MP - Noir");
		product.getAkaModels().addAll(List.of("INCASSABLE-IP68-DOUBLE", "512GO-200MP-20500MAH-ANDROID",
				"20500MAH/45W", "PLAY-6.78-36GO", "D00GEE"));

		assertThat(complete(product, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isEqualTo("2453452");
	}

	@Test
	void note56PlusIsNotMatchedToNote56WhenItsRecordIsMissing() {
		Product product = product("6942654900418", "DOOGEE", "56---", "DOOGEE Note 56 Plus, Android 16, 256 Go");
		List<EprelProduct> withoutPlus = RECORDS.stream()
				.filter(record -> !"2469208".equals(record.getEprelRegistrationNumber())).toList();

		// The title rule (GOU-3283) reads "Plus" too in the smartphone group (GOU-4056): Note 56 is kept by neither.
		EprelTitleReferenceMatchingTest.service(matching(p -> {
		}), new FrozenEprelSearchService(withoutPlus)).processProduct(vertical(SMARTPHONES), product);

		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	@Test
	void note56FollowedByAQuantityIsNote56() {
		Product product = product("6942654900401", "DOOGEE", "NOTE56", "DOOGEE Note 56 128Go noir");

		assertThat(complete(product, SMARTPHONES, matching(p -> p.setTitleReferences(false))).getExternalIds()
				.getEprel()).isEqualTo("2469204");
	}

	@Test
	void plainNumberAfterTheNameIsPartOfIt() {
		Product product = product("6221300289400", "CUBOT", "ES4", "CUBOT KingKong ES 4 Smartphone 128Go");

		assertThat(complete(product, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
	}

	@Test
	void severalCommercialNamesGiveNoMatch() {
		Product product = product("6923740273600", "DOOGEE", "VMAX", "DOOGEE V Max Play - 20500mAh",
				"DOOGEE V Max Pro - 22000mAh");

		assertThat(complete(product, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
	}

	@Test
	void anotherBrandDoesNotTakeTheCommercialName() {
		Product blackview = product("6931548300001", "BLACKVIEW", "X16", "Blackview Armor X16 128GB");
		Product ulefone = product("6975326660001", "ULEFONE", "VMAX", "Smartphone DOOGEE V Max Play 20500mAh");

		assertThat(complete(blackview, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
		assertThat(complete(ulefone, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
	}

	@Test
	void accessoryTitleNamesNoPhone() {
		Product product = product("6923740273601", "DOOGEE", "COQUE", "Coque pour DOOGEE V Max Play - noir");

		assertThat(complete(product, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
	}

	@Test
	void commercialNameOfAnotherEprelGroupIsNotRead() {
		Product inDisplays = product("6923740273602", "DOOGEE", "VMAXU", "DOOGEE V Max Ultra - 22000mAh");
		Product inSmartphones = product("6923740273602", "DOOGEE", "VMAXU", "DOOGEE V Max Ultra - 22000mAh");

		assertThat(complete(inDisplays, DISPLAYS, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
		assertThat(complete(inSmartphones, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
	}

	@Test
	void samsungFold7CodeGivesTheDualSimRecordButNotUnderAnotherBrand() {
		String[] titles = { "Samsung Galaxy Z Fold7 5g 12 Go/256 Go Bleu (blue Shadow) Double Sim Sm-f966b",
				"Samsung Galaxy Z Fold7 20,3 cm (8\") Android 16.0 5G 12 Go 256 Go 4400 mAh Bleu" };
		// Catalogue brand of 8806097424413: a marketplace seller (axis 5.2), the brand check is kept.
		Product wrongBrand = product("8806097424413", "MULAN COSMETIC", "SM-F966BDBBEUE", titles);
		Product samsung = product("8806097424413", "SAMSUNG", "SM-F966BDBBEUE", titles);
		samsung.getAkaModels().addAll(List.of("TECHCARRE4", "GO/256", "SM-F966B"));

		assertThat(complete(wrongBrand, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
		assertThat(complete(samsung, SMARTPHONES, matching(p -> p.setReferenceSuffixes(false)))
				.getExternalIds().getEprel()).isEqualTo("2284559");
	}

	@Test
	void samsungS948WithoutRegionLetterIsTheEuropeanDualSimRecord() {
		Product product = product("8033779085673", "SAMSUNG", "SM-S948",
				"Samsung Galaxy S26 Ultra SM-S948 Smartphone 6.9 12/256GB 5G Sky Blue TIM");

		complete(product, SMARTPHONES, matching(p -> {
		}));

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2488593");
		assertThat(product.model()).isEqualTo("SM-S948");
	}

	@Test
	void samsungA57CodeGivesItsRecordButNotUnderAMarketplaceBrand() {
		String[] titles = { "Samsung galaxy a57 sm-a576 5g 8/256 Go bleu marine", "Samsung Galaxy A57 5G" };
		Product wrongBrand = product("8806099028244", "SUPERMERCHANTPL", "SM-A576BDBDEUE", titles);
		Product samsung = product("8806099028244", "SAMSUNG", "SM-A576BDBDEUE", titles);
		samsung.getAkaModels().add("SM-A576");

		assertThat(complete(wrongBrand, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
		assertThat(complete(samsung, SMARTPHONES, matching(p -> p.setReferenceSuffixes(false)))
				.getExternalIds().getEprel()).isEqualTo("2526633");
	}

	@Test
	void samsungModelRegisteredWithoutDualSimSuffixIsFound() {
		Product product = product("8806095000001", "SAMSUNG", "SM-A175BZKUEUB", "Samsung Galaxy A17 SM-A175B");

		// The title rule (GOU-3283) reads SM-A175B too: turned off, the match is the Samsung code's.
		assertThat(complete(product, SMARTPHONES, matching(p -> {
			p.setReferenceSuffixes(false);
			p.setTitleReferences(false);
		})).getExternalIds().getEprel()).isEqualTo("900802");
	}

	@Test
	void otherSamsungRegionIsNotTheEuropeanRecord() {
		Product product = product("8806095000002", "SAMSUNG", "SM-A576UZKAXAA", "Samsung Galaxy A57 SM-A576U");

		assertThat(complete(product, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
	}

	@Test
	void severalSamsungCodesGiveNoMatch() {
		Product product = product("8806095000003", "SAMSUNG", "SM-S948", "Samsung Galaxy S26 Ultra SM-S948",
				"Samsung Galaxy A57 SM-A576B");

		assertThat(complete(product, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
	}

	@Test
	void otherEprelGroupIsLeftToTheOtherRules() {
		Product inDisplays = product("8806095000004", "SAMSUNG", "SM-X999BZKAEUB", "Samsung SM-X999B");
		Product inSmartphones = product("8806095000004", "SAMSUNG", "SM-X999BZKAEUB", "Samsung SM-X999B");

		// The suffix rule (GOU-3282) reads Samsung codes in every group: off, this rule alone is read.
		assertThat(complete(inDisplays, DISPLAYS, matching(p -> p.setReferenceSuffixes(false))).getExternalIds()
				.getEprel()).isNull();
		assertThat(complete(inSmartphones, SMARTPHONES, matching(p -> p.setReferenceSuffixes(false)))
				.getExternalIds().getEprel()).isNull();
	}

	@Test
	void switchOffLeavesTheReferencesUnread() {
		Product product = product("8033779085673", "SAMSUNG", "SM-S948", "Samsung Galaxy S26 Ultra SM-S948");

		assertThat(complete(product, SMARTPHONES, matching(p -> p.setSmartphoneReferences(false))).getExternalIds()
				.getEprel()).isNull();
	}

	@Test
	void switchChangesTheSignatureOfSmartphonesOnly() {
		Product product = product("8033779085673", "SAMSUNG", "SM-S948", "Samsung Galaxy S26 Ultra SM-S948");
		EprelCompletionService on = service(matching(p -> {
		}));
		EprelCompletionService off = service(matching(p -> p.setSmartphoneReferences(false)));

		assertThat(on.searchSignature(vertical(SMARTPHONES), product))
				.isNotEqualTo(off.searchSignature(vertical(SMARTPHONES), product));
		assertThat(on.searchSignature(vertical(DISPLAYS), product))
				.isEqualTo(off.searchSignature(vertical(DISPLAYS), product));
	}

	@Test
	void samsungCodeIsSeriesDigitsAndRegion() {
		assertThat(SmartphoneReferenceMatcher.samsungCode(List.of("SM-F966BDBBEUE")).model()).isEqualTo("SM-F966B");
		assertThat(SmartphoneReferenceMatcher.samsungCode(List.of("Double Sim Sm-f966b")).model())
				.isEqualTo("SM-F966B");
		assertThat(SmartphoneReferenceMatcher.samsungCode(List.of("Galaxy S26 Ultra SM-S948 Smartphone")).model())
				.isEqualTo("SM-S948B");
		assertThat(SmartphoneReferenceMatcher.samsungCode(List.of("SM-S9480 Chine")).matched())
				.as("four digits are no European code").isFalse();
		assertThat(SmartphoneReferenceMatcher.samsungCode(List.of("SM-A576", "SM-A576BDBDEUE")).model())
				.isEqualTo("SM-A576B");
	}

	/** Titles, model and alternate models of the two A16 5G of GOU-4854 (prod, connector, 22/12/2026). */
	private static Product a16FiveG(String gtin) {
		if ("8806095781853".equals(gtin)) {
			return withModels(product(gtin, "SAMSUNG", "SM-A165F/DSB",
					"Samsung Galaxy A16 5g 4 Go/128 Go Vert (light Green) Double Sim Sm-a166",
					"Téléphone - SAMSUNG - A16 5G - 128 Go - 4 Go RAM - Vert - Écran 6.7 pouces",
					"Smartphone A16 5G 128GB 4GB RAM Light Green EU", "Galaxy A16 5G 128 Go - Vert - Débloqué",
					"Smartphone Samsung A16 5G 128GB 4GB RAM Light Green EU", "Samsung Galaxy A16 5G", "Galaxy A16 5G",
					"Samsung Galaxy A16 5G 17 cm (6.7\") Double SIM hybride USB Type-C 4 Go 128 Go 5000 mAh Vert"),
					"SMA166128GREEN", "GO/128", "SM-A166");
		}
		return withModels(product(gtin, "SAMSUNG", "SM-A165F/DSB", "Galaxy A16 5G 128 Go - Gris - Débloqué",
				"Samsung Galaxy A16 5g 17 Cm (6.7\") Double Sim Hybride Usb Type-c 4 Go 128 Go 5000 Mah Gris",
				"Téléphone - SAMSUNG - Galaxy A16 5G - 6.7 pouces - 128 Go - IP54 Résistant à leau et à la poussière",
				"Samsung Galaxy A 4Go/128Go - Gris", "Samsung Galaxy A16 5g 4go/128go Gris (light Gray) Double Sim Sm-a166",
				"Samsung Galaxy A16 5G", "Galaxy A16 5G"), "SM-A165F/DS", "SMA166128GREY", "SM-A166");
	}

	/**
	 * GOU-4854: the A16 4G code learned by an A16 5G gives way to its titles, at the next batch and not at its refresh
	 * day, with or without the conflicting code guard (off in prod). A feed giving {@code SM-A165F/DS}, the start of
	 * the 4G model, or that model itself, does not bring the 4G record back.
	 */
	@ParameterizedTest
	@CsvSource({ "8806095781853,true", "8806095781853,false", "8806095795768,true", "8806095795768,false" })
	void titlesNamingAnotherModelOutweighTheCodeOfTheProduct(String gtin, boolean guard) throws Exception {
		Product a16 = attachedTo("2302934", a16FiveG(gtin));

		assertThat(batch(a16, 1, guard)).as("searched again at once").isTrue();
		assertThat(a16.getExternalIds().getEprel()).isEqualTo("2302932");
		assertThat(a16.model()).isNotEqualTo("SM-A165F/DSB");
		assertThat(a16.getAkaModels()).doesNotContain("SM-A165F/DSB");

		a16.addModel("SM-A165F/DS");
		assertThat(batch(a16, 2, guard)).as("nothing contradicted: back to the refresh days").isFalse();
		batch(a16, 73, guard);
		assertThat(a16.getExternalIds().getEprel()).isEqualTo("2302932");
		assertThat(a16.model()).isNotEqualTo("SM-A165F/DSB");

		a16.addModel("SM-A165F/DSB");
		batch(a16, 74, guard);
		assertThat(a16.getExternalIds().getEprel()).isEqualTo("2302932");
		assertThat(a16.model()).isNotEqualTo("SM-A165F/DSB");
		assertThat(a16.getAkaModels()).doesNotContain("SM-A165F/DSB");
	}

	/** GOU-4854: a matching code, mixed titles or a single voting title contradict nothing. */
	@Test
	void codeIsKeptWithoutUnanimousTitles() throws Exception {
		Product a16FourG = product("8056735029047", "SAMSUNG", "SM-A165F/DSB",
				"Smartphone Samsung Galaxy A16 4G 128 Go Noir noir", "Smartphone galaxy a16 4G 128GB 4GB Couleur Grise");
		Product mixed = withModels(product("8806097044369", "SAMSUNG", "SM-S936B/DS",
				"Smartphone Samsung galaxy s25 rose 6.7 pouces RAM 12 Go stockage 512 Go",
				"Smartphone galaxy s25 rose 6.7 pouces RAM 12 Go stockage 512 Go", "Samsung Galaxy s25+ 512 Go Rouge",
				"Samsung Galaxy S25+ SM-S936B/DS"), "SM-S936B", "GO/512", "SM-S936BZRGEUE");
		Product oneVote = product("8806095781853", "SAMSUNG", "SM-A165F/DSB", "Samsung Galaxy A16 5G",
				"Samsung Galaxy A 4Go/128Go - Gris");

		assertUnchanged(attachedTo("2302934", a16FourG));
		assertUnchanged(attachedTo("2339793", mixed));
		assertUnchanged(attachedTo("2302934", oneVote));
	}

	/** GOU-4854: the GTIN of the EPREL record proves the model, whatever the titles say. */
	@Test
	void codeProvedByTheGtinIsKept() throws Exception {
		Product a16 = attachedTo("2302934", a16FiveG("8806095781853"));
		EprelProduct sameGtin = record("2302934", "Samsung", "SM-A165F/DSB", SMARTPHONES);
		sameGtin.setNumericGtin(8806095781853L);
		sameGtin.setGtinIdentifier("8806095781853");
		a16.setEprelDatas(sameGtin);

		assertUnchanged(a16);
	}

	private static void assertUnchanged(Product product) throws Exception {
		String eprel = product.getExternalIds().getEprel();
		String model = product.model();
		assertThat(batch(product, 1, false)).as("not searched before its refresh day").isFalse();
		assertThat(product.getExternalIds().getEprel()).isEqualTo(eprel);
		assertThat(product.model()).isEqualTo(model);
		if (product.getEprelDatas().getNumericGtin() == null) {
			batch(product, 73, false);
			assertThat(product.getExternalIds().getEprel()).isEqualTo(eprel);
			assertThat(product.model()).isEqualTo(model);
		}
	}

	private static Product withModels(Product product, String... akaModels) {
		product.getAkaModels().addAll(List.of(akaModels));
		product.getAkaBrands().put("cdiscount.com", product.brand());
		return product;
	}

	private static Product attachedTo(String number, Product product) {
		product.setEprelDatas(ALIASED_RECORDS.stream().filter(r -> number.equals(r.getEprelRegistrationNumber()))
				.findFirst().orElseThrow());
		product.getExternalIds().setEprel(number);
		product.getDatasourceCodes().put(EprelCompletionService.EPREL_DS_NAME, NOW.toEpochMilli());
		return product;
	}

	/** One batch, {@code hours} after {@link #NOW}: the EPREL completion when due, then the real aggregation. */
	private static boolean batch(Product product, long hours, boolean conflictingCodeGuard) throws Exception {
		VerticalConfig smartphones = realVerticals.getConfigById("smartphones");
		EprelCompletionService service = EprelCuratedMatchReversibilityTest.service(
				matching(p -> p.setConflictingCodeGuard(conflictingCodeGuard)), NOW.plusSeconds(hours * 3600),
				new PrefixEprelSearchService(ALIASED_RECORDS));
		boolean searched = service.process(smartphones, product);
		product.setVertical(smartphones.getId());
		EprelCuratedMatchReversibilityTest.aggregation().onProduct(product, smartphones);
		return searched;
	}

	/** The frozen search, plus the exact search of long names and the prefix search of the real one. */
	static class PrefixEprelSearchService extends FrozenEprelSearchService {

		private final List<EprelProduct> records;

		PrefixEprelSearchService(List<EprelProduct> records) {
			super(records);
			this.records = records;
		}

		@Override
		public List<EprelProduct> search(String gtin, List<String> models, Collection<String> eprelCategories) {
			return Stream.<Supplier<List<EprelProduct>>>of(
					() -> records.stream().filter(r -> gtin.equals(r.getGtinIdentifier())).toList(),
					() -> first(models, model -> searchByExactModel(model, eprelCategories)),
					() -> super.search(gtin, models, eprelCategories),
					() -> first(models, model -> model.length() < 7 ? List.of()
							: records.stream().filter(r -> r.getModelIdentifier().toLowerCase(Locale.ROOT)
									.startsWith(model.toLowerCase(Locale.ROOT))).toList()))
					.map(Supplier::get).filter(results -> !results.isEmpty()).findFirst().orElse(List.of());
		}

		private static List<EprelProduct> first(List<String> models, Function<String, List<EprelProduct>> search) {
			return models.stream().map(search).filter(results -> !results.isEmpty()).findFirst().orElse(List.of());
		}
	}

	private static Product complete(Product product, String eprelGroup, EprelMatchingProperties matching) {
		service(matching).processProduct(vertical(eprelGroup), product);
		return product;
	}

	private static EprelCompletionService service(EprelMatchingProperties matching) {
		return EprelTitleReferenceMatchingTest.service(matching, new FrozenEprelSearchService(RECORDS));
	}

	private static EprelProduct record(String number, String supplier, String model, String group) {
		return EprelTitleReferenceMatchingTest.record(number, supplier, model, group, Long.valueOf(number));
	}
}
