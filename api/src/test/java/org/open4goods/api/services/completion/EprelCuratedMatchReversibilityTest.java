package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.open4goods.api.services.completion.EprelCuratedMatchTableTest.HEADER;
import static org.open4goods.api.services.completion.EprelCuratedMatchTableTest.airConditionerLine;
import static org.open4goods.api.services.completion.EprelCuratedMatchTableTest.line;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.matching;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.product;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.vertical;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.EprelMatchingProperties;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.api.services.aggregation.services.realtime.AttributeRealtimeAggregationService;
import org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.FrozenEprelSearchService;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.util.ProductModelCandidateHelper;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.eprelservice.service.EprelSearchService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import ch.qos.logback.classic.Level;

/**
 * A match from the curated table is reversible (GOU-4195): the batch chain, completion then the real
 * {@link AttributeRealtimeAggregationService} with the {@code smartphones} vertical of the classpath, keeps a table
 * match counted {@code byTable} while the entry stays, and removes the record, the trace and the model learned from
 * it once the table is off or the entry left it. Before GOU-4195, the aggregation added the record model to the
 * product, and the rule by model found the record again before the table (GOU-4194). The model an entry shows on a
 * product without model follows the same path, on the {@code air-conditioner} vertical (GOU-5429).
 */
class EprelCuratedMatchReversibilityTest {

	private static final String SMARTPHONES = "smartphonestablets20231669";
	private static final String AIR_CONDITIONERS = "airconditioners";
	private static final String BOSCH = "8000001592230";
	private static final Instant NOW = Instant.parse("2026-12-09T03:00:00Z");
	private static final long DAY = 24 * 3600;

	/** Records of the GOU-4025 trial (prod connector, 08/12/2026). */
	private static final List<EprelProduct> RECORDS = List.of(
			EprelTitleReferenceMatchingTest.record("2725484", "HONOR", "MRK-NX1", SMARTPHONES, 2725484L),
			EprelTitleReferenceMatchingTest.record("2284559", "Samsung", "SM-F966B/DS", SMARTPHONES, 2284559L),
			EprelTitleReferenceMatchingTest.record("1339769", "Bosch", "7733701735", AIR_CONDITIONERS, 1339769L),
			EprelTitleReferenceMatchingTest.record("1339770", "Bosch", "7733701736", AIR_CONDITIONERS, 1339770L));

	private static VerticalsConfigService realVerticals;

	@TempDir
	Path dir;

	private Path table;
	private Path withoutHonor;

	@BeforeAll
	static void loadRealVerticals() {
		realVerticals = new VerticalsConfigService(new SerialisationService(),
				Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
	}

	@BeforeEach
	void writeTables() throws IOException {
		String honor = line("", "HONOR", "600 Smart", "2725484", "https://example.org/honor", "2026-12-08", "CTO", "QA");
		String fold7 = line("8806097424413", "", "", "2284559", "https://example.org/fold7", "2026-12-08", "CTO", "QA");
		table = Files.writeString(dir.resolve("table.csv"), String.join("\n", HEADER, honor, fold7) + "\n");
		withoutHonor = Files.writeString(dir.resolve("without-honor.csv"), String.join("\n", HEADER, fold7) + "\n");
	}

	@Test
	void tableOffRemovesTheMatchTheTraceAndTheLearnedModel() throws Exception {
		Product honor = honor();

		batch(on(table), honor, 0);
		assertMatchedByTable(honor);

		batch(on(table), honor, 3);
		assertMatchedByTable(honor);

		batch(off(table), honor, 6);
		assertWithoutTableMatch(honor);

		batch(off(table), honor, 15);
		assertWithoutTableMatch(honor);

		batch(on(table), honor, 16);
		assertMatchedByTable(honor);
	}

	@Test
	void entryLeavingTheTableRemovesTheMatchTheTraceAndTheLearnedModel() throws Exception {
		Product honor = honor();

		batch(on(table), honor, 0);
		batch(on(table), honor, 3);
		assertMatchedByTable(honor);

		batch(on(withoutHonor), honor, 6);
		assertWithoutTableMatch(honor);

		batch(on(withoutHonor), honor, 15);
		assertWithoutTableMatch(honor);
	}

	@Test
	void entryChangingItsNumberReplacesTheMatch() throws Exception {
		Product honor = honor();
		batch(on(table), honor, 0);
		batch(on(table), honor, 3);

		Path changed = Files.writeString(dir.resolve("changed.csv"), String.join("\n", HEADER,
				line("", "HONOR", "600 Smart", "2284559", "https://example.org/honor", "2026-12-08", "CTO", "QA"))
				+ "\n");
		batch(on(changed), honor, 6);

		assertThat(honor.getExternalIds().getEprel()).isEqualTo("2284559");
		assertThat(honor.getDatasourceCodes()).containsEntry(EprelCompletionService.CURATED_MATCH_CODE, 2284559L);
		assertThat(modelsOf(honor)).as("the model learned from the former record is gone")
				.doesNotContain("MRK-NX1");
	}

	@Test
	void modelCarriedByTheOffersKeepsItsMatchWithTheTableOff() throws Exception {
		Product honor = withMerchantBrand(product("6942785104648", "HONOR", "MRK-NX1", "Honor 600 Smart 5G MRK-NX1"));

		batch(on(table), honor, 0);
		batch(off(table), honor, 3);

		assertThat(honor.getExternalIds().getEprel()).isEqualTo("2725484");
		assertThat(honor.getDatasourceCodes()).doesNotContainKey(EprelCompletionService.CURATED_MATCH_CODE);
		assertThat(honor.model()).isEqualTo("MRK-NX1");
	}

	@Test
	void gtinMatchKeepsItsMatchWithTheTableOff() throws Exception {
		EprelProduct byGtin = EprelTitleReferenceMatchingTest.record("2725484", "HONOR", "MRK-NX1", SMARTPHONES,
				2725484L);
		byGtin.setGtinIdentifier("6942785100000");
		byGtin.setNumericGtin(6942785100000L);
		Product honor = honor();

		service(on(table), NOW, new ByGtinEprelSearchService(byGtin)).processProduct(vertical(SMARTPHONES), honor);
		aggregate(honor);
		service(off(table), NOW.plusSeconds(3 * DAY), new ByGtinEprelSearchService(byGtin))
				.processProduct(vertical(SMARTPHONES), honor);
		aggregate(honor);

		assertThat(honor.getExternalIds().getEprel()).isEqualTo("2725484");
		assertThat(honor.getDatasourceCodes()).doesNotContainKey(EprelCompletionService.CURATED_MATCH_CODE);
		assertThat(modelsOf(honor)).as("the GTIN proves the record model").contains("MRK-NX1");
	}

	@Test
	void marketplaceBrandMatchIsRemovedWithTheTableOff() throws Exception {
		// Galaxy Z Fold7 under a marketplace brand: neither the rules nor GOU-4047 match it (GOU-4025 trial).
		Product fold7 = withMerchantBrand(product("8806097424413", "MULAN COSMETIC", "SM-F966BDBBEUE",
				"Samsung Galaxy Z Fold7 5g 12 Go/256 Go Bleu (blue Shadow) Double Sim Sm-f966b"));

		batch(on(table), fold7, 0);
		batch(on(table), fold7, 3);
		assertThat(fold7.getDatasourceCodes()).containsEntry(EprelCompletionService.CURATED_MATCH_CODE, 2284559L);
		assertThat(fold7.brand()).as("the record brand, while the table matches it").isEqualTo("SAMSUNG");
		assertThat(modelsOf(fold7)).doesNotContain("SM-F966B/DS");

		batch(off(table), fold7, 6);
		batch(off(table), fold7, 15);
		assertThat(fold7.getEprelDatas()).isNull();
		assertThat(fold7.getDatasourceCodes()).doesNotContainKey(EprelCompletionService.CURATED_MATCH_CODE);
		assertThat(modelsOf(fold7)).doesNotContain("SM-F966B/DS");
		assertThat(fold7.brand()).as("the brand learned from the record is gone, the marketplace one is excluded")
				.isNull();
	}

	@Test
	void productContaminatedBeforeTheFixIsCleanedByTheNextBatch() throws Exception {
		// What the beta holds since GOU-4194: matched by the model the aggregation learned from the table match, the
		// trace removed by a batch with the table off.
		Product honor = honor();
		honor.setEprelDatas(RECORDS.get(0));
		honor.getExternalIds().setEprel("2725484");
		honor.getAkaModels().add("MRK-NX1");
		honor.getDatasourceCodes().put(EprelCompletionService.EPREL_DS_NAME, NOW.toEpochMilli());

		EprelCompletionService next = service(on(table), NOW.plusSeconds(3600), RECORDS);
		assertThat(next.shouldProcess(vertical(SMARTPHONES), honor))
				.as("searched again at once, not at its refresh day").isTrue();
		next.processProduct(vertical(SMARTPHONES), honor);
		aggregate(honor);

		assertMatchedByTable(honor);
	}

	/** GOU-5915: the record a merchant code names is never learned as a model, and leaves with the rule. */
	@Test
	void merchantReferenceMatchIsStableAndLeavesWithTheRule() throws Exception {
		// Sold by one merchant: once the record is attached, its brand looks borrowed from it.
		Product honor = product("6942785100000", "HONOR", "600 Smart", "600 Smart 5G 4 Go/128 Go");
		honor.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "HONOR");
		EprelMerchantReferenceMatchingTest.with(honor, "EPREL CERTIFICATION CODE", "2725484");

		for (long day : List.of(0L, 3L, 6L)) {
			batch(EprelMerchantReferenceMatchingTest.on(), honor, day);
			assertThat(honor.getExternalIds().getEprel()).as("day %s", day).isEqualTo("2725484");
			assertThat(honor.getDatasourceCodes()).containsEntry(Product.EPREL_MERCHANT_REFERENCE_CODE, 2725484L);
			assertThat(modelsOf(honor)).doesNotContain("MRK-NX1");
		}

		// The day of the last search: the rule turned off is read at once.
		batch(matching(p -> {}), honor, 6);
		assertWithoutTableMatch(honor);
		assertThat(honor.getDatasourceCodes()).doesNotContainKey(Product.EPREL_MERCHANT_REFERENCE_CODE);
		assertThat(honor.brand()).as("the merchant brand stays").isEqualTo("HONOR");

		batch(EprelMerchantReferenceMatchingTest.on(), honor, 7);
		assertThat(honor.getExternalIds().getEprel()).isEqualTo("2725484");
	}

	/** GOU-5429: the entry of the shipped table gives the record and the model, and the product is published. */
	@Test
	void airConditionerWithoutModelIsPublishedByItsTableEntry() throws Exception {
		Product bosch = bosch();
		aggregateAirConditioner(bosch);
		assertThat(bosch.isExcluded()).isTrue();
		assertThat(bosch.getExcludedCauses()).contains("missing_model");

		EprelMatchingProperties shipped = matching(p -> p.setCuratedMatches(true));
		batchAirConditioner(shipped, bosch, 0);
		assertShownByTable(bosch, "1339769", "7733701735");

		batchAirConditioner(shipped, bosch, 3);
		assertShownByTable(bosch, "1339769", "7733701735");
	}

	@Test
	void tableOffRemovesTheShownModelWithTheMatch() throws Exception {
		Path shown = airConditioners("shown.csv", airConditionerLine(BOSCH, "1339769", "7733701735"));
		Product bosch = bosch();
		batchAirConditioner(on(shown), bosch, 0);
		batchAirConditioner(on(shown), bosch, 3);

		batchAirConditioner(off(shown), bosch, 6);
		assertWithoutModelNorMatch(bosch);

		batchAirConditioner(off(shown), bosch, 15);
		assertWithoutModelNorMatch(bosch);

		batchAirConditioner(on(shown), bosch, 16);
		assertShownByTable(bosch, "1339769", "7733701735");
	}

	@Test
	void entryLeavingTheTableRemovesTheShownModelWithTheMatch() throws Exception {
		Path shown = airConditioners("shown.csv", airConditionerLine(BOSCH, "1339769", "7733701735"));
		Path left = airConditioners("left.csv", airConditionerLine("8000001592278", "1339770", "7733701736"));
		Product bosch = bosch();
		batchAirConditioner(on(shown), bosch, 0);

		batchAirConditioner(on(left), bosch, 1);

		assertWithoutModelNorMatch(bosch);
	}

	@Test
	void entryChangingItsShownModelIsReadAtTheNextBatch() throws Exception {
		Path without = airConditioners("without.csv", airConditionerLine(BOSCH, "1339769", ""));
		Path first = airConditioners("first.csv", airConditionerLine(BOSCH, "1339769", "7733701735"));
		Path second = airConditioners("second.csv", airConditionerLine(BOSCH, "1339769", "CLIMATE 3000I 26"));
		Product bosch = bosch();
		batchAirConditioner(on(without), bosch, 0);
		assertThat(bosch.getExternalIds().getEprel()).isEqualTo("1339769");
		assertThat(bosch.getExcludedCauses()).contains("missing_model");

		// Same day: only the change of the entry makes the search due, and a settled product is not searched again.
		assertThat(dueForSearch(on(without), bosch)).isFalse();
		batchAirConditioner(on(first), bosch, 0);
		assertShownByTable(bosch, "1339769", "7733701735");
		assertThat(dueForSearch(on(first), bosch)).isFalse();
		batchAirConditioner(on(second), bosch, 0);
		assertShownByTable(bosch, "1339769", "CLIMATE 3000I 26");
		batchAirConditioner(on(without), bosch, 0);
		assertThat(bosch.model()).isNull();
		assertThat(bosch.getExternalIds().getEprel()).isEqualTo("1339769");
	}

	@Test
	void merchantModelIsKeptOverTheShownOne() throws Exception {
		Path shown = airConditioners("shown.csv", airConditionerLine(BOSCH, "1339769", "7733701735"));
		Product named = withMerchantBrand(product(BOSCH, "BOSCH", "CLIMATE3000I", "Climatiseur Bosch Climate 3000i"));
		batchAirConditioner(on(shown), named, 0);
		assertThat(named.model()).isEqualTo("CLIMATE3000I");
		assertThat(named.getAkaModels()).doesNotContain("7733701735");
		assertThat(named.getDatasourceCodes()).doesNotContainKey(Product.CURATED_MODEL_CODE);
		assertThat(dueForSearch(on(shown), named)).isFalse();

		// A merchant gives a model later: it takes the place of the shown one, which is not kept as alternate model.
		Product later = bosch();
		batchAirConditioner(on(shown), later, 0);
		later.addModel("CLIMATE3000I");
		batchAirConditioner(on(shown), later, 3);
		assertThat(later.model()).isEqualTo("CLIMATE3000I");
		assertThat(later.getAkaModels()).doesNotContain("7733701735");
		assertThat(later.getDatasourceCodes()).doesNotContainKey(Product.CURATED_MODEL_CODE);
		assertThat(later.getExternalIds().getEprel()).isEqualTo("1339769");
	}

	@Test
	void failedSearchKeepsTheShownModelAndTheMatch() throws Exception {
		Path shown = airConditioners("shown.csv", airConditionerLine(BOSCH, "1339769", "7733701735"));
		Product bosch = bosch();
		batchAirConditioner(on(shown), bosch, 0);

		EprelSearchService failing = new FrozenEprelSearchService(RECORDS) {
			@Override
			public List<EprelProduct> searchByRegistrationNumber(String number, Collection<String> categories) {
				throw new IllegalStateException("Elasticsearch timeout");
			}
		};
		assertThatThrownBy(() -> service(on(shown), NOW.plusSeconds(3 * DAY), failing)
				.processProduct(vertical(AIR_CONDITIONERS), bosch)).hasMessage("Elasticsearch timeout");
		aggregateAirConditioner(bosch);

		assertShownByTable(bosch, "1339769", "7733701735");
	}

	/** One batch: the EPREL completion when due, then the aggregation, {@code days} after {@link #NOW}. */
	private static void batch(EprelMatchingProperties matching, Product product, long days) throws Exception {
		EprelCompletionService service = service(matching, NOW.plusSeconds(days * DAY), RECORDS);
		service.process(vertical(SMARTPHONES), product);
		aggregate(product);
	}

	private static void batchAirConditioner(EprelMatchingProperties matching, Product product, long days)
			throws Exception {
		service(matching, NOW.plusSeconds(days * DAY), RECORDS).process(vertical(AIR_CONDITIONERS), product);
		aggregateAirConditioner(product);
	}

	private static boolean dueForSearch(EprelMatchingProperties matching, Product product) {
		return service(matching, NOW, RECORDS).shouldProcess(vertical(AIR_CONDITIONERS), product);
	}

	private static void aggregate(Product product) throws Exception {
		aggregate(product, "smartphones");
	}

	private static void aggregateAirConditioner(Product product) throws Exception {
		aggregate(product, "air-conditioner");
	}

	private static void aggregate(Product product, String verticalId) throws Exception {
		VerticalConfig vertical = realVerticals.getConfigById(verticalId);
		product.setVertical(vertical.getId());
		aggregation().onProduct(product, vertical);
	}

	private Path airConditioners(String name, String... lines) throws IOException {
		return Files.writeString(dir.resolve(name), HEADER + "\n" + String.join("\n", lines) + "\n");
	}

	/** Bosch Climate 3000i as in the catalogue (GOU-5427): brand and title, no model. */
	private static Product bosch() {
		Product bosch = withMerchantBrand(product(BOSCH, "BOSCH", "",
				"Bosch - Climatiseur Réversible Mono-split Climate 3000i Rac 2.8 Kw A++"));
		bosch.getAttributes().getReferentielAttributes().remove(ReferentielKey.MODEL);
		return bosch;
	}

	private static void assertShownByTable(Product product, String number, String model) {
		assertThat(product.getExternalIds().getEprel()).isEqualTo(number);
		assertThat(product.getDatasourceCodes()).containsEntry(EprelCompletionService.CURATED_MATCH_CODE,
				Long.valueOf(number));
		assertThat(product.model()).isEqualTo(model);
		assertThat(product.provenModel()).as("shown, never evidence for a rule").isNull();
		assertThat(product.getAkaModels()).doesNotContain(model);
		assertThat(ProductModelCandidateHelper.expandedCandidates(product)).doesNotContain(model);
		assertThat(product.getExcludedCauses()).isEmpty();
		assertThat(product.isExcluded()).isFalse();
	}

	private static void assertWithoutModelNorMatch(Product product) {
		assertThat(product.getEprelDatas()).isNull();
		assertThat(product.getExternalIds().getEprel()).isNull();
		assertThat(product.getDatasourceCodes()).doesNotContainKeys(EprelCompletionService.CURATED_MATCH_CODE,
				Product.CURATED_MODEL_CODE);
		assertThat(product.model()).isNull();
		assertThat(product.getAkaModels()).isEmpty();
		assertThat(product.getExcludedCauses()).contains("missing_model");
	}

	private static void assertMatchedByTable(Product product) {
		assertThat(product.getExternalIds().getEprel()).isEqualTo("2725484");
		assertThat(product.getDatasourceCodes()).containsEntry(EprelCompletionService.CURATED_MATCH_CODE, 2725484L);
		assertThat(modelsOf(product)).as("the record model is not learned").doesNotContain("MRK-NX1");
	}

	private static void assertWithoutTableMatch(Product product) {
		assertThat(product.getEprelDatas()).isNull();
		assertThat(product.getExternalIds().getEprel()).isNull();
		assertThat(product.getDatasourceCodes()).doesNotContainKey(EprelCompletionService.CURATED_MATCH_CODE);
		assertThat(modelsOf(product)).doesNotContain("MRK-NX1");
		assertThat(product.model()).isEqualTo("600 Smart");
	}

	private static List<String> modelsOf(Product product) {
		return Stream.concat(Stream.of(product.model()), product.getAkaModels().stream()).toList();
	}

	/**
	 * Honor 600 Smart under its catalogue model: the rules do not match it, the table entry by brand and model does.
	 * Its brand comes from a merchant too, as in the catalogue: a brand from EPREL alone does not find an entry.
	 */
	private static Product honor() {
		return withMerchantBrand(product("6942785100000", "HONOR", "600 Smart", "Honor 600 Smart 5G 4 Go/128 Go"));
	}

	private static Product withMerchantBrand(Product product) {
		product.getAkaBrands().put("fnac.com", product.brand());
		return product;
	}

	private static EprelMatchingProperties on(Path location) {
		return matching(p -> {
			p.setCuratedMatchesLocation(location.toUri().toString());
			p.setCuratedMatches(true);
		});
	}

	private static EprelMatchingProperties off(Path location) {
		return matching(p -> {
			p.setCuratedMatchesLocation(location.toUri().toString());
			p.setCuratedMatches(false);
		});
	}

	static AttributeRealtimeAggregationService aggregation() {
		BrandService brandService = Mockito.mock(BrandService.class);
		when(brandService.resolve(Mockito.anyString(), Mockito.anyMap()))
				.thenAnswer(invocation -> new Brand(invocation.getArgument(0, String.class).toUpperCase()));
		return new AttributeRealtimeAggregationService(brandService,
				LoggerFactory.getLogger(EprelCuratedMatchReversibilityTest.class), mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER);
	}

	static EprelCompletionService service(EprelMatchingProperties matching, Instant now,
			List<EprelProduct> records) {
		return service(matching, now, new FrozenEprelSearchService(records));
	}

	/** A service whose matched products are refreshed every 2 days and missed ones every 7 days, at {@code now}. */
	static EprelCompletionService service(EprelMatchingProperties matching, Instant now,
			EprelSearchService search) {
		ApiProperties apiProperties = mock(ApiProperties.class);
		when(apiProperties.logsFolder()).thenReturn(System.getProperty("java.io.tmpdir"));
		when(apiProperties.aggLogLevel()).thenReturn(Level.WARN);
		when(apiProperties.getEprelMatching()).thenReturn(matching);
		when(apiProperties.getEprelRefreshDays()).thenReturn(2);
		when(apiProperties.getEprelMissRefreshDays()).thenReturn(7);
		AggregationFacadeService aggregationFacade = mock(AggregationFacadeService.class);
		when(aggregationFacade.getStandardAggregator()).thenReturn(mock(StandardAggregator.class));
		return new EprelCompletionService(mock(VerticalsConfigService.class), mock(ProductRepository.class),
				apiProperties, search, aggregationFacade,
				Clock.fixed(now, ZoneOffset.UTC));
	}

	/** EPREL search finding one record by its GTIN, the record of the table entry too. */
	private static final class ByGtinEprelSearchService extends FrozenEprelSearchService {

		private final EprelProduct record;

		ByGtinEprelSearchService(EprelProduct record) {
			super(List.of(record));
			this.record = record;
		}

		@Override
		public List<EprelProduct> search(String gtin, List<String> models, Collection<String> eprelCategories) {
			return record.getGtinIdentifier().equals(gtin) ? List.of(record) : super.search(gtin, models, eprelCategories);
		}
	}
}
