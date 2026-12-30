package org.open4goods.api.config;

import org.open4goods.api.config.yml.PriceExpirySweepProperties;
import org.open4goods.api.services.OfferExpiryByFeedRead;
import org.open4goods.api.services.PriceExpirySweepService;
import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * Wiring of the expired price sweep (GOU-3099). Off unless {@code api.price-expiry-sweep.enabled=true}: the PR
 * merges disabled, beta then production enable it by a separate configuration change.
 */
@Configuration
@EnableConfigurationProperties(PriceExpirySweepProperties.class)
@ConditionalOnProperty(prefix = "api.price-expiry-sweep", name = "enabled", havingValue = "true")
public class PriceExpirySweepConfig {

	@Bean
	PriceExpirySweepService priceExpirySweepService(ProductRepository productRepository,
			ElasticsearchClient elasticsearchClient, PriceExpirySweepProperties properties,
			@Value(Product.INDEX_NAME) String productIndex, ObjectProvider<OfferExpiryByFeedRead> offerExpiry) {
		// Same expiry of offers by feed read as the realtime aggregation (GOU-4803)
		return new PriceExpirySweepService(productRepository, elasticsearchClient, productIndex,
				properties.getPageSize(), properties.getMaxProductsPerPass(), offerExpiry.getIfAvailable(),
				properties.isHonourExpiresAt());
	}
}
