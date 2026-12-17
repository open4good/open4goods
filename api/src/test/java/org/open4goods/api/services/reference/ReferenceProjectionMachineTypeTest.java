package org.open4goods.api.services.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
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
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.model.attribute.ReferentielKey;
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
 * GOU-4327: {@code match: FAMILY} projection of ENERGY STAR on the ThinkPad E14 Gen 7 of the beta catalogue, with the
 * real provider, family resolver and matcher; the repository is mocked. ENERGY STAR certifies four Intel machine types
 * of the {@code THINKPAD E14 GEN 7} key ({@code 21U2} 11.0 kWh, {@code 21T9} twice 13.9 kWh, {@code 21SX} 14.5 kWh):
 * the key alone links all four to each product, whose values then conflict, and the beta product got none.
 */
class ReferenceProjectionMachineTypeTest {

	private static final String SOURCE = EnergyStarComputersProvider.ID;

	/** The beta product of row 20 of the measure of GOU-4297: catalogue model and all its titles, 17/12/2026. */
	private static final long E14_21U2 = 199272181576L;

	private static final long E14_21T9 = 2L;

	private static final long E14_WITHOUT_TYPE = 3L;

	@TempDir
	Path folder;

	private final Map<Long, Product> index = new HashMap<>();
	private ProductRepository repository;

	@BeforeEach
	void setUp() {
		repository = mock(ProductRepository.class);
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
		laptop(E14_21U2, "21U2002SFR",
				"Lenovo ThinkPad E14 Gen 7 21U2 - 14\" Core Ultra 5 226V 16 Go RAM 512 Go SSD Intel Arc Graphics 130V - Noir AZERTY",
				"Lenovo THINKPAD E14 G7 U5-226V",
				"Lenovo ThinkPad E14 Gen 7 (Intel) Copilot+ PC Intel Core Ultra 5 226V Ordinateur portable 356 cm (14) WUXGA 16 Go LPDDR5x-SDRA",
				"Lenovo Thinkpad E14 Gen 7 (intel) Copilot+ Pc 14\" Intel Core Ultra 5 16 Go Noir 512 Go",
				"ThinkPad E14 Gen 7 21U2 - Copilot+ PC - conception de charnière à 180 degrés - Intel Core Ultra 5 - 226V / jusqu'à 4.5 GHz - Win 11 Pro - Arc",
				"Lenovo ThinkPad E14 Gen 7 (21U2002SFR)",
				"Lenovo ThinkPad E14 Gen 7 (Intel) Copilot+ PC Intel Core Ultra 5 226V Ordinateur portable 35,6 cm (14\") WUXGA 16 Go LPDDR5x-SDRAM 512 Go SSD Wi-Fi 6E (802.11ax) Windows 11 Pro Noir Français",
				"Lenovo ThinkPad E14 Gen 7 (Intel) Copilot+ PC", "ThinkPad E14 Gen 7 (Intel) Copilot+ PC",
				"LENOVO ThinkPad E14 G7 Intel Core Ultra 5 226V 14p WUXGA 16Go 512Go S");
		laptop(E14_21T9, "21T9000AFR", "Lenovo ThinkPad E14 Gen 7 Intel Core Ultra 7 155H 32 Go 1 To");
		laptop(E14_WITHOUT_TYPE, null, "Lenovo ThinkPad E14 Gen 7 (Intel) Core Ultra 5 20GB Windows 11 21H2");
	}

	/**
	 * Each product of a machine type takes the record of its type; a product that writes none ("20GB" is a memory
	 * size, "21H2" a Windows version) is still linked by the four records and keeps no value.
	 */
	@Test
	void eachMachineTypeTakesItsOwnRecord() throws Exception {
		ReferenceProjectionReport report = service().project(SOURCE, false);

		assertThat(report.getImport().getAbortReason()).isNull();
		assertThat(record(E14_21U2)).isEqualTo("4480883");
		assertThat(record(E14_21T9)).isEqualTo("4015862");
		assertThat(record(E14_WITHOUT_TYPE)).isNull();
	}

	private String record(long id) {
		SourceAttribution attribution = index.get(id).getSourceAttributions().get(SOURCE);
		return attribution == null ? null : attribution.sourceRecordId();
	}

	private void laptop(long gtin, String model, String... titles) {
		Product product = new Product(gtin);
		product.setVertical("laptop");
		product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "LENOVO");
		if (model != null) {
			product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, model);
		}
		product.setOfferNames(Set.of(titles));
		index.put(gtin, product);
	}

	private ReferenceProjectionService service() throws Exception {
		Path file = Path.of(getClass().getResource("/model-family/gou-4327-energy-star.json").toURI());
		EnergyStarComputersProvider provider = new EnergyStarComputersProvider() {
			@Override
			public List<URI> resolveDownloadUrls() {
				return List.of();
			}

			@Override
			public Stream<ReferenceRecord> read(Path source, ReferenceImportReport report) throws IOException {
				return super.read(file, report);
			}
		};
		ReferenceSourceProperties source = new ReferenceSourceProperties();
		source.setEnabled(true);
		source.setProjection(ProjectionMode.ENRICH_EXISTING);
		source.setMatch(MatchMode.FAMILY);
		source.setProject(List.of(ProjectionPart.ATTRIBUTES));
		return new ReferenceProjectionService(List.of(provider), new ReferenceDatasetsProperties(Map.of(SOURCE, source)),
				new ReferenceSnapshotService(folder.resolve("snapshots")), repository, mock(StandardAggregator.class),
				new BarcodeValidationService(), vertical -> UnaryOperator.identity(), null, folder.resolve("work"));
	}
}
