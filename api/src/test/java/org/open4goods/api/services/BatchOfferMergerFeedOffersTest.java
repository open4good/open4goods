package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.model.localization.Market;
import org.open4goods.model.localization.SecondMarket;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.MarketPrices;
import org.open4goods.model.price.PriceHistory;
import org.open4goods.model.product.Product;

/**
 * GOU-4803: the batch merges the offers kept for another feed of their name ({@code price.feedOffers}) apart from the
 * shown ones, so a batch write never drops them nor makes them candidates to the display in dry run.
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

	/** Kept apart from the offers added by the batch: in dry run they never become candidates to the display. */
	@Test
	void theOffersAddedByTheBatchForAnotherFeedAreKeptApart() {
		Product product = new Product(1L);
		AggregatedPrice added = offer("darty.com", 479, 2_000L);
		product.getPrice().getOffers().add(added);
		product.getPrice().getOffers().add(offer("fnac.com", 469, 500L));
		AggregatedPrice addedApart = offer("darty.com", 489, 2_000L);
		product.getPrice().getFeedOffers().add(addedApart);

		assertThat(BatchOfferMerger.offersAddedSince(product, 1_000L)).containsExactly(added);
		assertThat(BatchOfferMerger.feedOffersAddedSince(product, 1_000L)).containsExactly(addedApart);
	}

	/** GOU-4375: the copy carries the prices of every market, and a change of the copy leaves the original as it is. */
	@Test
	void theCopyOfTheRealtimePricesKeepsEveryMarket() {
		AggregatedPrices realtime = new AggregatedPrices();
		realtime.addOffer(offer("darty.com", 479, 1_000L));
		AggregatedPrice austrian = austrian(offer("mediamarkt.at", 459, 1_000L));
		realtime.addOffer(austrian);
		MarketPrices prices = (MarketPrices) realtime.forMarket(Market.AT);
		prices.setMinPrice(austrian);
		prices.setOffersCount(1);
		prices.getNewPricehistory().add(new PriceHistory(1_000L, 459.0, "mediamarkt.at"));

		AggregatedPrices copy = BatchOfferMerger.copyOf(realtime);

		MarketPrices copied = (MarketPrices) copy.forMarket(Market.AT);
		assertThat(copied.getOffers()).containsExactly(austrian);
		assertThat(copied.getMinPrice()).isSameAs(austrian);
		assertThat(copied.getOffersCount()).isEqualTo(1);
		assertThat(copied.getNewPricehistory()).hasSize(1);
		copied.getOffers().clear();
		copied.getNewPricehistory().clear();
		assertThat(prices.getOffers()).as("independent copy").hasSize(1);
		assertThat(prices.getNewPricehistory()).as("independent copy").hasSize(1);
		assertThat(BatchOfferMerger.copyOf(new AggregatedPrices()).getMarkets()).isNull();
	}

	@Test
	void theOffersAddedByTheBatchAreThoseOfEveryMarket() {
		Product product = new Product(1L);
		AggregatedPrice french = offer("amazon.fr", 479, 2_000L);
		AggregatedPrice austrian = austrian(offer("amazon.de", 459, 2_000L));
		product.getPrice().addOffer(french);
		product.getPrice().addOffer(austrian);
		product.getPrice().addOffer(austrian(offer("mediamarkt.at", 449, 500L)));
		// GOU-5237: the offer a French row also gives in Belgium
		AggregatedPrice belgian = french.forSecondMarket(new SecondMarket(Market.BE, Set.of("tv")));
		product.getPrice().addOffer(belgian);

		assertThat(BatchOfferMerger.offersAddedSince(product, 1_000L)).containsExactly(french, austrian, belgian);
	}

	private static AggregatedPrice austrian(AggregatedPrice offer) {
		offer.setMarket(Market.AT);
		return offer;
	}

	private static AggregatedPrice offer(String datasource, double price, long seenAt) {
		AggregatedPrice offer = new AggregatedPrice(price, Currency.EUR);
		offer.setDatasourceName(datasource);
		offer.setTimeStamp(seenAt);
		return offer;
	}
}
