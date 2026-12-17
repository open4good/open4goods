package org.open4goods.api.services.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.open4goods.api.services.reference.LaptopCoverageReport.BrandCoverage;
import org.open4goods.api.services.reference.LaptopCoverageReport.Link;
import org.open4goods.api.services.reference.LaptopCoverageReport.RegistryCounts;
import org.open4goods.api.services.reference.LaptopCoverageReport.RegistryCoverage;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.services.ExportReadReport;
import org.open4goods.services.productrepository.services.ProductRepository;

/**
 * GOU-3861: the coverage report on fixtures counts right and calls no write method. Real readers, resolver and matcher;
 * the registry files are rows of TCO {@code certificates.json} and ENERGY STAR {@code rxdj-2c88} read on 09/12/2026,
 * and EPEAT rows in the assumed shape with made-up values ({@code src/test/resources/laptop-coverage/}). Only the
 * population read is mocked: the repository must see that read and nothing else. The projection is read against
 * Elasticsearch by {@code ProductRepositoryAdaptiveExportIT}.
 */
class LaptopCoverageServiceTest {

	private final ProductRepository repository = mock(ProductRepository.class);
	private final List<Product> products = new ArrayList<>();

	@BeforeEach
	void setUp() {
		laptop(1, "ASUS", "ASUS Vivobook 16 X1605VA-MB123W Core i5"); // ENERGY STAR X1605V 15.4 and X1605VAP 13.4
		laptop(2, "Asus", "TUF Gaming A16 FA608UP-RV098W"); // EPEAT FA608 series
		laptop(3, "ASUS", "ASUS BR1204CGA-R80097 Chromebook"); // TCO BR1204C in G9 and G10
		laptop(4, "HP", "HP EliteBook 840 G9 Core i5 16 Go"); // TCO
		laptop(5, "HP", "HP EliteBook 840 G6 i5-8365U 16Go"); // EPEAT
		laptop(6, "DELL", "Dell Latitude 5430 Core i5 16 Go"); // TCO and EPEAT, not the Chromebook
		laptop(7, "Dell", "Dell Pro Rugged 14 PR514260 Core Ultra 5"); // ENERGY STAR, model number
		laptop(8, "Lenovo", "Lenovo ThinkPad P14s Gen 6 21QL Ryzen 7 PRO 8840HS"); // ENERGY STAR AMD only
		laptop(9, "LENOVO", "ThinkPad L13 Yoga Gen 3 Core i5"); // key, but TCO tells no processor: no link
		laptop(10, "Apple", "Apple MacBook Pro 14 M3");
		laptop(11, "Acer", "Acer Aspire 5 A515-58M"); // key since GOU-4312, no registry row
		laptop(12, "ASUS", "ASUS Vivobook 16 X1605VA", "ASUS Vivobook 16 M1605YA"); // ambiguous key
		laptop(13, "ASUS", "ASUS Zenbook 14 UX3405CA").setOffersCount(0); // no offer: out of the population
		laptop(14, null, "Ordinateur portable 15 pouces");
		laptop(15, "Huawei", "Huawei MateBook D 16 i5-12450H"); // no family rule
		when(repository.exportAllInVerticalsAdaptive(any(), any(), anyInt(), any(ExportReadReport.class)))
				.thenAnswer(invocation -> products.stream());
	}

	@Test
	void countsByRegistryAndBrandWithoutWriting() throws Exception {
		Path folder = fixtures();
		List<Path> files;
		try (Stream<Path> listed = Files.list(folder)) {
			files = listed.sorted().toList();
		}
		List<String> resolved = new ArrayList<>();

		LaptopCoverageReport report = new LaptopCoverageService(repository, () -> brand -> {
			resolved.add(brand);
			return brand.toUpperCase(Locale.ROOT);
		}, folder).run();

		assertThat(report.error()).isNull();
		assertThat(report.productsRead()).isEqualTo(15);
		assertThat(report.productsWithOffer()).isEqualTo(14);
		assertThat(report.keyOutcomes()).containsExactlyInAnyOrderEntriesOf(Map.of("FAMILY", 10L, "APPLE", 1L,
				"UNSUPPORTED_BRAND", 1L, "AMBIGUOUS", 1L, "NO_BRAND", 1L));
		assertThat(report.linkedByAny()).isEqualTo(8);
		// each brand is resolved once per run
		assertThat(resolved).doesNotHaveDuplicates();

		assertThat(report.registries()).extracting(RegistryCoverage::registry).containsExactly(
				LaptopRegistry.TCO_CERTIFIED, LaptopRegistry.ENERGY_STAR, LaptopRegistry.EPEAT);
		// rows, records, duplicates, without value, linking records, ambiguous records, linked, conflicts
		assertThat(counts(report.registries().get(0))).containsExactly(8L, 6L, 0L, 0L, 4L, 0L, 3L, 1L);
		assertThat(counts(report.registries().get(1))).containsExactly(7L, 6L, 0L, 0L, 4L, 1L, 3L, 1L);
		assertThat(counts(report.registries().get(2))).containsExactly(7L, 5L, 1L, 1L, 3L, 0L, 3L, 0L);
		assertThat(report.registries()).extracting(registry -> registry.sample().size()).containsExactly(4, 4, 3);
		assertThat(report.registries().get(0).sample()).contains(new Link("N922030040",
				"HP EliteBook 840 14 inch G9 Notebook PC | HSN-I45C-4", "ELITEBOOK 840 G9", new Product(4L).gtin(),
				"ELITEBOOK 840 G9", "HP EliteBook 840 G9 Core i5 16 Go"));
		// EPEAT: the record id, the product and its title, no registry data
		assertThat(report.registries().get(2).sample()).allSatisfy(link -> {
			assertThat(link.recordId()).isNotBlank();
			assertThat(link.recordModels()).isNull();
			assertThat(link.recordFamily()).isNull();
			assertThat(link.productFamily()).isNull();
		}).extracting(Link::gtin).containsExactlyInAnyOrder(new Product(2L).gtin(), new Product(5L).gtin(),
				new Product(6L).gtin());

		// products, with key, ambiguous keys, linked by any registry, key without link; most products first
		assertThat(report.brands()).extracting(BrandCoverage::brand).containsExactly("ASUS", "DELL", "HP", "LENOVO",
				"ACER", "APPLE", "HUAWEI", "NO_BRAND");
		assertThat(brand(report, "ASUS")).containsExactly(4L, 3L, 1L, 3L, 0L);
		assertThat(brand(report, "DELL")).containsExactly(2L, 2L, 0L, 2L, 0L);
		assertThat(brand(report, "HP")).containsExactly(2L, 2L, 0L, 2L, 0L);
		assertThat(brand(report, "LENOVO")).containsExactly(2L, 2L, 0L, 1L, 1L);
		assertThat(brand(report, "ACER")).containsExactly(1L, 1L, 0L, 0L, 1L);
		for (String none : List.of("APPLE", "HUAWEI", "NO_BRAND")) {
			assertThat(brand(report, none)).containsExactly(1L, 0L, 0L, 0L, 0L);
			assertThat(byRegistry(report, none)).containsOnlyKeys(LaptopRegistry.values()).allSatisfy(
					(registry, counts) -> assertThat(counts).isEqualTo(new RegistryCounts(0, 0, 0, 0)));
		}
		// by registry: linked, conflicts, ambiguous records, key without link
		assertThat(byRegistry(report, "ASUS")).containsExactlyInAnyOrderEntriesOf(Map.of(
				LaptopRegistry.TCO_CERTIFIED, new RegistryCounts(1, 1, 0, 2),
				LaptopRegistry.ENERGY_STAR, new RegistryCounts(1, 1, 1, 2),
				LaptopRegistry.EPEAT, new RegistryCounts(1, 0, 0, 2)));
		assertThat(byRegistry(report, "DELL")).containsExactlyInAnyOrderEntriesOf(Map.of(
				LaptopRegistry.TCO_CERTIFIED, new RegistryCounts(1, 0, 0, 1),
				LaptopRegistry.ENERGY_STAR, new RegistryCounts(1, 0, 0, 1),
				LaptopRegistry.EPEAT, new RegistryCounts(1, 0, 0, 1)));
		assertThat(byRegistry(report, "HP")).containsExactlyInAnyOrderEntriesOf(Map.of(
				LaptopRegistry.TCO_CERTIFIED, new RegistryCounts(1, 0, 0, 1),
				LaptopRegistry.ENERGY_STAR, new RegistryCounts(0, 0, 0, 2),
				LaptopRegistry.EPEAT, new RegistryCounts(1, 0, 0, 1)));
		// the ThinkPad L13 is keyed but no TCO record tells its processor
		assertThat(byRegistry(report, "LENOVO")).containsExactlyInAnyOrderEntriesOf(Map.of(
				LaptopRegistry.TCO_CERTIFIED, new RegistryCounts(0, 0, 0, 2),
				LaptopRegistry.ENERGY_STAR, new RegistryCounts(1, 0, 0, 1),
				LaptopRegistry.EPEAT, new RegistryCounts(0, 0, 0, 2)));

		// One read of the population, with the fields the family key needs, and no other call: nothing is written
		ArgumentCaptor<String[]> fields = ArgumentCaptor.forClass(String[].class);
		verify(repository).exportAllInVerticalsAdaptive(eq(List.of("laptop")), fields.capture(), eq(500),
				any(ExportReadReport.class));
		assertThat(fields.getValue()).containsExactlyInAnyOrder("id", "offersCount", "attributes.referentielAttributes",
				"offerNames", "akaBrands", "eprelDatas.supplierOrTrademark");
		verifyNoMoreInteractions(repository);
		try (Stream<Path> listed = Files.list(folder)) {
			assertThat(listed.sorted().toList()).isEqualTo(files);
		}
	}

	@Test
	void aRegistryWithoutFileIsReportedAbsent(@TempDir Path folder) throws Exception {
		Files.copy(fixtures().resolve(LaptopRegistry.TCO_CERTIFIED.file()),
				folder.resolve(LaptopRegistry.TCO_CERTIFIED.file()));

		LaptopCoverageReport report = service(folder).run();

		assertThat(report.registries()).extracting(RegistryCoverage::present).containsExactly(true, false, false);
		assertThat(report.registries().get(0).linkedProducts()).isEqualTo(3);
		assertThat(report.linkedByAny()).isEqualTo(3);
		assertThat(brand(report, "ASUS")).containsExactly(4L, 3L, 1L, 1L, 2L);
		assertThat(byRegistry(report, "ASUS")).containsOnlyKeys(LaptopRegistry.TCO_CERTIFIED);
	}

	@Test
	void anEmptyPopulationIsAnError() throws Exception {
		products.clear();

		LaptopCoverageReport report = service(fixtures()).run();

		assertThat(report.productsRead()).isZero();
		assertThat(report.error()).contains("No product read in the vertical laptop");
		assertThat(report.registries()).isEmpty();
	}

	@Test
	void aSecondRunIsRefusedAndAnErrorIsKept() throws Exception {
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		when(repository.exportAllInVerticalsAdaptive(any(), any(), anyInt(), any(ExportReadReport.class)))
				.thenAnswer(invocation -> {
					started.countDown();
					release.await(10, TimeUnit.SECONDS);
					throw new AssertionError("buffer");
				});
		LaptopCoverageService service = service(fixtures());

		assertThat(service.submit()).isTrue();
		assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
		assertThat(service.submit()).isFalse();
		assertThat(service.status().running()).isTrue();
		release.countDown();
		for (int i = 0; i < 200 && service.status().running(); i++) {
			Thread.sleep(50);
		}

		// An Error escapes run(): the report still tells it
		assertThat(service.status().running()).isFalse();
		assertThat(service.status().report().error()).isEqualTo("AssertionError: buffer");
		assertThat(service.status().report().productsRead()).isZero();
	}

	private LaptopCoverageService service(Path folder) {
		return new LaptopCoverageService(repository, () -> brand -> brand.toUpperCase(Locale.ROOT), folder);
	}

	private Path fixtures() throws Exception {
		return Path.of(getClass().getResource("/laptop-coverage").toURI());
	}

	private static List<Long> counts(RegistryCoverage registry) {
		return List.of(registry.rows(), registry.records(), registry.duplicates(), registry.withoutValue(),
				registry.linkingRecords(), registry.ambiguousRecords(), registry.linkedProducts(),
				registry.conflictProducts());
	}

	private static BrandCoverage find(LaptopCoverageReport report, String brand) {
		return report.brands().stream().filter(row -> row.brand().equals(brand)).findFirst().orElseThrow();
	}

	private static List<Long> brand(LaptopCoverageReport report, String brand) {
		BrandCoverage row = find(report, brand);
		return List.of(row.products(), row.withKey(), row.ambiguousKeys(), row.linkedByAny(), row.keyWithoutLink());
	}

	private static Map<LaptopRegistry, RegistryCounts> byRegistry(LaptopCoverageReport report, String brand) {
		return find(report, brand).byRegistry();
	}

	private Product laptop(long gtin, String brand, String... titles) {
		Product product = new Product(gtin);
		if (brand != null) {
			product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, brand);
		}
		product.setOfferNames(Set.of(titles));
		product.setOffersCount(1);
		products.add(product);
		return product;
	}
}
