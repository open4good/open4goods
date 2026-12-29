package org.open4goods.api.services.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.api.services.reference.ReferenceProjectionReport.Outcome;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.SourceAttribution;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.services.ProductRepository.AggregationLookup;
import org.open4goods.services.referencedatasets.config.yml.EprelModelRule;
import org.open4goods.services.referencedatasets.config.yml.MatchMode;
import org.open4goods.services.referencedatasets.config.yml.ProjectionMode;
import org.open4goods.services.referencedatasets.config.yml.ProjectionPart;
import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.open4goods.services.referencedatasets.config.yml.ReferenceSourceProperties;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;
import org.open4goods.services.referencedatasets.provider.TcoCertifiedProvider;
import org.open4goods.services.referencedatasets.service.ReferenceSnapshotService;

/**
 * GOU-5621: TCO Certified displays matched on the exact EPREL model of each monitor, with the real provider and
 * certificates of {@code certificates.json} of 2026-12-29; the repository is mocked. One product per row of the rule
 * (decision of 2026-12-29, GOU-5572).
 */
class ReferenceProjectionEprelModelTest {

	private static final String SOURCE = TcoCertifiedProvider.ID;

	/**
	 * iiyama ProLite T2754MSC-B2AG (active G10); BenQ GW2790 (archived then active G9 renewal) and GW2790Q (archived
	 * only); ViewSonic VS18981, sold VG2748a (active G10); a wildcard model of iiyama; a notebook.
	 */
	private static final String CERTIFICATES = """
			[{"status": "Active", "number": "D1025070176", "model_name": "PLT2754M", "sales_name": ["ProLite T2754MSC-B2AG"], "certified_on": "2025-07-15", "expiry_date": "2027-07-15"},
			 {"status": "Archived", "number": "D923120564", "model_name": "GW2790-L", "sales_name": ["BL2790", "BL2790T", "GW2790", "GW2790E", "GW2790T"], "certified_on": "2023-12-17", "expiry_date": "2026-12-17"},
			 {"status": "Active", "number": "D924010592", "model_name": "GW2790-B", "sales_name": ["BL2790", "BL2790T", "GW2790", "GW2790E", "GW2790T"], "certified_on": "2024-01-30", "expiry_date": "2027-01-30"},
			 {"status": "Archived", "number": "D924080695", "model_name": "GW2790Q-J", "sales_name": ["BL2790Q", "GW2790Q"], "certified_on": "2024-08-22", "expiry_date": "2026-08-22"},
			 {"status": "Active", "number": "D1026110470", "model_name": "VS18981", "sales_name": ["VG2748a"], "certified_on": "2026-11-03", "expiry_date": "2027-12-01"},
			 {"status": "Active", "number": "D1025110237", "model_name": "PL329*UH*", "sales_name": ["ProLite XB3294UHSCP-B1"], "certified_on": "2025-11-20", "expiry_date": "2027-11-20"},
			 {"status": "Active", "number": "N1026020221", "model_name": "HSN-Q39C-4", "sales_name": ["HP ProBook 445 14 inch G11 Notebook PC"], "certified_on": "2026-02-10", "expiry_date": "2027-04-14"}]
			""";

	private static final String NOTEBOOK_ONLY = """
			[{"status": "Active", "number": "N1026020221", "model_name": "HSN-Q39C-4", "sales_name": ["HP ProBook 445 14 inch G11 Notebook PC"], "certified_on": "2026-02-10", "expiry_date": "2027-04-14"}]
			""";

	private static final long IIYAMA = 1L;
	private static final long GW2790 = 2L;
	private static final long GW2790TC = 3L;
	private static final long ABSENT = 4L;
	private static final long EXPIRED = 5L;
	private static final long BEFORE_2022 = 6L;
	private static final long NO_DATE = 7L;
	private static final long NO_EPREL = 8L;
	private static final long VIEWSONIC = 9L;
	private static final long WILDCARD = 10L;

	@TempDir
	Path folder;

	private final Map<Long, Product> index = new HashMap<>();
	private Path certificates;
	private ProductRepository repository;
	private StandardAggregator aggregator;
	private TcoCertifiedProvider provider;

	@BeforeEach
	void setUp() throws IOException {
		certificates = Files.writeString(folder.resolve("certificates.json"), CERTIFICATES);
		provider = new TcoCertifiedProvider() {
			@Override
			public List<URI> resolveDownloadUrls() {
				return List.of();
			}

			@Override
			public Stream<ReferenceRecord> read(Path source, ReferenceImportReport report) throws IOException {
				return super.read(certificates, report);
			}
		};
		repository = mock(ProductRepository.class);
		aggregator = mock(StandardAggregator.class);
		when(repository.exportAllInVerticalsAdaptive(eq(List.of("monitor")), any(), anyInt(), any()))
				.thenAnswer(invocation -> index.values().stream());
		when(repository.exportAllInVerticalsAdaptive(eq(List.of("laptop")), any(), anyInt(), any()))
				.thenAnswer(invocation -> Stream.empty());
		when(repository.exportAllWithSource(eq(SOURCE), any(), anyInt())).thenAnswer(invocation -> index.values()
				.stream().filter(product -> product.getSourceAttributions().containsKey(SOURCE)));
		when(repository.multiGetForAggregation(anyCollection())).thenAnswer(invocation -> {
			Map<Long, Product> found = new HashMap<>();
			for (Object id : invocation.getArgument(0, Collection.class)) {
				if (index.containsKey(id)) {
					found.put((Long) id, index.get(id));
				}
			}
			return new AggregationLookup(found, Set.of());
		});
		monitor(IIYAMA, "IIYAMA CORPORATION", "T2754MSC-B2AG", 2025);
		monitor(GW2790, "BenQ", "GW2790", 2023);
		monitor(GW2790TC, "BenQ", "GW2790TC", 2024);
		monitor(ABSENT, "AOC", "Q27B3MA", 2023);
		monitor(EXPIRED, "BenQ", "GW2790Q", 2024);
		monitor(BEFORE_2022, "AOC", "Q27P2Q", 2021);
		monitor(NO_DATE, "AOC", "U27P2", null);
		Product noEprel = new Product(NO_EPREL);
		noEprel.setVertical("monitor");
		index.put(NO_EPREL, noEprel);
		monitor(VIEWSONIC, "ViewSonic", "VS18981(VG2748a-2)", 2026);
		monitor(WILDCARD, "IIYAMA CORPORATION", "PL3294UHSCP", 2025);
	}

	private void monitor(long id, String supplier, String model, Integer year) {
		Product product = new Product(id);
		product.setVertical("monitor");
		EprelProduct eprel = new EprelProduct();
		eprel.setSupplierOrTrademark(supplier);
		eprel.setModelIdentifier(model);
		if (year != null) {
			Long seconds = LocalDate.of(year, 3, 1).atStartOfDay(ZoneOffset.UTC).toEpochSecond();
			eprel.setOnMarketStartDate(seconds);
			eprel.setOnMarketFirstStartDate(seconds);
		}
		product.setEprelDatas(eprel);
		index.put(id, product);
	}

	private ReferenceProjectionService service() {
		ReferenceSourceProperties source = new ReferenceSourceProperties();
		source.setEnabled(true);
		source.setProjection(ProjectionMode.ENRICH_EXISTING);
		source.setMatch(MatchMode.FAMILY);
		source.setProject(List.of(ProjectionPart.ATTRIBUTES));
		// The empty register test drops six of seven rows.
		source.setMinRowsRatio(0);
		EprelModelRule rule = new EprelModelRule();
		rule.setAbsentFromYear(2022);
		source.setEprelModel(Map.of("monitor", rule));
		return new ReferenceProjectionService(List.of(provider), new ReferenceDatasetsProperties(Map.of(SOURCE, source)),
				new ReferenceSnapshotService(folder.resolve("snapshots")), repository, aggregator,
				new BarcodeValidationService(), vertical -> UnaryOperator.identity(), null, folder.resolve("work"));
	}

	/** @return the attributes written on each product, by product */
	private Map<Long, Map<String, String>> written(int times) throws Exception {
		ArgumentCaptor<DataFragment> fragments = ArgumentCaptor.forClass(DataFragment.class);
		ArgumentCaptor<Product> products = ArgumentCaptor.forClass(Product.class);
		verify(aggregator, times(times)).onDatafragment(fragments.capture(), products.capture());
		Map<Long, Map<String, String>> written = new TreeMap<>();
		for (int i = 0; i < times; i++) {
			written.put(products.getAllValues().get(i).getId(), fragments.getAllValues().get(i).getAttributes().stream()
					.collect(Collectors.toMap(a -> a.getName(), a -> a.getValue())));
		}
		return written;
	}

	@Test
	void eachProductTakesWhatTheRuleSays() throws Exception {
		ReferenceProjectionReport report = service().project(SOURCE, false);

		Map<Long, Map<String, String>> written = written(5);
		assertThat(written).containsOnlyKeys(IIYAMA, GW2790, ABSENT, EXPIRED, VIEWSONIC);
		// Active certificate: certified, the value of its generation. The register writes the iiyama series name.
		assertThat(written.get(IIYAMA)).containsOnly(Map.entry("TCO_CERTIFIED_GENERATION", "10"),
				Map.entry("TCO_CERTIFIED_VALID_UNTIL", "2027-07-15"));
		// The active renewal prevails over the archived certificate of the same model.
		assertThat(written.get(GW2790)).containsOnly(Map.entry("TCO_CERTIFIED_GENERATION", "9"),
				Map.entry("TCO_CERTIFIED_VALID_UNTIL", "2027-01-30"));
		// ViewSonic: the sales name in the parentheses of the EPREL model, the register model before them.
		assertThat(written.get(VIEWSONIC)).containsEntry("TCO_CERTIFIED_GENERATION", "10");
		// No name equal nor near, EPREL placement in 2022 or after: not certified, scored 0.
		assertThat(written.get(ABSENT)).containsOnly(Map.entry("TCO_CERTIFIED_GENERATION", "0"));
		// Expired certificate only: certified until its expiry date, no value.
		assertThat(written.get(EXPIRED)).containsOnly(Map.entry("TCO_CERTIFIED_VALID_UNTIL", "2026-08-22"));
		// Near names (GW2790 in GW2790TC, a wildcard model), placement before 2022, no date, no EPREL: nothing.
		assertThat(index.get(GW2790TC).getSourceAttributions()).doesNotContainKey(SOURCE);
		assertThat(index.get(WILDCARD).getSourceAttributions()).doesNotContainKey(SOURCE);
		assertThat(index.get(BEFORE_2022).getSourceAttributions()).doesNotContainKey(SOURCE);
		assertThat(index.get(NO_DATE).getSourceAttributions()).doesNotContainKey(SOURCE);
		assertThat(index.get(NO_EPREL).getSourceAttributions()).doesNotContainKey(SOURCE);

		SourceAttribution absent = index.get(ABSENT).getSourceAttributions().get(SOURCE);
		assertThat(absent.sourceRecordId()).isEqualTo(TcoCertifiedProvider.ABSENCE_RECORD_ID);
		assertThat(absent.scope()).isEqualTo(SourceAttribution.Scope.SKU);
		assertThat(index.get(IIYAMA).getSourceAttributions().get(SOURCE).sourceRecordId()).isEqualTo("D1025070176");
		assertThat(report.getNotCertified()).isEqualTo(1);
		assertThat(report.getNearModels()).isEqualTo(2);
		assertThat(report.getByVertical().get("monitor")).containsOnly(Map.entry(Outcome.MATCHED_EPREL_MODEL, 4L),
				Map.entry(Outcome.PENDING, 2L));
	}

	@Test
	void anUnchangedPassWritesNothing() throws Exception {
		ReferenceProjectionService service = service();
		service.project(SOURCE, false);

		ReferenceProjectionReport second = service.project(SOURCE, false);

		assertThat(second.getModifiedProducts()).isZero();
		verify(aggregator, times(5)).onDatafragment(any(DataFragment.class), any(Product.class));
	}

	/** Register without display certificate: no monitor keeps a value, the not certified ones included. */
	@Test
	void anEmptyRegisterGivesNoValue() throws Exception {
		ReferenceProjectionService service = service();
		service.project(SOURCE, false);
		Files.writeString(certificates, NOTEBOOK_ONLY);

		ReferenceProjectionReport second = service.project(SOURCE, false);

		assertThat(second.getRetractedProducts()).isEqualTo(5);
		assertThat(second.getNotCertified()).isZero();
		assertThat(index.values()).allSatisfy(product -> assertThat(product.getSourceAttributions()).doesNotContainKey(SOURCE));
		verify(aggregator, times(5)).onDatafragment(any(DataFragment.class), any(Product.class));
	}

	/** Without a rule for the vertical, the display records are matched by family and never write an absence. */
	@Test
	void withoutEprelModelRuleNoProductIsNotCertified() throws Exception {
		ReferenceSourceProperties source = new ReferenceSourceProperties();
		source.setEnabled(true);
		source.setProjection(ProjectionMode.ENRICH_EXISTING);
		source.setMatch(MatchMode.FAMILY);
		source.setProject(List.of(ProjectionPart.ATTRIBUTES));
		ReferenceProjectionService service = new ReferenceProjectionService(List.of(provider),
				new ReferenceDatasetsProperties(Map.of(SOURCE, source)),
				new ReferenceSnapshotService(folder.resolve("snapshots")), repository, aggregator,
				new BarcodeValidationService(), vertical -> UnaryOperator.identity(), null, folder.resolve("work"));

		ReferenceProjectionReport report = service.project(SOURCE, false);

		assertThat(report.getNotCertified()).isZero();
		assertThat(index.get(ABSENT).getSourceAttributions()).doesNotContainKey(SOURCE);
		verify(aggregator, never()).onDatafragment(any(DataFragment.class), any(Product.class));
	}
}
