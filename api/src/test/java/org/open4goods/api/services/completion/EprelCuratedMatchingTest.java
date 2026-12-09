package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.open4goods.api.services.completion.EprelCuratedMatchTableTest.HEADER;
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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.EprelMatchingProperties;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.FrozenEprelSearchService;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.services.eprelservice.service.EprelSearchService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;

import ch.qos.logback.classic.Level;

/**
 * The curated table as a source of EPREL matches (GOU-4048): by GTIN, by brand and model, after every other rule,
 * its trace in the product, and the removal of its matches at the next search once the source is off.
 *
 * <p>Records and catalogue inputs of the GOU-4025 trial (§6, prod connector, 08/12/2026); records marked synthetic
 * stand for the cases a rule must tell apart.
 */
class EprelCuratedMatchingTest {

	private static final String SMARTPHONES = "smartphonestablets20231669";
	private static final String DISPLAYS = "electronicdisplays";
	private static final Instant NOW = Instant.parse("2026-12-09T03:00:00Z");

	private static final List<EprelProduct> RECORDS = List.of(
			record("2284559", "Samsung", "SM-F966B/DS"),
			record("2725484", "HONOR", "MRK-NX1"),
			// Synthetic: the record a wrong table entry would give.
			record("900901", "HONOR", "MRK-ZZ9"));

	@TempDir
	Path dir;

	private EprelMatchingProperties on;
	private EprelMatchingProperties off;

	@BeforeEach
	void writeTable() throws IOException {
		Path table = Files.writeString(dir.resolve("table.csv"), String.join("\n", HEADER,
				// Galaxy Z Fold7 under a marketplace brand: neither the rules nor GOU-4047 match it.
				line("8806097424413", "", "", "2284559", "https://example.org/fold7", "2026-12-08", "CTO", "QA"),
				line("", "HONOR", "600 Smart", "2725484", "https://example.org/honor", "2026-12-08", "CTO", "QA"),
				// A record the rules match otherwise: the table does not change it.
				line("6942785104648", "", "", "900901", "https://example.org/other", "2026-12-08", "CTO", "QA"),
				// A record absent from the index (withdrawn or not loaded).
				line("6932169393508", "", "", "2999999", "https://example.org/n6", "2026-12-08", "CTO", "QA")) + "\n");
		on = matching(p -> {
			p.setCuratedMatchesLocation(table.toUri().toString());
			p.setCuratedMatches(true);
		});
		off = matching(p -> {
			p.setCuratedMatchesLocation(table.toUri().toString());
			p.setCuratedMatches(false);
		});
	}

	@Test
	void matchesByGtinWhenEveryOtherRuleFailsAndKeepsTheSource() {
		Product fold7 = fold7();

		service(on).processProduct(vertical(SMARTPHONES), fold7);

		assertThat(fold7.getExternalIds().getEprel()).isEqualTo("2284559");
		assertThat(fold7.getDatasourceCodes()).containsEntry(EprelCompletionService.CURATED_MATCH_CODE, 2284559L);
		assertThat(fold7.model()).as("the model is not replaced").isEqualTo("SM-F966BDBBEUE");
		fold7.refreshSources();
		assertThat(fold7.getSources()).as("a technical code, no public source").doesNotContain(EprelCompletionService.CURATED_MATCH_CODE);
	}

	@Test
	void matchesByBrandAndModel() {
		Product honor = product("6942785100000", "HONOR", "600 Smart", "Honor 600 Smart 5G 4 Go/128 Go");

		service(on).processProduct(vertical(SMARTPHONES), honor);

		assertThat(honor.getExternalIds().getEprel()).isEqualTo("2725484");
		assertThat(honor.getDatasourceCodes()).containsEntry(EprelCompletionService.CURATED_MATCH_CODE, 2725484L);
	}

	@Test
	void otherRulesComeFirst() {
		Product honor = product("6942785104648", "HONOR", "MRK-NX1", "Honor 600 Smart 5G MRK-NX1");

		service(on).processProduct(vertical(SMARTPHONES), honor);

		assertThat(honor.getExternalIds().getEprel()).isEqualTo("2725484");
		assertThat(honor.getDatasourceCodes()).doesNotContainKey(EprelCompletionService.CURATED_MATCH_CODE);
	}

	@Test
	void entryOutOfTheVerticalGroupsOrWithoutRecordGivesNoMatch() {
		Product inDisplays = fold7();
		Product findN6 = product("6932169393508", "OPPO", "CPH2765", "Oppo Find N6 5G 16 Go/512 Go");

		service(on).processProduct(vertical(DISPLAYS), inDisplays);
		service(on).processProduct(vertical(SMARTPHONES), findN6);

		assertThat(inDisplays.getExternalIds().getEprel()).isNull();
		assertThat(findN6.getExternalIds().getEprel()).isNull();
		assertThat(findN6.getDatasourceCodes()).doesNotContainKey(EprelCompletionService.CURATED_MATCH_CODE);
	}

	@Test
	void switchedOffTheNextSearchRemovesTheTableMatchesOnly() {
		Product fold7 = fold7();
		Product honor = product("6942785104648", "HONOR", "MRK-NX1", "Honor 600 Smart 5G MRK-NX1");
		service(on).processProduct(vertical(SMARTPHONES), fold7);
		service(on).processProduct(vertical(SMARTPHONES), honor);

		// One hour later, the matched refresh is not due: only the table match is searched again.
		EprelCompletionService later = service(off, NOW.plusSeconds(3600));
		assertThat(later.shouldProcess(vertical(SMARTPHONES), fold7)).isTrue();
		assertThat(later.shouldProcess(vertical(SMARTPHONES), honor)).isFalse();
		later.processProduct(vertical(SMARTPHONES), fold7);

		assertThat(fold7.getEprelDatas()).isNull();
		assertThat(fold7.getExternalIds().getEprel()).isNull();
		assertThat(fold7.getDatasourceCodes()).doesNotContainKey(EprelCompletionService.CURATED_MATCH_CODE);
		assertThat(honor.getExternalIds().getEprel()).isEqualTo("2725484");

		// Turned on again, the product left without match is searched again at once (signature) and matched.
		EprelCompletionService again = service(on, NOW.plusSeconds(7200));
		assertThat(again.shouldProcess(vertical(SMARTPHONES), fold7)).isTrue();
		again.processProduct(vertical(SMARTPHONES), fold7);
		assertThat(fold7.getExternalIds().getEprel()).isEqualTo("2284559");
	}

	@Test
	void searchFailureKeepsTheTraceAndTheMatch() {
		Product fold7 = fold7();
		service(on).processProduct(vertical(SMARTPHONES), fold7);
		EprelCompletionService failing = service(on, NOW, new FrozenEprelSearchService(RECORDS) {
			@Override
			public List<EprelProduct> search(String gtin, List<String> models, Collection<String> groups) {
				throw new IllegalStateException("Elasticsearch timeout");
			}
		});

		assertThatThrownBy(() -> failing.processProduct(vertical(SMARTPHONES), fold7))
				.isInstanceOf(IllegalStateException.class);

		assertThat(fold7.getEprelDatas()).isNotNull();
		assertThat(fold7.getExternalIds().getEprel()).isEqualTo("2284559");
		assertThat(fold7.getDatasourceCodes()).as("the match can still be removed by the next search")
				.containsEntry(EprelCompletionService.CURATED_MATCH_CODE, 2284559L);
	}

	@Test
	void tableTakesOnlyAMatchTheRulesRemove() {
		// Found by its model, but its marketplace brand gives no safe result.
		EprelProduct earlier = RECORDS.get(2);
		Product withoutTable = withEarlierMatch(earlier);
		Product withTable = withEarlierMatch(earlier);

		service(off).processProduct(vertical(SMARTPHONES), withoutTable);
		service(on).processProduct(vertical(SMARTPHONES), withTable);

		assertThat(withoutTable.getEprelDatas()).as("no safe result removes the earlier match").isNull();
		assertThat(withoutTable.getExternalIds().getEprel()).isNull();
		assertThat(withTable.getExternalIds().getEprel()).isEqualTo("2284559");
		assertThat(withTable.getDatasourceCodes()).containsEntry(EprelCompletionService.CURATED_MATCH_CODE, 2284559L);
	}

	private static Product withEarlierMatch(EprelProduct earlier) {
		Product product = product("8806097424413", "MULAN COSMETIC", "MRK-NX1",
				"Samsung Galaxy Z Fold7 5g 12 Go/256 Go Bleu (blue Shadow) Double Sim Sm-f966b");
		product.setEprelDatas(earlier);
		product.getExternalIds().setEprel(earlier.getEprelRegistrationNumber());
		return product;
	}

	@Test
	void sourceChangesTheSignatureOfTableProductsOnly() {
		Product honor = product("6942785104648", "HONOR", "MRK-NX1", "Honor 600 Smart 5G MRK-NX1");
		Product other = product("6942785100001", "HONOR", "MRK-NX1", "Honor 600 Smart 5G MRK-NX1");

		assertThat(service(on).searchSignature(vertical(SMARTPHONES), honor))
				.isNotEqualTo(service(off).searchSignature(vertical(SMARTPHONES), honor));
		assertThat(service(on).searchSignature(vertical(SMARTPHONES), other))
				.isEqualTo(service(off).searchSignature(vertical(SMARTPHONES), other));
	}

	private static Product fold7() {
		return product("8806097424413", "MULAN COSMETIC", "SM-F966BDBBEUE",
				"Samsung Galaxy Z Fold7 5g 12 Go/256 Go Bleu (blue Shadow) Double Sim Sm-f966b");
	}

	private EprelCompletionService service(EprelMatchingProperties matching) {
		return service(matching, NOW);
	}

	private static EprelCompletionService service(EprelMatchingProperties matching, Instant now) {
		return service(matching, now, new FrozenEprelSearchService(RECORDS));
	}

	/** A service whose matched products are refreshed every 2 days, at {@code now}. */
	private static EprelCompletionService service(EprelMatchingProperties matching, Instant now,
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

	private static EprelProduct record(String number, String supplier, String model) {
		return EprelTitleReferenceMatchingTest.record(number, supplier, model, SMARTPHONES, Long.valueOf(number));
	}
}
