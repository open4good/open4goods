package org.open4goods.api.services.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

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
import org.mockito.ArgumentCaptor;
import org.open4goods.api.services.reference.LaptopCoverageReport.BrandCoverage;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.services.ExportReadReport;
import org.open4goods.services.productrepository.services.ProductRepository;

/**
 * GOU-3861 (B1): the coverage report counts the family keys of the population by brand and calls no write method. Real
 * resolver and matcher; only the population read is mocked, and the repository must see that read and nothing else.
 * The projection is read against Elasticsearch by {@code ProductRepositoryAdaptiveExportIT}.
 */
class LaptopCoverageServiceTest {

	private final ProductRepository repository = mock(ProductRepository.class);
	private final List<Product> products = new ArrayList<>();

	@BeforeEach
	void setUp() {
		laptop(1, "ASUS", "ASUS Vivobook 16 X1605VA-MB123W Core i5");
		laptop(2, "Asus", "TUF Gaming A16 FA608UP-RV098W");
		laptop(3, "ASUS", "ASUS BR1204CGA-R80097 Chromebook");
		laptop(4, "HP", "HP EliteBook 840 G9 Core i5 16 Go");
		laptop(5, "HP", "HP EliteBook 840 G6 i5-8365U 16Go");
		laptop(6, "DELL", "Dell Latitude 5430 Core i5 16 Go");
		laptop(7, "Dell", "Dell Pro Rugged 14 PR514260 Core Ultra 5");
		laptop(8, "Lenovo", "Lenovo ThinkPad P14s Gen 6 21QL Ryzen 7 PRO 8840HS");
		laptop(9, "LENOVO", "ThinkPad L13 Yoga Gen 3 Core i5");
		laptop(10, "Apple", "Apple MacBook Pro 14 M3");
		laptop(11, "Acer", "Acer Aspire 5 A515-58M"); // no family rule
		laptop(12, "ASUS", "ASUS Vivobook 16 X1605VA", "ASUS Vivobook 16 M1605YA"); // ambiguous key
		laptop(13, "ASUS", "ASUS Zenbook 14 UX3405CA").setOffersCount(0); // no offer: out of the population
		laptop(14, null, "Ordinateur portable 15 pouces");
		when(repository.exportAllInVerticalsAdaptive(any(), any(), anyInt(), any(ExportReadReport.class)))
				.thenAnswer(invocation -> products.stream());
	}

	@Test
	void countsTheKeysByBrandWithoutWriting() {
		LaptopCoverageReport report = service().run();

		assertThat(report.error()).isNull();
		assertThat(report.productsRead()).isEqualTo(14);
		assertThat(report.productsWithOffer()).isEqualTo(13);
		assertThat(report.keyOutcomes()).containsExactlyInAnyOrderEntriesOf(Map.of("FAMILY", 9L, "APPLE", 1L,
				"UNSUPPORTED_BRAND", 1L, "AMBIGUOUS", 1L, "NO_BRAND", 1L));
		// brand, products, with key, ambiguous keys; most products first, then by name
		assertThat(report.brands()).containsExactly(
				new BrandCoverage("ASUS", 4, 3, 1),
				new BrandCoverage("DELL", 2, 2, 0),
				new BrandCoverage("HP", 2, 2, 0),
				new BrandCoverage("LENOVO", 2, 2, 0),
				new BrandCoverage("ACER", 1, 0, 0),
				new BrandCoverage("APPLE", 1, 0, 0),
				new BrandCoverage("NO_BRAND", 1, 0, 0));

		// One read of the population, with the fields the family key needs, and no other call: nothing is written
		ArgumentCaptor<String[]> fields = ArgumentCaptor.forClass(String[].class);
		verify(repository).exportAllInVerticalsAdaptive(eq(List.of("laptop")), fields.capture(), eq(500),
				any(ExportReadReport.class));
		assertThat(fields.getValue()).containsExactlyInAnyOrder("id", "offersCount", "attributes.referentielAttributes",
				"offerNames", "akaBrands", "eprelDatas.supplierOrTrademark");
		verifyNoMoreInteractions(repository);
	}

	@Test
	void anEmptyPopulationIsAnError() {
		products.clear();

		LaptopCoverageReport report = service().run();

		assertThat(report.productsRead()).isZero();
		assertThat(report.error()).contains("No product read in the vertical laptop");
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
		LaptopCoverageService service = service();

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

	private LaptopCoverageService service() {
		return new LaptopCoverageService(repository, brand -> brand.toUpperCase(Locale.ROOT));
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
