package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.services.aggregation.services.realtime.PriceAggregationService;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.localization.Market;
import org.open4goods.model.localization.SecondMarket;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.MarketPrices;
import org.open4goods.model.price.Price;
import org.open4goods.model.price.PriceHistory;
import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.services.ProductRepository.OfferState;
import org.slf4j.LoggerFactory;

/**
 * GOU-4803: the batch merges the offers kept for another feed of their name ({@code price.feedOffers}) apart from the
 * shown ones, so a batch write never drops them nor makes them candidates to the display in dry run.
 */
class BatchOfferMergerFeedOffersTest {

	@TempDir
	Path folder;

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

	/**
	 * GOU-5438: a feed read again during the batch. The batch, which loaded the product before and added an Amazon offer,
	 * computes the prices of the realtime offers again and gives the same offer of the merchant.
	 */
	@ParameterizedTest
	@EnumSource(value = Mode.class, names = { "DRY_RUN", "ON" })
	void theBatchGivesTheSameOfferAsTheRealtimeWhenAFeedWasReadAgain(Mode mode) throws Exception {
		long hour = 3_600_000L;
		long now = System.currentTimeMillis();
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), Clock.systemUTC());
		PriceAggregationService aggregation = new PriceAggregationService(LoggerFactory.getLogger(getClass()), null,
				new OfferExpiryByFeedRead(mode, 0.7, journal));
		Product realtime = new Product(1L);
		aggregation.onDataFragment(fragment("darty.yml | b", 100, now - 18 * hour, null), realtime, null);
		aggregation.onDataFragment(fragment("darty.yml | a", 90, now - 17 * hour, null), realtime, null);
		Product batch = new Product(1L);
		batch.setLastChange(now - 2 * hour);
		batch.setPrice(BatchOfferMerger.copyOf(realtime.getPrice()));
		batch.getPrice().addOffer(offer("amazon.fr", 130, now - hour));
		aggregation.onDataFragment(fragment("darty.yml | a", 120, now - hour, now - hour), realtime, null);
		ProductRepository repository = mock(ProductRepository.class);
		when(repository.newerOfferStates(any(), any()))
				.thenReturn(Map.of(1L, new OfferState(now, realtime.getPrice(), realtime.getOffersCount())));

		new BatchOfferMerger(repository, aggregation).apply(List.of(batch), Map.of());

		assertThat(realtime.getPrice().getOffers()).extracting(AggregatedPrice::getPrice).containsExactly(100d);
		assertThat(batch.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName, AggregatedPrice::getPrice)
				.containsExactlyInAnyOrder(tuple("darty.com", 100d), tuple("amazon.fr", 130d));
		assertThat(batch.getPrice().getMinPrice().getPrice()).isEqualTo(100);
		assertThat(batch.getPrice().getFeedOffers()).containsExactlyElementsOf(realtime.getPrice().getFeedOffers());
	}

	private static DataFragment fragment(String feedKey, double price, long seenAt, Long offPassReadStartedAt) {
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName("darty.com");
		fragment.setFeedKey(feedKey);
		fragment.setPrice(new Price(price, Currency.EUR));
		fragment.setLastIndexationDate(seenAt);
		fragment.setOffPassReadStartedAt(offPassReadStartedAt);
		return fragment;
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
