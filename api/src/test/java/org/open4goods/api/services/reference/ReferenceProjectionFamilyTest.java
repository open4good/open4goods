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
import org.open4goods.services.referencedatasets.model.EntryState;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;
import org.open4goods.services.referencedatasets.provider.TcoCertifiedProvider;
import org.open4goods.services.referencedatasets.service.ReferenceSnapshotService;

/**
 * GOU-4168: {@code match: FAMILY} projection of TCO Certified (plan 17, P0-12) with the real provider, family resolver
 * and matcher; the repository is mocked.
 */
class ReferenceProjectionFamilyTest {

	private static final String SOURCE = TcoCertifiedProvider.ID;

	/** HP ProBook 445 G11: the archived G9 certificate, then its active G10 renewal (certificates.json, 2026-12-12). */
	private static final String CERTIFICATES = """
			[{"status": "Archived", "number": "N924040471", "model_name": "HSN-Q39C-4", "sales_name": ["HP ProBook 445 14 inch G11 Notebook PC"], "certified_on": "2024-04-14", "expiry_date": "2026-04-14"},
			 {"status": "Active", "number": "N1026020221", "model_name": "HSN-Q39C-4", "sales_name": ["HP ProBook 445 14 inch G11 Notebook PC"], "certified_on": "2026-02-10", "expiry_date": "2027-04-14"}]
			""";

	@TempDir
	Path folder;

	private final Map<Long, Product> index = new HashMap<>();
	private ProductRepository repository;
	private StandardAggregator aggregator;
	private TcoCertifiedProvider provider;
	private int reads;

	@BeforeEach
	void setUp() throws IOException {
		Path file = Files.writeString(folder.resolve("certificates.json"), CERTIFICATES);
		provider = new TcoCertifiedProvider() {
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
		Product laptop = new Product(3760123456784L);
		laptop.setVertical("laptop");
		laptop.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "HP");
		laptop.setOfferNames(Set.of("HP ProBook 445 G11 14\" Ryzen 5 7535U 16 Go 512 Go SSD"));
		index.put(laptop.getId(), laptop);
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

	/** Plan 17 section 3: the active G10 certificate takes the product, the archived G9 one is not attached. */
	@Test
	void productKeepsTheActiveG10CertificateAndTheG9OneIsNotAttached() throws Exception {
		ReferenceProjectionReport report = service(true).project(SOURCE, false);

		assertThat(report.getOutcomes()).containsOnly(Map.entry(Outcome.MATCHED_FAMILY, 1L),
				Map.entry(Outcome.OUTRANKED, 1L));
		ArgumentCaptor<DataFragment> fragment = ArgumentCaptor.forClass(DataFragment.class);
		verify(aggregator, times(1)).onDatafragment(fragment.capture(), any(Product.class));
		assertThat(fragment.getValue().getAttributes()).extracting(a -> a.getName() + "=" + a.getValue())
				.containsExactlyInAnyOrder("TCO_CERTIFIED_GENERATION=10", "TCO_CERTIFIED_VALID_UNTIL=2027-04-14");
		SourceAttribution attribution = index.get(3760123456784L).getSourceAttributions().get(SOURCE);
		assertThat(attribution.sourceRecordId()).isEqualTo("N1026020221");
		assertThat(attribution.scope()).isEqualTo(SourceAttribution.Scope.FAMILY);
		assertThat(new ReferenceSnapshotService(folder.resolve("snapshots")).load(SOURCE).orElseThrow().entries())
				.hasEntrySatisfying("N1026020221", entry -> assertThat(entry.state()).isEqualTo(EntryState.PROJECTED))
				.hasEntrySatisfying("N924040471", entry -> assertThat(entry.state()).isEqualTo(EntryState.PENDING));
		verify(repository, times(1)).addToFullindexationQueue(anyCollection());
	}

	@Test
	void anUnchangedPassWritesNothing() throws Exception {
		ReferenceProjectionService service = service(true);
		service.project(SOURCE, false);

		ReferenceProjectionReport second = service.project(SOURCE, false);

		assertThat(second.getOutcomes()).containsEntry(Outcome.MATCHED_FAMILY, 1L);
		assertThat(second.getModifiedProducts()).isZero();
		verify(aggregator, times(1)).onDatafragment(any(DataFragment.class), any(Product.class));
		verify(repository, times(1)).addToFullindexationQueue(anyCollection());
	}

	/**
	 * Disabled, as shipped in beta and prod: a pass that writes is refused before any read, a dry run queues no product
	 * for indexation and saves no snapshot.
	 */
	@Test
	void aDisabledSourceWritesNoProduct() {
		ReferenceProjectionService service = service(false);

		ReferenceProjectionReport refused = service.project(SOURCE, false);

		assertThat(refused.getImport().getAbortReason()).contains("disabled");
		assertThat(reads).isZero();
		verifyNoInteractions(repository, aggregator);

		ReferenceProjectionReport dryRun = service.project(SOURCE, true);

		assertThat(dryRun.getOutcomes()).containsEntry(Outcome.MATCHED_FAMILY, 1L);
		verify(repository, never()).addToFullindexationQueue(anyCollection());
		assertThat(folder.resolve("snapshots")).doesNotExist();
	}

	@Test
	void recordsThatTieWithOtherValuesLeaveTheProductWithoutValue() {
		ReferenceRecord a = new ReferenceRecord("a", Set.of(), "HP", Set.of("m"), "laptop", Map.of("G", "9"), Map.of(),
				null, null, null);
		ReferenceRecord b = new ReferenceRecord("b", Set.of(), "HP", Set.of("m"), "laptop", Map.of("G", "10"), Map.of(),
				null, null, null);

		assertThat(ReferenceProjectionService.winner(List.of(a, b), null)).isNull();
		assertThat(ReferenceProjectionService.winner(List.of(a, b),
				(x, y) -> y.attributes().get("G").length() - x.attributes().get("G").length())).isSameAs(b);
	}
}
