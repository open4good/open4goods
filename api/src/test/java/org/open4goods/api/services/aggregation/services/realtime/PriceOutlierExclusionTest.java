package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.PriceHistory;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-4683: on a product of a vertical, the price aggregation drops the facade, high and low prices against the
 * median of the other offers of the same condition, and purges their history entries. Cases of the GOU-4600 report,
 * prices read in production (connector, 2026-12-21), with the shipped {@code _default.yml}.
 */
class PriceOutlierExclusionTest {

	private static final ProductCondition NEW = ProductCondition.NEW;
	private static final ProductCondition USED = ProductCondition.OCCASION;

	private static VerticalConfig smartphones;
	private static VerticalConfig refrigerator;
	private static VerticalConfig tv;

	private final PriceAggregationService prices = new PriceAggregationService(
			LoggerFactory.getLogger(PriceOutlierExclusionTest.class));

	private final long now = System.currentTimeMillis();

	@BeforeAll
	static void loadRealVerticals() {
		VerticalsConfigService verticals = new VerticalsConfigService(new SerialisationService(),
				Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
		smartphones = verticals.getConfigById("smartphones");
		refrigerator = verticals.getConfigById("refrigerator");
		tv = verticals.getConfigById("tv");
	}

	@Test
	void theThresholdsComeFromTheDefaultConfiguration() {
		assertThat(smartphones.getPriceOutliers().isFacadePrice(9999.0)).isTrue();
		assertThat(smartphones.getPriceOutliers().isFacadePrice(10054.2)).isFalse();
		assertThat(refrigerator.getPriceOutliers().getHighRatio()).isEqualTo(3.0);
		assertThat(tv.getPriceOutliers().getLowRatio()).isEqualTo(0.12);
	}

	/**
	 * iPhone 12 00194252029954: the Fnac offer at 9,999 EUR leaves the offers, so the range, and the merchant
	 * history. Back Market's 214 EUR stays the best price, and Rue du Commerce stays an offer.
	 */
	@Test
	void theFnacFacadePriceLeavesTheIphone12WithItsHistory() {
		Product iphone12 = product(194252029954L, "smartphones",
				offer("backmarket.fr", 214, USED), offer("rueducommerce.fr", 249, USED), offer("fnac.com", 9999, USED));
		PriceHistory fnac = new PriceHistory(now - Duration.ofDays(3).toMillis(), 9999.0, "fnac.com");
		PriceHistory backmarket = new PriceHistory(now - Duration.ofDays(3).toMillis(), 220.0, "backmarket.fr");
		iphone12.getPrice().setOccasionMerchantPricehistory(new ArrayList<>(List.of(fnac, backmarket)));

		prices.refreshPrices(iphone12, smartphones, now);

		assertThat(iphone12.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
				.containsExactlyInAnyOrder("backmarket.fr", "rueducommerce.fr");
		assertThat(iphone12.getOffersCount()).isEqualTo(2);
		assertThat(iphone12.getPrice().getMinPrice().getPrice()).isEqualTo(214.0);
		assertThat(iphone12.getPrice().getOccasionMerchantPricehistory()).extracting(PriceHistory::getPrice)
				.doesNotContain(9999.0).contains(220.0, 214.0, 249.0);
	}

	/** A facade price drops even with one other offer: iPhone 12 03663705047977, Darty 263 EUR, Fnac 9,999 EUR. */
	@Test
	void aFacadePriceDropsAgainstASingleOtherOffer() {
		Product iphone12 = product(3663705047977L, "smartphones",
				offer("darty.com", 263, USED), offer("fnac.com", 9999, USED));

		prices.refreshPrices(iphone12, smartphones, now);

		assertThat(iphone12.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
				.containsExactly("darty.com");
	}

	/**
	 * Two facade prices on a product do not keep each other: Back Market 214 EUR, Fnac and Rue du Commerce 9,999 EUR.
	 * With the facade prices in the median (5,106.5 EUR for Fnac), neither would drop. Facade prices alone stay.
	 */
	@Test
	void twoFacadePricesDropAgainstTheOtherOffers() {
		Product iphone12 = product(194252029954L, "smartphones",
				offer("backmarket.fr", 214, USED), offer("fnac.com", 9999, USED), offer("rueducommerce.fr", 9999, USED));
		Product facadesOnly = product(194252029954L, "smartphones",
				offer("fnac.com", 9999, USED), offer("rueducommerce.fr", 9999, USED));

		prices.refreshPrices(iphone12, smartphones, now);
		prices.refreshPrices(facadesOnly, smartphones, now);

		assertThat(iphone12.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
				.containsExactly("backmarket.fr");
		assertThat(facadesOnly.getOffersCount()).isEqualTo(2);
	}

	/**
	 * iPhone 12 mini 00194252015933: the fair Rue du Commerce offer at 249 EUR, under two facade prices at 999 EUR,
	 * is not dropped (it would be with a low ratio of 0.25), and the 999 EUR offers, the majority, stay as well.
	 */
	@Test
	void aFairOfferUnderTwoFacadePricesStays() {
		Product mini = product(194252015933L, "smartphones",
				offer("rueducommerce.fr", 249, USED), offer("darty.com", 999, USED), offer("fnac.com", 999, USED));

		prices.refreshPrices(mini, smartphones, now);

		assertThat(mini.getOffersCount()).isEqualTo(3);
		assertThat(mini.getPrice().getMinPrice().getPrice()).isEqualTo(249.0);
	}

	/** A high price: Realme C75 06941764450042, Fnac at 1,000 EUR against 304.74 and 327 EUR. */
	@Test
	void aHighPriceDropsAgainstTwoOtherOffers() {
		Product realme = product(6941764450042L, "smartphones",
				offer("Carrefour - marketplace", 304.74, NEW), offer("rueducommerce.fr", 327, NEW),
				offer("fnac.com", 1000, NEW));

		prices.refreshPrices(realme, smartphones, now);

		assertThat(realme.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
				.containsExactlyInAnyOrder("Carrefour - marketplace", "rueducommerce.fr");
	}

	/**
	 * A battery at 44.99 EUR on the iPhone 15 0195949036781, in a category without marker (GOU-4682 does not see it):
	 * 0.108 of the median of the other used offers, a low price. Cdiscount's 389 EUR becomes the best price, and the
	 * battery entries leave the best price history.
	 */
	@Test
	void aBatteryOnTheIphone15IsALowPrice() {
		Product iphone15 = product(195949036781L, "smartphones",
				offer("cdiscount.com", 389, USED), offer("fnac.com", 403, USED), offer("darty.com", 415, USED),
				offer("rueducommerce.fr", 459.9, USED), offer("backmarket.fr", 479, USED),
				offer("certideal.com", 44.99, USED), offer("Boulanger", 499.99, NEW));
		iphone15.getPrice().setOccasionPricehistory(new ArrayList<>(List.of(
				new PriceHistory(now - Duration.ofDays(13).toMillis(), 44.99, "certideal.com"))));

		prices.refreshPrices(iphone15, smartphones, now);

		assertThat(iphone15.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
				.doesNotContain("certideal.com").hasSize(6);
		assertThat(iphone15.getPrice().getMinPrice().getPrice()).isEqualTo(389.0);
		assertThat(iphone15.getPrice().getOccasionPricehistory()).extracting(PriceHistory::getPrice)
				.doesNotContain(44.99);
	}

	/**
	 * The mirror at 59.99 EUR on the mini fridge 09331194927325 (Rue du Commerce), against the fridge at 359.99 EUR
	 * (Cdiscount) alone: the price does not say which offer is wrong, both stay (limit of the rule, GOU-4683). With a
	 * second fridge offer it would stay too: 0.17 of the median, above the low ratio of 0.12.
	 */
	@Test
	void theMirrorAgainstTheFridgeAloneStays() {
		Product fridge = product(9331194927325L, "refrigerator",
				offer("rueducommerce.fr", 59.99, NEW), offer("cdiscount.com", 359.99, NEW));

		prices.refreshPrices(fridge, refrigerator, now);

		assertThat(fridge.getOffersCount()).isEqualTo(2);
		assertThat(fridge.getPrice().getMinPrice().getPrice()).isEqualTo(59.99);
	}

	/**
	 * Real prices of 9,999 EUR or more stay: the chocolate cabinet 00605848336733 at 10,054.20 EUR (Darty), and a TV
	 * 08806096761403 at 9,999 EUR (Boulanger, Fnac) among offers at 9,271 to 11,282 EUR.
	 */
	@Test
	void realHighPricesStay() {
		Product cabinet = product(605848336733L, "refrigerator",
				offer("Carrefour - marketplace", 1005.58, NEW), offer("darty.com", 10054.2, NEW));
		Product bigTv = product(8806096761403L, "tv",
				offer("cdiscount.com", 9271.32, NEW), offer("manomano.fr", 9576.97, NEW), offer("Boulanger", 9999, NEW),
				offer("fnac.com", 9999, NEW), offer("darty.com", 11282.3, NEW));

		prices.refreshPrices(cabinet, refrigerator, now);
		prices.refreshPrices(bigTv, tv, now);

		assertThat(cabinet.getOffersCount()).isEqualTo(2);
		assertThat(bigTv.getOffersCount()).isEqualTo(5);
	}

	/** The used and new offers are compared apart: a used offer far below the new ones stays. */
	@Test
	void eachConditionIsComparedApart() {
		Product phone = product(8806090874055L, "smartphones",
				offer("cdiscount.com", 60, USED), offer("darty.com", 699, NEW), offer("fnac.com", 899, NEW));

		prices.refreshPrices(phone, smartphones, now);

		assertThat(phone.getOffersCount()).isEqualTo(3);
	}

	/** A product without vertical keeps its offers. */
	@Test
	void aProductWithoutVerticalKeepsTheFacadePrice() {
		Product iphone12 = product(194252029954L, null,
				offer("backmarket.fr", 214, USED), offer("rueducommerce.fr", 249, USED), offer("fnac.com", 9999, USED));

		prices.refreshPrices(iphone12, smartphones, now);

		assertThat(iphone12.getOffersCount()).isEqualTo(3);
	}

	private static Product product(long gtin, String vertical, AggregatedPrice... offers) {
		Product product = new Product(gtin);
		product.setVertical(vertical);
		product.getPrice().getOffers().addAll(List.of(offers));
		return product;
	}

	private AggregatedPrice offer(String datasource, double price, ProductCondition condition) {
		AggregatedPrice offer = new AggregatedPrice(price, Currency.EUR);
		offer.setDatasourceName(datasource);
		offer.setUrl("https://example.com/" + datasource);
		offer.setOfferName(datasource + " offer");
		offer.setProductState(condition);
		offer.setTimeStamp(now - Duration.ofHours(2).toMillis());
		return offer;
	}
}
