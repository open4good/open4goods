package org.open4goods.api.config;

import java.util.List;

import org.open4goods.api.config.yml.SameProductSettings;
import org.open4goods.api.config.yml.TwinOffersSweepProperties;
import org.open4goods.api.services.TwinOffersSweepService;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.SameProductGroups;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * Wiring of the twin offers sweep (GOU-5504) on the verticals whose joined view is on, read at each pass.
 */
@Configuration
@EnableConfigurationProperties(TwinOffersSweepProperties.class)
public class TwinOffersSweepConfig {

	@Bean
	TwinOffersSweepService twinOffersSweepService(ProductRepository productRepository,
			ElasticsearchClient elasticsearchClient, TwinOffersSweepProperties properties,
			@Value(Product.INDEX_NAME) String productIndex, VerticalsConfigService verticalsConfigService,
			SameProductSettings sameProductSettings) {
		return new TwinOffersSweepService(productRepository, elasticsearchClient, productIndex,
				() -> enabledVerticals(verticalsConfigService, sameProductSettings), properties.getPageSize(),
				properties.getMaxWritesPerPass());
	}

	private static List<String> enabledVerticals(VerticalsConfigService verticals, SameProductSettings settings) {
		return verticals.getConfigsWithoutDefault().stream()
				.filter(vertical -> SameProductGroups.isEnabled(vertical, settings.enabledVerticals())
						|| VariantLines.isEnabled(vertical, settings.variantVerticals()))
				.map(VerticalConfig::getId).toList();
	}
}
