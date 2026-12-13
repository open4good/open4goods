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
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.api.services.reference.ReferenceProjectionReport.Outcome;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.SourceAttribution;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.services.ProductRepository.AggregationLookup;
import org.open4goods.services.referencedatasets.config.yml.MatchMode;
import org.open4goods.services.referencedatasets.config.yml.ProjectionMode;
import org.open4goods.services.referencedatasets.config.yml.ProjectionPart;
import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.open4goods.services.referencedatasets.config.yml.ReferenceSourceProperties;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;
import org.open4goods.services.referencedatasets.provider.EnergyStarComputersProvider;
import org.open4goods.services.referencedatasets.service.ReferenceSnapshotService;

/**
 * GOU-4181: {@code match: FAMILY} projection of ENERGY STAR computers (plan 14 section 11) with the real provider,
 * family resolver and matcher; the repository is mocked.
 */
class ReferenceProjectionEnergyStarTest {

	private static final String SOURCE = EnergyStarComputersProvider.ID;

	/** The two rows of one family, {@code rxdj-2c88} on 2026-12-12. */
	static final String ROWS = """
			[{"pd_id": "4439213", "brand_name": "ASUS", "model_name": "X1605V", "model_number": "X1605V", "processor_brand": "Intel", "type": "Notebook", "tec_of_model_kwh": "15.4", "date_certified": "2025-06-24T00:00:00.000"},
			 {"pd_id": "4517949", "brand_name": "ASUS", "model_name": "X1605VAP", "model_number": "X1605VAP", "processor_brand": "Intel", "type": "Notebook", "tec_of_model_kwh": "13.4", "date_certified": "2025-12-10T00:00:00.000"}]
			""";

	private static final long VAP = 3760123456845L;
	private static final long VA = 3760123456852L;
	private static final long V = 3760123456869L;

	@TempDir
	Path folder;

	private final Map<Long, Product> index = new HashMap<>();
	private ProductRepository repository;
	private StandardAggregator aggregator;
	private EnergyStarComputersProvider provider;
	private int reads;

	@BeforeEach
	void setUp() throws IOException {
		Path file = Files.writeString(folder.resolve("computers.json"), ROWS);
		provider = new EnergyStarComputersProvider() {
			@Override
			public List<URI> resolveDownloadUrls() {
				return List.of();
			}

			@Override
			public Stream<ReferenceRecord> read(Path source, ReferenceImportReport report) throws IOException {
				reads++;
				return super.read(file, report);
			}
		};
		repository = mock(ProductRepository.class);
		aggregator = mock(StandardAggregator.class);
		when(repository.exportAllInVerticalsAdaptive(eq(List.of("laptop")), any(), anyInt(), any()))
				.thenAnswer(invocation -> index.values().stream());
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
		for (Product laptop : laptops()) {
			index.put(laptop.getId(), laptop);
		}
	}

	/** An {@code X1605VAP}, an {@code X1605VA} and an {@code X1605V} of the laptop vertical. */
	static List<Product> laptops() {
		return List.of(laptop(VAP, null, "ASUS Vivobook 16 X1605VAP-MB024W Intel Core 5"),
				laptop(VA, "X1605VA-MB123W", "ASUS Vivobook 16 X1605VA Intel Core i5"),
				laptop(V, null, "ASUS Vivobook 16 X1605V Intel Core i5"));
	}

	private static Product laptop(long gtin, String model, String title) {
		Product product = new Product(gtin);
		product.setVertical("laptop");
		product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "ASUS");
		if (model != null) {
			product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, model);
		}
		product.setOfferNames(Set.of(title));
		return product;
	}

	private ReferenceProjectionService service(boolean enabled) {
		ReferenceSourceProperties source = new ReferenceSourceProperties();
		source.setEnabled(enabled);
		source.setProjection(ProjectionMode.ENRICH_EXISTING);
		source.setMatch(MatchMode.FAMILY);
		source.setProject(List.of(ProjectionPart.ATTRIBUTES));
		return new ReferenceProjectionService(List.of(provider), new ReferenceDatasetsProperties(Map.of(SOURCE, source)),
				new ReferenceSnapshotService(folder.resolve("snapshots")), repository, aggregator,
				new BarcodeValidationService(), vertical -> UnaryOperator.identity(), null, folder.resolve("work"));
	}

	/**
	 * Criterion 1: the full code of the {@code X1605VAP} decides its row, 13.4; an {@code X1605VA} or an {@code X1605V}
	 * may be an {@code X1605VAP}, nothing decides, they get nothing.
	 */
	@Test
	void theX1605VapTakesItsRowAndTheWiderCodesGetNothing() throws Exception {
		ReferenceProjectionReport report = service(true).project(SOURCE, false);

		assertThat(report.getOutcomes()).containsOnly(Map.entry(Outcome.MATCHED_FAMILY, 1L),
				Map.entry(Outcome.OUTRANKED, 1L));
		assertThat(report.getFamilyConflicts()).isEqualTo(2);
		ArgumentCaptor<DataFragment> fragment = ArgumentCaptor.forClass(DataFragment.class);
		ArgumentCaptor<Product> product = ArgumentCaptor.forClass(Product.class);
		verify(aggregator, times(1)).onDatafragment(fragment.capture(), product.capture());
		assertThat(product.getValue().getId()).isEqualTo(VAP);
		assertThat(fragment.getValue().getAttributes()).extracting(a -> a.getName() + "=" + a.getValue())
				.containsExactlyInAnyOrder(EnergyStarComputersProvider.TEC + "=13.4",
						EnergyStarComputersProvider.SPEC_VERSION + "=9");
		SourceAttribution attribution = index.get(VAP).getSourceAttributions().get(SOURCE);
		assertThat(attribution.sourceRecordId()).isEqualTo("4517949");
		assertThat(attribution.scope()).isEqualTo(SourceAttribution.Scope.FAMILY);
		assertThat(index.get(VA).getSourceAttributions()).doesNotContainKey(SOURCE);
		assertThat(index.get(V).getSourceAttributions()).doesNotContainKey(SOURCE);
	}

	/**
	 * Criterion 2: disabled, as shipped in beta and prod, a pass that writes is refused before any read, a dry run
	 * queues no product for indexation and saves no snapshot.
	 */
	@Test
	void aDisabledSourceWritesNoProduct() throws Exception {
		ReferenceProjectionService service = service(false);

		ReferenceProjectionReport refused = service.project(SOURCE, false);

		assertThat(refused.getImport().getAbortReason()).contains("disabled");
		assertThat(reads).isZero();
		verifyNoInteractions(repository, aggregator);

		ReferenceProjectionReport dryRun = service.project(SOURCE, true);

		assertThat(dryRun.getOutcomes()).containsEntry(Outcome.MATCHED_FAMILY, 1L);
		// A dry run reads and aggregates in memory: nothing reaches the index
		verify(repository, never()).addToFullindexationQueue(anyCollection());
		assertThat(folder.resolve("snapshots")).doesNotExist();
	}
}
