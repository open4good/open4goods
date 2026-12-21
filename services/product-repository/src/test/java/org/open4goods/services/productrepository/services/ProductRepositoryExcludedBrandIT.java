package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.ElasticsearchTestConverters;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;

import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * GOU-4179: the products without vertical still holding an excluded brand are found by their stored brand, and only
 * them, against a real Elasticsearch with the production {@code product-mappings.json}.
 * Run by failsafe (profile {@code it}, PR job "Integration tests"):
 * {@code mvn -Pit verify -pl services/product-repository -am -Dit.test=ProductRepositoryExcludedBrandIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class ProductRepositoryExcludedBrandIT {

	private static ElasticsearchOperations operations;
	private static ProductRepository repository;

	@BeforeAll
	static void createIndex() {
		ClientConfiguration clientConfiguration = ClientConfiguration.builder()
				.connectedTo(SharedElasticsearchContainer.httpHostAddress())
				.build();
		operations = new ElasticsearchTemplate(ElasticsearchClients.createImperative(
				Rest5Clients.getRest5Client(clientConfiguration), null, new Jackson3JsonpMapper()),
				ElasticsearchTestConverters.springBootConverter());
		operations.indexOps(Product.class).createWithMapping();
		repository = new ProductRepository(operations);
	}

	/** A product as stored by the realtime aggregation: its first brand in the referentiel slot. */
	private static Product branded(long id, String vertical, String brand, String otherSource, String otherBrand) {
		Product product = new Product(id);
		product.setVertical(vertical);
		product.setOffersCount(1);
		product.addBrand(null, brand, null, null);
		if (otherSource != null) {
			product.addBrand(otherSource, otherBrand, null, null);
		}
		return product;
	}

	@Test
	void findsTheProductsWithoutVerticalHoldingTheBrand() {
		// The two products read on the beta on 12/12 (GOU-4179), without vertical
		Product chauvet = branded(781462215590L, null, "SuperMerchantEU", "darty.com", "Chauvet");
		Product sellerOnly = branded(8434077170199L, null, "SUPERMERCHANTEU", null, null);
		Product ofAVertical = branded(840353922273L, "smartphones", "SUPERMERCHANTEU", null, null);
		Product otherSeller = branded(8445648341085L, null, "SUPERMERCHANTPL", null, null);
		Product inAkaBrandsOnly = branded(5901234123457L, null, "CHAUVET", "joom.com", "SUPERMERCHANTEU");
		operations.save(List.of(chauvet, sellerOnly, ofAVertical, otherSeller, inAkaBrandsOnly),
				IndexCoordinates.of(Product.INDEX_ALIAS));
		operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();

		assertThat(repository.countWithoutVerticalByBrand("SUPERMERCHANTEU")).isEqualTo(2);
		assertThat(repository.countWithoutVerticalByBrand("SUPERMERCHANTPL")).isEqualTo(1);
		assertThat(repository.countWithoutVerticalByBrand("MULAN COSMETIC")).isZero();
		List<Product> read;
		try (Stream<Product> stream = repository.getProductsWithoutVerticalByBrand("SUPERMERCHANTEU")) {
			read = stream.toList();
		}
		assertThat(read).extracting(Product::getId).containsExactlyInAnyOrder(781462215590L, 8434077170199L);
		// Complete products are read: the brand election needs the alternate brands
		assertThat(read).filteredOn(p -> p.getId() == 781462215590L).singleElement()
				.satisfies(p -> assertThat(p.getAkaBrands()).containsEntry("darty.com", "CHAUVET"));
	}
}
