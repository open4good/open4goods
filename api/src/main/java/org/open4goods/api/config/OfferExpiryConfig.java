package org.open4goods.api.config;

import org.open4goods.api.config.yml.OfferExpiryProperties;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.services.FeedReadJournalService;
import org.open4goods.api.services.FeedReadSweepService;
import org.open4goods.api.services.OfferExpiryByFeedRead;
import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.type.AnnotatedTypeMetadata;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * Wiring of the expiry of offers by feed read (GOU-4803). {@code api.offer-expiry.by-feed-read} is {@code off} by
 * default: the price aggregation then keeps the 48 h rule and one offer per (datasource name, condition), and no sweep
 * by feed read exists.
 */
@Configuration
@EnableConfigurationProperties(OfferExpiryProperties.class)
public class OfferExpiryConfig {

	@Bean
	OfferExpiryByFeedRead offerExpiryByFeedRead(OfferExpiryProperties properties, FeedReadJournalService feedReadJournal) {
		feedReadJournal.setSettleTimeout(properties.getSettleTimeout());
		return new OfferExpiryByFeedRead(properties.getByFeedRead(), properties.getMinVolumeRatio(), feedReadJournal);
	}

	@Bean
	@Conditional(SweepEnabled.class)
	FeedReadSweepService feedReadSweepService(ProductRepository productRepository, ElasticsearchClient elasticsearchClient,
			OfferExpiryProperties properties, @Value(Product.INDEX_NAME) String productIndex,
			FeedReadJournalService feedReadJournal, OfferExpiryByFeedRead offerExpiryByFeedRead) {
		return new FeedReadSweepService(productRepository, elasticsearchClient, productIndex,
				properties.getSweepPageSize(), properties.getByFeedRead(), feedReadJournal, offerExpiryByFeedRead);
	}

	/** True in dry run and on, as bound ({@code off}, and the YAML boolean {@code off}, are {@link Mode#OFF}). */
	static class SweepEnabled implements Condition {

		@Override
		public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
			return Binder.get(context.getEnvironment()).bind("api.offer-expiry.by-feed-read", Mode.class)
					.map(mode -> mode != Mode.OFF).orElse(false);
		}
	}
}
