package org.open4goods.api.config;

import org.open4goods.api.config.yml.OfferExpiryProperties;
import org.open4goods.api.services.FeedReadJournalService;
import org.open4goods.api.services.OfferExpiryByFeedRead;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wiring of the expiry of offers by feed read (GOU-4803). {@code api.offer-expiry.by-feed-read} is {@code off} by
 * default: the price aggregation then keeps the 48 h rule and one offer per (datasource name, condition).
 */
@Configuration
@EnableConfigurationProperties(OfferExpiryProperties.class)
public class OfferExpiryConfig {

	@Bean
	OfferExpiryByFeedRead offerExpiryByFeedRead(OfferExpiryProperties properties, FeedReadJournalService feedReadJournal) {
		return new OfferExpiryByFeedRead(properties.getByFeedRead(), properties.getMinVolumeRatio(), feedReadJournal);
	}
}
