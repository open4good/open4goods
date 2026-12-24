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
}
