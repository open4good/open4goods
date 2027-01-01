package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.matching;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.product;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.record;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.service;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.vertical;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.open4goods.api.config.yml.EprelMatchingProperties;
import org.open4goods.api.services.EprelMatchMetrics;
import org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.FrozenEprelSearchService;
import org.open4goods.model.attribute.Attribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * GOU-5915: rakuten.com gives the EPREL registration number and the model number of the manufacturer in two raw
 * attributes, beside a catalogue model ({@code IPAD AIR 11}) that no rule can find in EPREL.
 */
class EprelMerchantReferenceMatchingTest {

	private static final String CODE = "EPREL CERTIFICATION CODE";
	private static final String MODEL_NUMBER = "NUMERO DE MODELE DU FABRICANT";
	private static final String TABLETS = "smartphonestablets20231669";
	private static final String DISPLAYS = "electronicdisplays";
	private static final String FRIDGES = "refrigeratingappliances2019";
	private static final String AIR_CONDITIONERS = "airconditioners";

	/** Synthetic records, after the Apple numbers of the card. */
	private static final List<EprelProduct> RECORDS = List.of(
			record("2400001", "Apple", "A3460", TABLETS, 1L),
			record("2400002", "Apple", "A3459", TABLETS, 2L),
			record("2400003", "Apple", "A3268", TABLETS, 3L),
			record("2400004", "Samsung", "SM-X520", TABLETS, 4L),
			record("2400005", "Apple", "A9999", FRIDGES, 5L),
			record("2400011", "Samsung", "SM-X520NZAAEUB", TABLETS, 11L),
			record("2400010", "Samsung", "SM-X620NZAAEUB", TABLETS, 10L),
			// One number registered as two models, and one model registered twice.
			record("2400006", "Apple", "A7777", TABLETS, 6L),
			record("2400007", "Apple", "A7777", TABLETS, 7L),
			record("2400008", "Apple", "A8888", TABLETS, 8L),
			record("2400009", "Apple", "A8888", TABLETS, 8L));

	private final ListAppender<ILoggingEvent> lines = new ListAppender<>();

	@BeforeEach
	void readTheLog() {
		log().setLevel(Level.INFO);
		lines.start();
		log().addAppender(lines);
	}

	@AfterEach
	void leaveTheLog() {
		log().detachAppender(lines);
		log().setLevel(null);
	}

	@Test
	void theRuleIsOffByDefault() {
		Product product = with(ipadAir(), CODE, "2400001");

		search(new EprelMatchingProperties(), product);

		assertNoMatch(product);
	}

	@Test
	void theEprelCodeGivesTheRecordAndKeepsTheCatalogueModel() {
		Product product = with(ipadAir(), CODE, "2400001");

		search(on(), product);

		assertMatched(product, "2400001");
		assertThat(product.model()).isEqualTo("IPAD AIR 11");
		assertThat(product.getAkaModels()).doesNotContain("A3460");
		assertThat(log("outcome=matched by=code", "eprel=2400001", "diverging=false")).hasSize(1);
	}

	@ParameterizedTest(name = "{0}")
	@CsvSource({ "https://eprel.ec.europa.eu/qr/2400001", "EPREL 2400001", "' 2400001 '" })
	void theEprelCodeIsReadInALinkOrALabel(String value) {
		Product product = with(ipadAir(), CODE, value);

		search(on(), product);

		assertMatched(product, "2400001");
	}

	@Test
	void theModelNumberAloneGivesTheRecord() {
		Product product = with(ipadAir(), MODEL_NUMBER, "A3268");

		search(on(), product);

		assertMatched(product, "2400003");
		assertThat(log("outcome=matched by=model", "eprel=2400003")).hasSize(1);
	}

	/** The 16 iPad Air of the card: right code (A3460), wrong number (A3459). */
	@Test
	void theEprelCodeWinsOverADivergingModelNumber() {
		Product product = with(with(ipadAir(), CODE, "2400001"), MODEL_NUMBER, "A3459");

		search(on(), product);

		assertMatched(product, "2400001");
		assertThat(log("by=code", "diverging=true")).hasSize(1);
	}

	@ParameterizedTest(name = "{0} = {1}: {2}")
	@CsvSource({
			CODE + ", 2400004, a code of another brand",
			CODE + ", 2400005, a code of another group",
			CODE + ", 2499999, a code EPREL does not hold",
			CODE + ", 1234, too short",
			CODE + ", 190198160706, a GTIN",
			CODE + ", A+++, no number",
			MODEL_NUMBER + ", SM-X520, a number of another brand",
			MODEL_NUMBER + ", A9999, a number of another group",
			MODEL_NUMBER + ", A7777, a number registered as two models",
			MODEL_NUMBER + ", IPAD, no digit" })
	void noOtherValueGivesAMatch(String attribute, String value, String reason) {
		Product product = with(ipadAir(), attribute, value);

		search(on(), product);

		assertNoMatch(product);
	}

	@Test
	void versionsOfOneModelGiveAMatchAndSeveralCodesNone() {
		Product versions = with(ipadAir(), MODEL_NUMBER, "A8888");
		Product codes = with(with(with(ipadAir(), CODE, "2400001"), CODE, "2400003"), MODEL_NUMBER, "A3268");

		search(on(), versions);
		search(on(), codes);

		assertThat(versions.getExternalIds().getEprel()).isIn("2400008", "2400009");
		assertNoMatch(codes);
		assertThat(log("outcome=several_models")).hasSize(1);
	}

	@Test
	void aRecordNamingAnotherGtinIsNotTaken() {
		EprelProduct other = record("2400001", "Apple", "A3460", TABLETS, 1L);
		other.setGtinIdentifier("0190198160799");
		Product product = with(ipadAir(), CODE, "2400001");

		service(on(), new FrozenEprelSearchService(List.of(other))).processProduct(vertical(TABLETS), product);

		assertNoMatch(product);
	}

	/** The 40 inch Sharp 40HF3765E carries the code of the 32 inch model of the range. */
	@ParameterizedTest(name = "{0}, {1}: {2}")
	@CsvSource(nullValues = "-", value = {
			"40, -, false",
			"40, 39.5, false",
			"'102 cm (40)', -, false",
			"-, -, true",
			"32, -, true",
			"31.5, -, true",
			"'80 cm', -, true",
			"40, 32, true" })
	void aCodeOfAnotherScreenSizeGivesNoMatch(String size, String otherSize, boolean matched) {
		EprelProduct television = record("2338545", "Sharp", "1T-C32HFx", DISPLAYS, 12L);
		television.setCategorySpecificAttributes(Map.of("diagonalInch", 32, "diagonalCm", 81.0));
		Product product = with(product("5905683273596", "SHARP", "40HF3765E", "TV Sharp 40HF3765E"), CODE, "2338545");
		if (size != null) {
			with(product, "DIAGONALE", size);
		}
		if (otherSize != null) {
			with(product, "TAILLE DE L'ECRAN", otherSize);
		}

		service(on(), new FrozenEprelSearchService(List.of(television))).processProduct(vertical(DISPLAYS), product);

		if (matched) {
			assertMatched(product, "2338545");
		}
		else {
			assertNoMatch(product);
		}
	}

	/** Tab A9 and Tab A9+ (GOU-5914): the code settles silent titles, and brings back no record they contradict. */
	@Test
	void theCodeDoesNotGiveTheOtherPlusSignModel() {
		EprelMatchingProperties on = matching(p -> {
			p.setMerchantReferences(true);
			p.setPlusSignGuard(true);
		});
		EprelProduct plain = record("2389229", "DOOGEE", "Tab A9", TABLETS, 13L);
		EprelProduct plus = record("2391869", "DOOGEE", "Tab A9+", TABLETS, 14L);
		Product contradicted = with(product("6923740268148", "DOOGEE", "TABA9", "Tablette Doogee Tab A9+ 64 Go"), CODE,
				"2389229");
		Product disagreeing = with(product("6923740268148", "DOOGEE", "TABA9", "Doogee Tab A9 64 Go",
				"Doogee Tab A9+ 64 Go"), CODE, "2391869");

		service(on, new FrozenEprelSearchService(List.of(plain))).processProduct(vertical(TABLETS), contradicted);
		service(on, new FrozenEprelSearchService(List.of(plain, plus))).processProduct(vertical(TABLETS), disagreeing);

		assertNoMatch(contradicted);
		assertMatched(disagreeing, "2391869");
	}

	/**
	 * The titles name two models and the code chooses. The final class of CUBECV40A++ is no "+" of its name (GOU-5957):
	 * a title with "A+" does not refuse its record. TOP92A is synthetic.
	 */
	@Test
	void theEnergyClassThatEndsAModelDoesNotRefuseTheCode() {
		EprelMatchingProperties on = matching(p -> {
			p.setMerchantReferences(true);
			p.setPlusSignGuard(true);
		});
		List<EprelProduct> records = List.of(
				record("375198", "FRIGELUX", "CUBECV40A++", "refrigeratingappliances2019", 15L),
				record("900040", "FRIGELUX", "TOP92A", "refrigeratingappliances2019", 16L));
		Product product = with(product("3541361311123", "Frigelux", "CONGELATEUR CUBE",
				"Frigelux - Congélateur Armoire Cubecv40a+", "Frigelux TOP92A - Blanc"), CODE, "375198");

		service(on, new FrozenEprelSearchService(records))
				.processProduct(vertical("refrigeratingappliances2019"), product);

		assertMatched(product, "375198");
	}

	@Test
	void aProductWithoutBrandGetsNoMatch() {
		Product product = with(ipadAir(), CODE, "2400001");
		product.getAttributes().getReferentielAttributes().remove(ReferentielKey.BRAND);

		search(on(), product);

		assertNoMatch(product);
	}

	@Test
	void theRecordAnotherCodeOfTheProductContradictsIsNotTaken() {
		// The model rule rejects one of the two codes, and the merchant names the record of the other one.
		Product product = with(product("8806095000001", "SAMSUNG", "SM-X620NZAAEUB", "Samsung Galaxy Tab"), CODE,
				"2400011");
		product.getAkaModels().add("SM-X520NZAAEUB");

		search(on(), product);

		assertNoMatch(product);
	}

	@Test
	void aMatchOfAnotherRuleIsKeptAndItsDivergenceLogged() {
		Product product = with(product("0194253000004", "APPLE", "A3268", "Apple iPad"), CODE, "2400001");
		Product agreeing = with(product("0194253000011", "APPLE", "A3268", "Apple iPad"), CODE, "2400003");

		search(on(), product);
		search(on(), agreeing);

		for (Product kept : List.of(product, agreeing)) {
			assertThat(kept.getExternalIds().getEprel()).isEqualTo("2400003");
			assertThat(kept.getDatasourceCodes()).doesNotContainKey(Product.EPREL_MERCHANT_REFERENCE_CODE);
		}
		assertThat(log("outcome=kept_other")).singleElement().asString().contains("eprel=2400003", "2400001");
	}

	@Test
	void aMatchOfAnotherRuleTakesThePlaceOfTheMerchantReference() {
		Product product = with(ipadAir(), CODE, "2400001");
		search(on(), product);

		product.getAkaModels().add("A3268");
		search(on(), product);

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2400003");
		assertThat(product.getDatasourceCodes()).doesNotContainKey(Product.EPREL_MERCHANT_REFERENCE_CODE);
	}

	@Test
	void theUnitOfASplitSystemSoldAloneDoesNotTakeTheSet() {
		FrozenEprelSearchService sets = new FrozenEprelSearchService(
				List.of(record("2100001", "Daikin", "FTXM25R / RXM25R", AIR_CONDITIONERS, 1L)));
		Product indoor = with(product("4548848000001", "DAIKIN", "PERFERA 25",
				"Daikin Perfera unité intérieure seule FTXM25R"), CODE, "2100001");
		Product set = with(product("4548848000018", "DAIKIN", "PERFERA 25",
				"Daikin Perfera FTXM25R RXM25R 2,5 kW"), CODE, "2100001");

		for (Product product : List.of(indoor, set)) {
			service(on(), sets).processProduct(vertical(AIR_CONDITIONERS), product);
		}

		assertThat(indoor.getExternalIds().getEprel()).isNull();
		assertThat(set.getExternalIds().getEprel()).isEqualTo("2100001");
	}

	@Test
	void aNewMerchantCodeStartsTheSearchAgainAtOnce() {
		VerticalConfig vertical = vertical(TABLETS);
		Product product = ipadAir();
		EprelCompletionService on = service(on(), new FrozenEprelSearchService(RECORDS));
		on.processProduct(vertical, product);
		assertThat(on.shouldProcess(vertical, product)).isFalse();

		with(product, CODE, "2499999");
		assertThat(on.shouldProcess(vertical, product)).isTrue();
		on.processProduct(vertical, product);
		assertThat(on.shouldProcess(vertical, product)).as("searched once per value").isFalse();

		with(product, MODEL_NUMBER, "A3268");
		assertThat(on.shouldProcess(vertical, product)).isTrue();
		on.processProduct(vertical, product);
		assertMatched(product, "2400003");
	}

	@Test
	void turningTheRuleOnLeavesTheProductsWithoutMerchantReferenceAlone() {
		VerticalConfig vertical = vertical(TABLETS);
		Product without = ipadAir();
		Product with = with(ipadAir(), CODE, "2400001");
		search(new EprelMatchingProperties(), without);
		search(new EprelMatchingProperties(), with);

		EprelCompletionService on = service(on(), new FrozenEprelSearchService(RECORDS));

		assertThat(on.shouldProcess(vertical, without)).isFalse();
		assertThat(on.shouldProcess(vertical, with)).isTrue();
	}

	private static void search(EprelMatchingProperties matching, Product product) {
		service(matching, new FrozenEprelSearchService(RECORDS)).processProduct(vertical(TABLETS), product);
	}

	private static Product ipadAir() {
		return product("0190198160706", "APPLE", "IPAD AIR 11", "Apple iPad Air 11 pouces 128 Go Wi-Fi Bleu");
	}

	/** Adds the value as the aggregation stores a raw attribute: under its normalised name, with its source. */
	static Product with(Product product, String name, String value) {
		ProductAttribute attribute = product.getAttributes().getAll().computeIfAbsent(name, key -> {
			ProductAttribute created = new ProductAttribute();
			created.setName(key);
			return created;
		});
		attribute.addSourceAttribute(new SourcedAttribute(new Attribute(name, value, "fr"),
				attribute.getSource().isEmpty() ? "rakuten.com" : "merchant" + attribute.getSource().size() + ".com"));
		return product;
	}

	static EprelMatchingProperties on() {
		return matching(p -> p.setMerchantReferences(true));
	}

	private static void assertMatched(Product product, String number) {
		assertThat(product.getExternalIds().getEprel()).isEqualTo(number);
		assertThat(product.getEprelDatas().getEprelRegistrationNumber()).isEqualTo(number);
		assertThat(product.getDatasourceCodes()).containsEntry(Product.EPREL_MERCHANT_REFERENCE_CODE,
				Long.valueOf(number));
	}

	private static void assertNoMatch(Product product) {
		assertThat(product.getExternalIds().getEprel()).isNull();
		assertThat(product.getEprelDatas()).isNull();
		assertThat(product.getDatasourceCodes()).doesNotContainKey(Product.EPREL_MERCHANT_REFERENCE_CODE);
	}

	private List<String> log(String... parts) {
		return lines.list.stream().map(ILoggingEvent::getFormattedMessage)
				.filter(line -> List.of(parts).stream().allMatch(line::contains)).toList();
	}

	private static Logger log() {
		return (Logger) LoggerFactory.getLogger(EprelMatchMetrics.MERCHANT_REFERENCE_LOGGER);
	}
}
