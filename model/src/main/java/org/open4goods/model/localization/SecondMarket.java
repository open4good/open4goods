package org.open4goods.model.localization;

import java.util.Set;

/**
 * A second market that the offers of a source are also declared for (ADR 0025, section 4, GOU-5237), beside the market
 * of the source: a French merchant that delivers to Belgium. Always written in the configuration, never deduced from an
 * offer. France is never a second market: its prices are the root of {@code price}, whose strict mapping has no field
 * for the home market of an offer.
 *
 * @param market    the second market, not {@link Market#FR}
 * @param verticals ids of the only verticals whose products get an offer there: an allow-list, empty gives none
 */
public record SecondMarket(Market market, Set<String> verticals) {

	public SecondMarket {
		if (market == null || market == Market.FR) {
			throw new IllegalArgumentException("Not a second market: " + market);
		}
		verticals = verticals == null ? Set.of() : Set.copyOf(verticals);
	}
}
