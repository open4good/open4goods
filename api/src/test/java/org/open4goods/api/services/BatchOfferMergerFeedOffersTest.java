package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.Product;

/**
 * GOU-4803: the batch merges the realtime offers kept for another feed of their name ({@code price.feedOffers}) as it
 * merges the shown ones, so a batch write never drops them.
 */
class BatchOfferMergerFeedOffersTest {

	@Test
	void theCopyOfTheRealtimePricesKeepsTheOffersOfTheOtherFeeds() {
		AggregatedPrices realtime = new AggregatedPrices();
		realtime.getOffers().add(offer("darty.com", 479, 1_000L));
		realtime.getFeedOffers().add(offer("darty.com", 489, 1_000L));

		AggregatedPrices copy = BatchOfferMerger.copyOf(realtime);

		assertThat(copy.getFeedOffers()).containsExactlyElementsOf(realtime.getFeedOffers());
		copy.getFeedOffers().clear();
		assertThat(realtime.getFeedOffers()).as("independent copy").hasSize(1);
	}

	@Test
	void theOffersAddedByTheBatchIncludeThoseKeptForAnotherFeed() {
		Product product = new Product(1L);
		product.getPrice().getOffers().add(offer("darty.com", 479, 500L));
		AggregatedPrice addedApart = offer("darty.com", 489, 2_000L);
		product.getPrice().getFeedOffers().add(addedApart);

		assertThat(BatchOfferMerger.offersAddedSince(product, 1_000L)).containsExactly(addedApart);
	}

	private static AggregatedPrice offer(String datasource, double price, long seenAt) {
		AggregatedPrice offer = new AggregatedPrice(price, Currency.EUR);
		offer.setDatasourceName(datasource);
		offer.setTimeStamp(seenAt);
		return offer;
	}
}
