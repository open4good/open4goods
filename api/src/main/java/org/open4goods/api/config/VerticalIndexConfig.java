package org.open4goods.api.config;

import java.time.Clock;

import org.open4goods.api.config.yml.ProductIndexProperties;
import org.open4goods.api.services.productindex.GlobalVerticalIndexCopier;
import org.open4goods.api.services.productindex.VerticalIndexManager;
import org.open4goods.api.services.productindex.VerticalIndexMappingFactory;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;

/**
 * Wiring of the vertical products indexes (ADR 0026, lots 2a and 3). With {@code product-index.vertical-indexes}
 * empty (profiles dev and local), the manager touches nothing.
 */
@Configuration
@EnableConfigurationProperties(ProductIndexProperties.class)
public class VerticalIndexConfig {

	@Bean
	VerticalIndexMappingFactory verticalIndexMappingFactory() {
		return new VerticalIndexMappingFactory();
	}

	@Bean
	VerticalIndexManager verticalIndexManager(ElasticsearchOperations elasticsearchOperations,
			VerticalsConfigService verticalsConfigService, VerticalIndexMappingFactory verticalIndexMappingFactory,
			ProductRepository productRepository, ProductIndexProperties properties) {
		return new VerticalIndexManager(elasticsearchOperations, verticalsConfigService, verticalIndexMappingFactory,
				new GlobalVerticalIndexCopier(productRepository), properties.getVerticalIndexes(), Clock.systemUTC());
	}
}
