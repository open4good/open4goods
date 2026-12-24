package org.open4goods.model.price;

import org.open4goods.model.localization.Market;

/**
 * Date of the last offer a datasource brought to a product on a market (GOU-2037, ADR 0025).
 * <p>
 * Recorded by the api each time a data fragment carrying an offer (non-zero price, not out of stock) is aggregated
 * into a product, so that front-api can tell which merchants still have an active offer without scanning the
 * product index, where {@code price.offers} is not indexed.
 * </p>
 *
 * @param datasourceName datasource name, as in {@link AggregatedPrice#getDatasourceName()}
 * @param market         market of the offers; missing in a report written before the markets existed: {@link Market#FR}
 * @param lastOfferSeen  epoch milliseconds of the most recent offer timestamp of this datasource on this market
 */
public record DatasourceOfferActivity(String datasourceName, Market market, long lastOfferSeen) {

    /**
     * Reads a missing market as France.
     */
    public DatasourceOfferActivity {
        market = Market.orDefault(market);
    }
}
