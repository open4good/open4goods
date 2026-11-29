package org.open4goods.model.price;

/**
 * Historical price entry: the best price of a product condition at a point in time, and the datasource (merchant)
 * of the offer that gave it.
 *
 * <p>{@code datasourceName} is {@code null} for an entry recorded before GOU-3000: its merchant is unknown. Readers
 * that compare prices (variation, median) use it to keep each merchant's prices apart, so that one merchant's
 * placeholder price (a marketplace seller at 1,000 EUR) does not become the reference of another merchant's price.
 *
 * @param timestamp      when the offer was seen, in epoch milliseconds
 * @param price          the best price
 * @param datasourceName datasource of the offer that gave the price, {@code null} when unknown
 */
public record PriceHistory(Long timestamp, Double price, String datasourceName) {

    /**
     * Creates a history entry from the best offer of a condition, with its datasource.
     *
     * @param minPrice the aggregated price to build from
     */
    public PriceHistory(AggregatedPrice minPrice) {
        this(minPrice.getTimeStamp(), minPrice.getPrice(), minPrice.getDatasourceName());
    }

    /**
     * Number of days corresponding to this history timestamp.
     *
     * @return the day count
     */
    public Long getDay() {
        return timestamp / (1000 * 60 * 60 * 24);
    }

    // Compatibility accessors ----------------------------------------------

    /** @return timestamp accessor mirroring the former getter */
    public Long getTimestamp() {
        return timestamp;
    }

    /** @return price accessor mirroring the former getter */
    public Double getPrice() {
        return price;
    }

    @Override
    public String toString() {
        return timestamp + ":" + price + (datasourceName == null ? "" : "@" + datasourceName);
    }
}
