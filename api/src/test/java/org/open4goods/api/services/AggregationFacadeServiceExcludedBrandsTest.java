package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.LongStream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.commons.services.BarcodeForensicsService;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.commons.services.Gs1PrefixService;
import org.open4goods.commons.services.textgen.BlablaService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.workers.ProductWrite;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.query.Query;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * GOU-4179: products without vertical kept a brand excluded after their last full aggregation (SUPERMERCHANTEU on
 * 781462215590 and 8434077170199 in beta on 12/12). No vertical batch loads them, and an unchanged offer only gets a
 * partial update (price, offers count, {@code lastChange}), which never replays the brand election.
 * {@link AggregationFacadeService#sanitizeExcludedBrandsOutsideVerticals} re-aggregates them with the real standard
 * chain and the shipped {@code _default.yml}. The query runs against Elasticsearch in
 * {@code ProductRepositoryExcludedBrandIT}.
 */
class AggregationFacadeServiceExcludedBrandsTest {

	/** Verticals and brand exclusions as shipped in the {@code verticals} module. */
	private static VerticalsConfigService realVerticals;

	@TempDir
	Path logs;

	private ProductRepository repository;
	private AggregationFacadeService facade;

	/** Products the index holds without vertical, by stored brand. */
	private final Map<String, List<Product>> stored = new HashMap<>();

	@BeforeAll
	static void loadRealVerticals() {
		realVerticals = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver());
	}

	@BeforeEach
	@SuppressWarnings("unchecked")
	void setUp() {
		IndexationConfig indexationConfig = new IndexationConfig();
		indexationConfig.setProductWorkers(0);
		indexationConfig.setPartialProductWorkers(0);
		ElasticsearchOperations elasticsearchOperations = mock(ElasticsearchOperations.class);
		SearchHits<Product> noHit = mock(SearchHits.class);
		when(elasticsearchOperations.search(any(Query.class), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO))))
				.thenReturn(noHit);
		lenient().when(elasticsearchOperations.getIndexCoordinatesFor(Product.class))
				.thenReturn(IndexCoordinates.of(Product.DEFAULT_REPO));
		repository = spy(new ProductRepository(indexationConfig, elasticsearchOperations));
		doAnswer(inv -> (long) stored.getOrDefault(inv.<String>getArgument(0), List.of()).size()).when(repository)
				.countWithoutVerticalByBrand(anyString());
		doAnswer(inv -> stored.getOrDefault(inv.<String>getArgument(0), List.of()).stream()).when(repository)
				.getProductsWithoutVerticalByBrand(anyString());

		BrandService brandService = mock(BrandService.class);
		when(brandService.resolve(anyString(), anyMap()))
				.thenAnswer(inv -> new Brand(inv.getArgument(0, String.class).toUpperCase()));
		when(brandService.reviewedCanonicalName(any())).thenReturn(Optional.empty());

		ApiProperties apiProperties = new ApiProperties();
		apiProperties.setRootFolder(logs + "/");
		BarcodeValidationService barcodes = new BarcodeValidationService();
		Gs1PrefixService gs1 = mock(Gs1PrefixService.class);
		facade = spy(new AggregationFacadeService(repository, apiProperties, gs1, realVerticals, barcodes, brandService,
				mock(BlablaService.class), mock(IcecatFeatureResolver.class), new BarcodeForensicsService(barcodes, gs1),
				ShippedSourceClasses.RESOLVER));
	}

	/** A product without vertical as the realtime aggregation stored it before the exclusion: one offer. */
	private Product stored(long id, String brand, String otherSource, String otherBrand) {
		Product product = new Product(id);
		product.setOffersCount(1);
		product.addBrand(null, brand, null, null);
		if (otherSource != null) {
			product.addBrand(otherSource, otherBrand, null, null);
		}
		stored.computeIfAbsent(brand, b -> new ArrayList<>()).add(product);
		return product;
	}

	private List<Product> fullQueue() {
		return repository.getFullProductQueue().stream().map(ProductWrite::product).toList();
	}

	@Test
	void theBrandOfAnotherSourceTakesTheSlotOfTheExcludedOne() {
		Product chauvet = stored(781462215590L, "SUPERMERCHANTEU", "darty.com", "CHAUVET");
		Product sellerOnly = stored(8434077170199L, "SUPERMERCHANTEU", "joom.com", "SUPERMERCHANTEU");

		long queued = facade.sanitizeExcludedBrandsOutsideVerticals(realVerticals.getDefaultConfig().getBrandsExclusion(),
				1000);

		assertThat(queued).isEqualTo(2);
		assertThat(fullQueue()).containsExactlyInAnyOrder(chauvet, sellerOnly);
		assertThat(chauvet.brand()).isEqualTo("CHAUVET");
		assertThat(chauvet.getVertical()).isNull();
		assertThat(sellerOnly.brand()).isNullOrEmpty();
		assertThat(sellerOnly.getAkaBrands()).isEmpty();
	}

	@Test
	void theBrandsWithTheFewestProductsGoFirstUpToTheBound() {
		LongStream.of(4006381333931L, 3017620422003L, 5449000000996L).forEach(id -> stored(id, "MANOMANO FR", null, null));
		Product mulan = stored(840023259609L, "MULAN COSMETIC", "rueducommerce.fr", "Motorola");

		long queued = facade.sanitizeExcludedBrandsOutsideVerticals(Set.of("ManoMano FR", "Mulan Cosmetic"), 2);

		// The Motorola sold by a Joom seller is re-aggregated even though an older exclusion has more products waiting
		InOrder order = inOrder(repository);
		order.verify(repository).getProductsWithoutVerticalByBrand("MULAN COSMETIC");
		order.verify(repository).getProductsWithoutVerticalByBrand("MANOMANO FR");
		assertThat(queued).isEqualTo(2);
		assertThat(fullQueue()).hasSize(2).contains(mulan);
		assertThat(mulan.brand()).isEqualTo("MOTOROLA");
	}

	@Test
	void aProductTheChainSkipsIsNotWrittenAndDoesNotStopTheOthers() {
		Product invalidGtin = stored(1234L, "MANOMANO FR", null, null);
		Product valid = stored(3017620422003L, "MANOMANO FR", "darty.com", "Ferrero");

		long queued = facade.sanitizeExcludedBrandsOutsideVerticals(Set.of("MANOMANO FR"), 1000);

		// The invalid barcode makes IdentityAggregationService skip the product: it keeps its brand until the next run
		assertThat(queued).isEqualTo(1);
		assertThat(fullQueue()).containsExactly(valid);
		assertThat(valid.brand()).isEqualTo("FERRERO");
		assertThat(invalidGtin.brand()).isEqualTo("MANOMANO FR");
	}

	@Test
	void aBrandHoldingNoProductIsNotRead() {
		long queued = facade.sanitizeExcludedBrandsOutsideVerticals(Set.of("TECHSALES"), 1000);

		assertThat(queued).isZero();
		verify(repository).countWithoutVerticalByBrand("TECHSALES");
		verify(repository, never()).getProductsWithoutVerticalByBrand(anyString());
		assertThat(fullQueue()).isEmpty();
	}
}
