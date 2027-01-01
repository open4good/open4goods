package org.open4goods.model.datafragment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.text.ParseException;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.price.Currency;

/**
 * Tests the price texts read by {@link DataFragment#setPriceAndCurrency(String, Locale)} (GOU-4370).
 */
class DataFragmentPriceTest {

	@ParameterizedTest
	@CsvSource({
			"99, 99, ",
			"12.99, 12.99, ",
			"'12,99', 12.99, ",
			"12.99 EUR, 12.99, EUR",
			"'12,99€', 12.99, EUR",
			"€12.99, 12.99, EUR",
			"eur 12.99, 12.99, EUR",
			"12€99, 12.99, EUR",
			"'1 299,00 euros', 1299, EUR",
			"1\u00a0299 €, 1299, EUR",
			"1\u202f299 €, 1299, EUR",
			"$12.99, 12.99, USD",
			"12.99 USD, 12.99, USD",
			"12.99 CNY, 12.99, CNY" })
	void readsThePriceAndItsCurrency(String text, double price, Currency currency) throws ParseException {
		DataFragment fragment = new DataFragment();

		fragment.setPriceAndCurrency(text, Locale.FRANCE);

		assertThat(fragment.getPrice().getPrice()).isEqualTo(price);
		assertThat(fragment.getPrice().getCurrency()).isEqualTo(currency);
	}

	@ParameterizedTest
	@ValueSource(strings = { "R", "EUR", "12.99 GBP", "sur devis", "12.99 EUR TTC" })
	void refusesAnythingElse(String text) {
		assertThatThrownBy(() -> new DataFragment().setPriceAndCurrency(text, Locale.FRANCE))
				.isInstanceOf(ParseException.class);
	}

	@Test
	void marketIsFranceUnlessTheSourceSaysOtherwise() {
		DataFragment fragment = new DataFragment();
		assertThat(fragment.getMarket()).isEqualTo(Market.FR);

		fragment.setMarket(Market.AT);
		assertThat(fragment.getMarket()).isEqualTo(Market.AT);

		fragment.setMarket(null);
		assertThat(fragment.getMarket()).isEqualTo(Market.FR);
	}

	/** GOU-5190: the offer keeps the import date of its feed as a second date; its own date stays the read. */
	@Test
	void theOfferKeepsTheImportDateBesideItsOwnDate() throws ParseException {
		DataFragment fragment = new DataFragment();
		fragment.setPriceAndCurrency("12.99 EUR", Locale.FRANCE);
		fragment.setLastIndexationDate(2_000L);
		assertThat(new AggregatedPrice(fragment).getImportedAt()).isNull();

		fragment.setImportedAt(1_000L);

		assertThat(new AggregatedPrice(fragment).getImportedAt()).isEqualTo(1_000L);
		assertThat(new AggregatedPrice(fragment).getTimeStamp()).isEqualTo(2_000L);
	}

	/** GOU-5707: only a feed line the registry may skip gives its offer an end of validity. */
	@Test
	void theOfferTakesTheEndOfValidityOfItsFragment() throws ParseException {
		DataFragment fragment = new DataFragment();
		fragment.setPriceAndCurrency("12.99 EUR", Locale.FRANCE);
		assertThat(new AggregatedPrice(fragment).getExpiresAt()).isNull();

		fragment.setExpiresAt(3_000L);

		assertThat(new AggregatedPrice(fragment).getExpiresAt()).isEqualTo(3_000L);
	}

	/** GOU-5438: the best offer is a full copy of an offer read outside a pass, without the field its mapping refuses. */
	@Test
	void theBestOfferLeavesOutTheLastPassAndNothingElse() throws ParseException {
		DataFragment fragment = new DataFragment();
		fragment.setPriceAndCurrency("12.99 EUR", Locale.FRANCE);
		fragment.setLastIndexationDate(2_000L);
		fragment.setImportedAt(1_000L);
		fragment.setDatasourceName("darty.com");
		fragment.setFeedKey("darty.yml | feed");
		fragment.setUrl("https://darty.com/1");
		fragment.setQuantityInStock(3);
		fragment.setShippingCost(4.99);
		fragment.setShippingTime(2);
		fragment.setProductState(ProductCondition.NEW);
		AggregatedPrice offer = new AggregatedPrice(fragment);
		offer.setCompensation(0.5);
		offer.setOfferName("TV");
		AggregatedPrices prices = new AggregatedPrices();
		prices.setMinPrice(offer);
		assertThat(prices.getMinPrice()).as("read in a pass").isSameAs(offer);

		offer.setLastPassSeenAt(1_500L);
		prices.setMinPrice(offer);

		assertThat(prices.getMinPrice().getLastPassSeenAt()).isNull();
		assertThat(offer.getLastPassSeenAt()).isEqualTo(1_500L);
		assertThat(prices.getMinPrice()).usingRecursiveComparison().ignoringFields("lastPassSeenAt").isEqualTo(offer);
		prices.setMinPrice(null);
		assertThat(prices.getMinPrice()).isNull();
	}
}
