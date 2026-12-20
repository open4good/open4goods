package org.open4goods.api.config;

import java.time.Clock;

import org.open4goods.api.config.yml.ProductIndexProperties;
import org.open4goods.api.services.productindex.VerticalIndexCopier;
import org.open4goods.api.services.productindex.VerticalIndexManager;
import org.open4goods.api.services.productindex.VerticalIndexMappingFactory;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;

/**
 * Wiring of the vertical products indexes (ADR 0026, lot 2a). With {@code product-index.vertical-indexes} empty, the
 * default, the manager touches nothing.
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
			ProductIndexProperties properties) {
		return new VerticalIndexManager(elasticsearchOperations, verticalsConfigService, verticalIndexMappingFactory,
				pendingCopier(), properties.getVerticalIndexes(), Clock.systemUTC());
	}

	/**
	 * The copy from the global index comes with the {@code ProductIndexWriter} (lot 2b). Until then nothing writes a
	 * vertical index: a rebuilt index starts empty, like a created one.
	 */
	private static VerticalIndexCopier pendingCopier() {
		return (verticalId, targetIndex, since) -> LoggerFactory.getLogger(VerticalIndexManager.class).warn(
				"Vertical index: copy of {} into {} not implemented before lot 2b, the index starts empty", verticalId,
				targetIndex);
	}
}
