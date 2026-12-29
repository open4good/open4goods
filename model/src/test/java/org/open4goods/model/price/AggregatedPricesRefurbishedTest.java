package org.open4goods.model.price;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;

import tools.jackson.databind.json.JsonMapper;

/**
 * GOU-4578: {@link ProductCondition#REFURBISHED} is read as second-hand, and has no history of its own.
 */
class AggregatedPricesRefurbishedTest {

	private static AggregatedPrice offer(String merchant, double price, ProductCondition state, long timestamp) {
		AggregatedPrice o = new AggregatedPrice();
		o.setDatasourceName(merchant);
		o.setPrice(price);
		o.setProductState(state);
		o.setTimeStamp(timestamp);
		return o;
	}

	@Test
	void aProductWhoseOnlyNonNewOfferIsRefurbishedHasABestOccasionOffer() {
		AggregatedPrices prices = new AggregatedPrices();
		AggregatedPrice newOffer = offer("fnac", 500, ProductCondition.NEW, 1L);
		AggregatedPrice refurbished = offer("backmarket", 300, ProductCondition.REFURBISHED, 2L);
		prices.setOffers(Set.of(newOffer, refurbished));
		prices.setConditions(EnumSet.of(ProductCondition.NEW, ProductCondition.REFURBISHED));

		assertThat(prices.bestOccasionOffer()).isSameAs(refurbished);
		assertThat(prices.occasionOffers()).containsExactly(refurbished);
		assertThat(prices.bestNewOffer()).isSameAs(newOffer);
		assertThat(prices.newOffers()).containsExactly(newOffer);
		// the price point of the aggregation goes with the second-hand history
		assertThat(prices.getMinPrice(ProductCondition.OCCASION)).containsSame(refurbished);
		assertThat(prices.getMinPrice(ProductCondition.NEW)).containsSame(newOffer);
		// exact condition kept for the per-condition listing
		assertThat(prices.sortedOffers(ProductCondition.REFURBISHED)).containsExactly(refurbished);
		assertThat(prices.sortedOffers(ProductCondition.OCCASION)).isEmpty();
	}

	/** GOU-4580: an offer without condition is in no bucket, and no longer breaks the aggregation of its product. */
	@Test
	void anOfferWithoutConditionIsLeftOutOfTheMinPrice() {
		AggregatedPrices prices = new AggregatedPrices();
		AggregatedPrice refurbished = offer("backmarket", 300, ProductCondition.REFURBISHED, 2L);
		prices.setOffers(Set.of(offer("inconnu", 100, null, 1L), refurbished));

		assertThat(prices.getMinPrice(ProductCondition.OCCASION)).containsSame(refurbished);
		assertThat(prices.getMinPrice(ProductCondition.NEW)).isEmpty();
	}

	@Test
	void refurbishedAndOccasionOffersAreSortedTogether() {
		AggregatedPrices prices = new AggregatedPrices();
		AggregatedPrice used = offer("rakuten", 350, ProductCondition.OCCASION, 1L);
		AggregatedPrice refurbished = offer("backmarket", 300, ProductCondition.REFURBISHED, 2L);
		prices.setOffers(Set.of(used, refurbished));

		assertThat(prices.occasionOffers()).containsExactly(refurbished, used);
		assertThat(prices.bestOccasionOffer()).isSameAs(refurbished);
	}

	/** GOU-5504: at equal price and shipping cost, the page puts its own offer before the one of a twin. */
	@Test
	void anOfferOfThePageComesBeforeTheSameOneOfATwin() {
		AggregatedPrice own = offer("zalando", 300, ProductCondition.NEW, 1L);
		own.setUrl("https://zalando/p");
		AggregatedPrice twin = offer("amazon", 300, ProductCondition.NEW, 1L);
		twin.setUrl("https://amazon/p");
		twin.setGtin("4000000000002");
		AggregatedPrices prices = new AggregatedPrices();
		prices.setOffers(new LinkedHashSet<>(List.of(twin, own)));
		assertThat(prices.sortedOffers(ProductCondition.NEW)).containsExactly(own, twin);

		own.setShippingCost(5.0);
		twin.setShippingCost(0.0);
		assertThat(prices.sortedOffers(ProductCondition.NEW)).containsExactly(twin, own);
		twin.setShippingCost(5.0);
		twin.setPrice(299.0);
		assertThat(prices.sortedOffers(ProductCondition.NEW)).containsExactly(twin, own);
	}

	/** GOU-5504: without twin, every pair of offers keeps the order it had before the twins, unknown values included. */
	@Test
	void withoutTwinTheOrderIsTheOneOfPriceShippingMerchantUrlAndCondition() {
		Comparator<AggregatedPrice> before = Comparator
				.comparing(AggregatedPrice::getPrice, Comparator.nullsLast(Comparator.naturalOrder()))
				.thenComparing(AggregatedPrice::getShippingCost, Comparator.nullsLast(Comparator.naturalOrder()))
				.thenComparing(AggregatedPrice::getDatasourceName, Comparator.nullsLast(Comparator.naturalOrder()))
				.thenComparing(AggregatedPrice::getUrl, Comparator.nullsLast(Comparator.naturalOrder()))
				.thenComparing(AggregatedPrice::getProductState, Comparator.nullsLast(Comparator.naturalOrder()));
		List<AggregatedPrice> offers = new ArrayList<>();
		for (Double price : Arrays.asList(299.0, 300.0, null)) {
			for (Double shipping : Arrays.asList(0.0, 5.0, null)) {
				for (String merchant : Arrays.asList("amazon", "zalando", null)) {
					for (String url : Arrays.asList("https://a", "https://b", null)) {
						for (ProductCondition condition : Arrays.asList(ProductCondition.NEW, ProductCondition.OCCASION,
								null)) {
							AggregatedPrice offer = offer(merchant, 1, condition, 1L);
							offer.setPrice(price);
							offer.setShippingCost(shipping);
							offer.setUrl(url);
							offers.add(offer);
						}
					}
				}
			}
		}
		for (AggregatedPrice one : offers) {
			for (AggregatedPrice other : offers) {
				assertThat(Integer.signum(AggregatedPrice.DISPLAY_ORDER.compare(one, other)))
						.isEqualTo(Integer.signum(before.compare(one, other)));
			}
		}
	}

	/**
	 * Same merchant, URL, price and shipping cost: an OCCASION and a REFURBISHED offer of one merchant can tie on
	 * everything but the condition. The condition breaks the tie (declaration order, OCCASION first), so the headline
	 * offer and its condition do not swap from one read of the hash set to the next.
	 */
	@Test
	void aFullTieBetweenOccasionAndRefurbishedIsBrokenByTheCondition() {
		AggregatedPrice used = offer("fnac", 300, ProductCondition.OCCASION, 1L);
		AggregatedPrice refurbished = offer("fnac", 300, ProductCondition.REFURBISHED, 2L);
		used.setUrl("https://fnac/p");
		refurbished.setUrl("https://fnac/p");

		assertThat(AggregatedPrice.DISPLAY_ORDER.compare(used, refurbished)).isNegative();
		assertThat(AggregatedPrice.DISPLAY_ORDER.compare(refurbished, used)).isPositive();
		for (List<AggregatedPrice> insertion : List.of(List.of(used, refurbished), List.of(refurbished, used))) {
			AggregatedPrices prices = new AggregatedPrices();
			prices.setOffers(new LinkedHashSet<>(insertion));
			assertThat(prices.getOffers()).hasSize(2);

			assertThat(prices.occasionOffers()).containsExactly(used, refurbished);
			assertThat(prices.bestOccasionOffer()).isSameAs(used);
		}
	}

	@Test
	void refurbishedPricesAreRecordedInTheOccasionHistories() {
		AggregatedPrices prices = new AggregatedPrices();
		List<PriceHistory> occasion = List.of(new PriceHistory(2L, 300.0, "backmarket"));
		List<PriceHistory> merchants = List.of(new PriceHistory(2L, 300.0, "backmarket"));
		prices.setOccasionPricehistory(occasion);
		prices.setOccasionMerchantPricehistory(merchants);
		prices.setNewPricehistory(List.of());

		assertThat(prices.getHistory(ProductCondition.REFURBISHED)).isSameAs(occasion);
		assertThat(prices.getHistory(ProductCondition.OCCASION)).isSameAs(occasion);
		assertThat(prices.getMerchantHistory(ProductCondition.REFURBISHED)).isSameAs(merchants);
		assertThat(prices.getHistoryLowest(ProductCondition.REFURBISHED).getPrice()).isEqualTo(300.0);
		assertThat(prices.getHistory(ProductCondition.NEW)).isEmpty();
	}

	@Test
	void theLastOfferSeenOfTheOccasionBucketIsTheLatestOfOccasionAndRefurbished() {
		AggregatedPrices prices = new AggregatedPrices();
		prices.getLastOfferSeen().put(ProductCondition.NEW, 9L);
		prices.getLastOfferSeen().put(ProductCondition.OCCASION, 3L);
		prices.getLastOfferSeen().put(ProductCondition.REFURBISHED, 5L);

		assertThat(prices.lastOfferSeenInBucket(ProductCondition.OCCASION)).isEqualTo(5L);
		assertThat(prices.lastOfferSeenInBucket(ProductCondition.REFURBISHED)).isEqualTo(5L);
		assertThat(prices.lastOfferSeenInBucket(ProductCondition.NEW)).isEqualTo(9L);
	}

	@Test
	void aProductWithOnlyRefurbishedStockHasOccasions() {
		Product product = new Product(1L);
		product.setPrice(new AggregatedPrices());
		assertThat(product.hasOccasions()).isFalse();
		product.getPrice().setConditions(EnumSet.of(ProductCondition.REFURBISHED));
		assertThat(product.hasOccasions()).isTrue();
		product.getPrice().setConditions(EnumSet.of(ProductCondition.NEW));
		assertThat(product.hasOccasions()).isFalse();
	}

	@Test
	void everyConditionHasABucket() {
		assertThat(ProductCondition.NEW.bucket()).isEqualTo(ProductCondition.NEW);
		assertThat(ProductCondition.OCCASION.bucket()).isEqualTo(ProductCondition.OCCASION);
		assertThat(ProductCondition.REFURBISHED.bucket()).isEqualTo(ProductCondition.OCCASION);
		assertThat(ProductCondition.NEW.isUsed()).isFalse();
		assertThat(ProductCondition.REFURBISHED.isUsed()).isTrue();
	}

	@Test
	void aProductJsonWithARefurbishedOfferDeserializes() throws Exception {
		Product product = JsonMapper.builder().build().readValue(
				"{\"id\":1,\"price\":{\"conditions\":[\"REFURBISHED\"],\"offers\":[{\"productState\":\"REFURBISHED\","
						+ "\"price\":300.0}],\"lastOfferSeen\":{\"REFURBISHED\":5},\"trends\":{\"REFURBISHED\":-1}}}",
				Product.class);

		assertThat(product.getPrice().getConditions()).containsExactly(ProductCondition.REFURBISHED);
		assertThat(product.getPrice().bestOccasionOffer().getProductState()).isEqualTo(ProductCondition.REFURBISHED);
		assertThat(product.hasOccasions()).isTrue();
	}
}
