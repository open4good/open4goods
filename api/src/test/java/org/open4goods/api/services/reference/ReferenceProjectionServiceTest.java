package org.open4goods.api.services.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.api.services.aggregation.services.realtime.AttributeRealtimeAggregationService;
import org.open4goods.api.services.reference.ReferenceProjectionReport.Outcome;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.services.ProductRepository.AggregationLookup;
import org.open4goods.services.referencedatasets.config.yml.MatchMode;
import org.open4goods.services.referencedatasets.config.yml.ProjectionMode;
import org.open4goods.services.referencedatasets.config.yml.ProjectionPart;
import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.open4goods.services.referencedatasets.config.yml.ReferenceSourceProperties;
import org.open4goods.services.referencedatasets.model.EntryState;
import org.open4goods.services.referencedatasets.model.RecordState;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;
import org.open4goods.services.referencedatasets.service.ReferenceSnapshotService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-3308: the projection skips unchanged records, keeps unknown products pending, writes attributes only, and
 * refuses what this lot does not allow. Elasticsearch is covered by {@code ReferenceProjectionServiceIT}.
 */
class ReferenceProjectionServiceTest {

	private static final String GTIN = "3760123456784";

	@TempDir
	Path folder;

	private final Map<Long, Product> index = new HashMap<>();
	private final TestReferenceProvider provider = new TestReferenceProvider();
	private ProductRepository repository;
	private StandardAggregator aggregator;

	@BeforeEach
	void setUp() {
		repository = mock(ProductRepository.class);
		aggregator = mock(StandardAggregator.class);
		when(repository.multiGetForAggregation(anyCollection())).thenAnswer(invocation -> {
			Map<Long, Product> found = new HashMap<>();
			for (Object id : invocation.getArgument(0, Collection.class)) {
				if (index.containsKey(id)) {
					found.put((Long) id, index.get(id));
				}
			}
			return new AggregationLookup(found, Set.of());
		});
		provider.records = List.of(TestReferenceProvider.record("line-1", GTIN, "washing-machine", "7.4"));
	}

	private ReferenceProjectionService service(ReferenceSourceProperties source) {
		return new ReferenceProjectionService(List.of(provider),
				new ReferenceDatasetsProperties(Map.of(TestReferenceProvider.ID, source)),
				new ReferenceSnapshotService(folder.resolve("snapshots")), repository, aggregator,
				new BarcodeValidationService(), vertical -> UnaryOperator.identity(), null, folder.resolve("work"));
	}

	private static ReferenceSourceProperties source() {
		ReferenceSourceProperties source = new ReferenceSourceProperties();
		source.setEnabled(true);
		source.setProjection(ProjectionMode.ENRICH_EXISTING);
		source.setMatch(MatchMode.GTIN_ONLY);
		source.setProject(List.of(ProjectionPart.ATTRIBUTES));
		return source;
	}

	private static Product product(String gtin, String vertical) {
		Product product = new Product(Long.valueOf(gtin));
		product.setVertical(vertical);
		return product;
	}

	@Test
	void unchangedProjectedRecordIsNeitherReadNorWritten() throws Exception {
		index.put(Long.valueOf(GTIN), product(GTIN, "washing-machine"));
		ReferenceProjectionService service = service(source());

		ReferenceProjectionReport first = service.project(TestReferenceProvider.ID, false);
		ReferenceProjectionReport second = service.project(TestReferenceProvider.ID, false);

		assertThat(first.getOutcomes()).containsEntry(Outcome.MATCHED_GTIN, 1L);
		assertThat(first.getModifiedProducts()).isEqualTo(1);
		assertThat(second.getUnchanged()).isEqualTo(1);
		assertThat(second.getOutcomes()).isEmpty();
		assertThat(second.getModifiedProducts()).isZero();
		verify(repository, times(1)).multiGetForAggregation(anyCollection());
		verify(repository, times(1)).addToFullindexationQueue(anyCollection());
		verify(aggregator, times(1)).onDatafragment(any(DataFragment.class), any(Product.class));
	}

	@Test
	void unknownProductStaysPendingAndIsRetried() throws Exception {
		ReferenceProjectionService service = service(source());

		ReferenceProjectionReport first = service.project(TestReferenceProvider.ID, false);

		assertThat(first.getOutcomes()).containsExactly(Map.entry(Outcome.PENDING, 1L));
		assertThat(first.getByVertical()).containsOnlyKeys("washing-machine");
		assertThat(new ReferenceSnapshotService(folder.resolve("snapshots")).load(TestReferenceProvider.ID)
				.orElseThrow().entries().get("line-1").state()).isEqualTo(EntryState.PENDING);
		verify(repository, never()).addToFullindexationQueue(anyCollection());

		index.put(Long.valueOf(GTIN), product(GTIN, "washing-machine"));
		ReferenceProjectionReport second = service.project(TestReferenceProvider.ID, false);

		assertThat(second.getOutcomes()).containsExactly(Map.entry(Outcome.MATCHED_GTIN, 1L));
		assertThat(new ReferenceSnapshotService(folder.resolve("snapshots")).load(TestReferenceProvider.ID)
				.orElseThrow().entries().get("line-1").state()).isEqualTo(EntryState.PROJECTED);
	}

	@Test
	void categoryConflictIsRejectedAndKeptPending() {
		index.put(Long.valueOf(GTIN), product(GTIN, "tv"));

		ReferenceProjectionReport report = service(source()).project(TestReferenceProvider.ID, false);

		assertThat(report.getOutcomes()).containsExactly(Map.entry(Outcome.CATEGORY_CONFLICT, 1L));
		verifyNoInteractions(aggregator);
	}

	@Test
	void productWithoutVerticalIsProjectedAndCountedInconsistent() {
		index.put(Long.valueOf(GTIN), product(GTIN, null));

		ReferenceProjectionReport report = service(source()).project(TestReferenceProvider.ID, true);

		assertThat(report.getOutcomes()).containsExactly(Map.entry(Outcome.MATCHED_GTIN, 1L));
		assertThat(report.getInconsistentVertical()).isEqualTo(1);
		verify(repository, never()).addToFullindexationQueue(anyCollection());
	}

	/**
	 * GOU-4166: a record that no longer emits an attribute takes the stale value of its source off the product,
	 * and the value of another source wins again; an attribute still emitted is updated without a second source
	 * entry. Real attribute chain on the tv vertical, as {@code 8055776237671} on the beta.
	 */
	@Test
	void reprojectedRecordReplacesThePreviousContributionOfItsSource() throws Exception {
		String spareParts = "MINAVAILABILITYSPAREPARTSYEARS";
		StandardAggregator realAggregator = realAggregator();
		Product product = product(GTIN, "tv");
		DataFragment eprel = new DataFragment();
		eprel.setDatasourceName("eprel");
		eprel.setDatasourceConfigName("eprel");
		eprel.addReferentielAttribute(ReferentielKey.GTIN, GTIN);
		eprel.addAttribute(spareParts, "7", SourcedAttribute.UNDETERMINED_LANGUAGE, null);
		realAggregator.onDatafragment(eprel, product);
		index.put(Long.valueOf(GTIN), product);
		ReferenceProjectionService service = new ReferenceProjectionService(List.of(provider),
				new ReferenceDatasetsProperties(Map.of(TestReferenceProvider.ID, source())),
				new ReferenceSnapshotService(folder.resolve("snapshots")), repository, realAggregator,
				new BarcodeValidationService(), vertical -> UnaryOperator.identity(), null, folder.resolve("work"));

		provider.records = List.of(tvRecord(Map.of("DURABILITY_INDEX", "6.2", spareParts, "11")));
		service.project(TestReferenceProvider.ID, false);

		assertThat(sources(product, spareParts)).containsExactlyInAnyOrder(TestReferenceProvider.ID, "eprel");

		provider.records = List.of(tvRecord(Map.of("DURABILITY_INDEX", "6.8")));
		ReferenceProjectionReport second = service.project(TestReferenceProvider.ID, false);

		assertThat(second.getOutcomes()).containsExactly(Map.entry(Outcome.MATCHED_GTIN, 1L));
		IndexedAttribute minimum = product.getAttributes().getIndexed().get(spareParts);
		assertThat(minimum.getNumericValue()).isEqualTo(7.0);
		assertThat(minimum.getSource()).extracting(SourcedAttribute::getDataSourcename).containsExactly("eprel");
		assertThat(sources(product, spareParts)).containsExactly("eprel");
		IndexedAttribute durability = product.getAttributes().getIndexed().get("DURABILITY_INDEX");
		assertThat(durability.getNumericValue()).isEqualTo(6.8);
		assertThat(durability.getSource()).extracting(SourcedAttribute::getDataSourcename)
				.containsExactly(TestReferenceProvider.ID);
		assertThat(product.getSourceAttributions()).containsKey(TestReferenceProvider.ID);
		assertThat(product.getDatasourceCodes()).containsKey(TestReferenceProvider.ID);
	}

	private static ReferenceRecord tvRecord(Map<String, String> attributes) {
		return new ReferenceRecord("line-1", Set.of(GTIN), "ACME", Set.of("TV-1"), "tv", attributes, Map.of(),
				"https://example.org/line-1", Instant.parse("2026-11-30T00:00:00Z"), RecordState.ACTIVE);
	}

	private static List<String> sources(Product product, String attribute) {
		return product.getAttributes().getAll().get(attribute).getSource().stream()
				.map(SourcedAttribute::getDataSourcename).toList();
	}

	private static StandardAggregator realAggregator() {
		VerticalsConfigService verticals = new VerticalsConfigService(new SerialisationService(),
				Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
		BrandService brandService = Mockito.mock(BrandService.class);
		when(brandService.resolve(Mockito.anyString(), Mockito.anyMap()))
				.thenAnswer(invocation -> new Brand(invocation.getArgument(0, String.class).toUpperCase()));
		return new StandardAggregator(List.of(new AttributeRealtimeAggregationService(brandService,
				LoggerFactory.getLogger(ReferenceProjectionServiceTest.class), Mockito.mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER)), verticals);
	}

	/** P0-10: whatever the record holds, the fragment carries its attributes and the GTIN only. */
	@Test
	void fragmentCarriesNoPriceNoCategoryNoName() {
		ReferenceRecord record = TestReferenceProvider.record("line-1", GTIN, "washing-machine", "7.4");

		DataFragment fragment = ReferenceProjectionService.fragment(TestReferenceProvider.ID, product(GTIN, null), record);

		assertThat(fragment.getReferentielData()).isTrue();
		assertThat(fragment.getDatasourceName()).isEqualTo(TestReferenceProvider.ID);
		assertThat(fragment.getAttributes()).extracting(a -> a.getName()).containsExactly("DURABILITY_INDEX");
		assertThat(fragment.getPrice()).isNull();
		assertThat(fragment.getCategory()).isNull();
		assertThat(fragment.getNames()).isNullOrEmpty();
		assertThat(fragment.getResources()).isNullOrEmpty();
	}

	@Test
	void createModeAndEmptyWhitelistAreRefusedBeforeAnyRead() {
		ReferenceSourceProperties create = source();
		// CREATE stops the start of an enabled source: disabled, its dry run reaches the refusal.
		create.setEnabled(false);
		create.setProjection(ProjectionMode.CREATE);
		ReferenceSourceProperties nothing = source();
		nothing.setProject(List.of(ProjectionPart.NONE));

		ReferenceProjectionReport createReport = service(create).project(TestReferenceProvider.ID, true);
		ReferenceProjectionReport nothingReport = service(nothing).project(TestReferenceProvider.ID, true);

		assertThat(createReport.getImport().getAbortReason()).contains("P0-11");
		assertThat(nothingReport.getImport().getAbortReason()).contains("P0-10");
		assertThat(provider.reads).isZero();
		verifyNoInteractions(repository);
	}
}
