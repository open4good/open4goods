
package org.open4goods.model.price;

import java.text.DecimalFormat;
import java.util.Comparator;
import java.util.Locale;

import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.localization.Market;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.util.TimeAgoFormatter;
import org.springframework.data.annotation.Transient;

public class AggregatedPrice extends Price {

	/**
	 * Shared formatter for prices with a single decimal (max).
	 */
	public static final DecimalFormat numberFormater = new DecimalFormat("0.#");

	/**
	 * Display order of the offers: cheapest first, then, at equal price, the lowest shipping cost, the merchant, the
	 * URL (GOU-4562) and the condition, in {@link ProductCondition} declaration order: one merchant can hold an
	 * {@code OCCASION} and a {@code REFURBISHED} offer that tie on everything else (GOU-4578). Offers live in a hash
	 * set and {@link Price} has no {@code hashCode}, so without these tie breakers two offers at the same price would
	 * swap from one read to the next. Unknown values come last.
	 */
	public static final Comparator<AggregatedPrice> DISPLAY_ORDER = Comparator
			.comparing(AggregatedPrice::getPrice, Comparator.nullsLast(Comparator.naturalOrder()))
			.thenComparing(AggregatedPrice::getShippingCost, Comparator.nullsLast(Comparator.naturalOrder()))
			.thenComparing(AggregatedPrice::getDatasourceName, Comparator.nullsLast(Comparator.naturalOrder()))
			.thenComparing(AggregatedPrice::getUrl, Comparator.nullsLast(Comparator.naturalOrder()))
			.thenComparing(AggregatedPrice::getProductState, Comparator.nullsLast(Comparator.naturalOrder()));

	private String datasourceName;

	/**
	 * Key of the feed the offer was read from (GOU-4802), copied from {@link DataFragment#getFeedKey()}: the datasource
	 * configuration name and the label of the feed URL, never the URL nor an API key. {@link #datasourceName} is the
	 * displayed merchant name, which several feeds can give. {@code null} for an offer that comes from no feed (crawl,
	 * microdata, completion) or that was read before GOU-4802. Not the catalogue key of an affiliation network
	 * ({@code DataSourceProperties#getFeedKey()}). Stored in {@code _source} only; the products holding an offer of a
	 * feed are found with {@link AggregatedPrices#getOfferFeedKeys()}.
	 */
	private String feedKey;

	/**
	 * Last import of the feed of the offer by its affiliation network (epoch ms, GOU-5190), copied from
	 * {@link DataFragment#getImportedAt()}: how old the price can be, when {@link #getTimeStamp()} is the date we read
	 * it. {@code null} when unknown: a network other than Awin, or an offer read before GOU-5190. For display only: the
	 * expiry of an offer never depends on it. Stored in {@code _source} only.
	 */
	private Long importedAt;

	/**
	 * Market of the offer (ADR 0025), copied from {@link DataFragment#getMarket()}: that of its source. An offer read
	 * before the markets existed has none in the index and reads {@link Market#FR}. Stored in {@code _source} only.
	 */
	private Market market = Market.FR;

	private String offerName;
	private String url;
	private Double compensation;
	private Integer quantityInStock;

	/**
	 * Stock state read for the offer (GOU-4896): {@code UNKNOWN} when its source says nothing of the stock, or gives a
	 * back order. {@code null} for an offer read before GOU-4896, to be read as {@code UNKNOWN}. An offer can be
	 * {@code OUTOFSTOCK}: its row says in stock, with a quantity of 0. {@code PRESUMED}: its feed says in stock on every
	 * line (GOU-5306). Searchable on the best offer only ({@code price.minPrice.stockStatus}).
	 */
	private InStock stockStatus;

	private Integer shippingTime;
	private Double shippingCost;
	/**
	 * The state of the product (new, occasion, ...)
	 */
	private ProductCondition productState;

	/**
	 * The encoded form of the affiliation token
	 */
	@Transient
	private String affiliationToken;

	/**
	 *
	 * @param price Price to initialize from
	 * @param df    DataFragment to initialize from
	 */
	public AggregatedPrice(DataFragment df) {
		datasourceName = df.getDatasourceName();
		feedKey = df.getFeedKey();
		importedAt = df.getImportedAt();
		market = df.getMarket();
		url = df.affiliatedUrlIfPossible();
		offerName = df.longestName();
		setCurrency(df.getPrice().getCurrency());
		setPrice(df.getPrice().getPrice());
		setTimeStamp(df.getLastIndexationDate());
		setProductState(df.getProductState());
		setQuantityInStock(df.getQuantityInStock());
		setStockStatus(stockStatus(df));
		setShippingTime(df.getShippingTime());
		setShippingCost(df.getShippingCost());
	}

	/**
	 * @param df a data fragment
	 * @return its stock state: out of stock when its quantity is 0 or less, whatever its availability; otherwise its
	 *         availability; without any, in stock when it has a quantity, else unknown
	 */
	private static InStock stockStatus(DataFragment df) {
		Integer quantity = df.getQuantityInStock();
		if (quantity != null && quantity <= 0) {
			return InStock.OUTOFSTOCK;
		}
		if (df.getInStock() != null) {
			return df.getInStock();
		}
		return quantity == null ? InStock.UNKNOWN : InStock.INSTOCK;
	}

	/**
	 *
	 * @return the datasource name without tld
	 */
	public String shortDataSourceName() {

		if (null == datasourceName) {
			return "ERROR_NOT_SET";
		} else {
			int i = datasourceName.indexOf(".");
			if (i == -1) {
				return datasourceName;
			} else {
				return datasourceName.substring(0,i);
			}
		}

	}

	/**
	 * Only used for the "average" price representation
	 * @param price
	 * @param dcurrency
	 */
	public AggregatedPrice(double price, Currency currency) {
		setCurrency(currency);
		setPrice(price);

	}

	/**
	 * @return a localised formated duration of when the product was last indexed
	 */
	public String ago(Locale locale) {

		long duration = System.currentTimeMillis() - getTimeStamp();
		return TimeAgoFormatter.formatDuration(locale, duration);
	}

	public String formatedDuration() {
		return ago(Locale.getDefault());
	}


	/**
	 * A human readable price (2 decimals max, skipped if int)
	 * @return
	 */
	public String shortPrice() {

		Double p = super.getPrice();
		boolean isInt = p == Math.rint(p);

		if (isInt) {
			return String.valueOf(p.intValue());
		} else {
			return numberFormater.format(p);
		}

	}


	public AggregatedPrice() {
		super();
	}

	public String getDatasourceName() {
		return datasourceName;
	}

	public void setDatasourceName(String datasourceName) {
		this.datasourceName = datasourceName;
	}

	/**
	 * @return the key of the feed the offer was read from, {@code null} outside a feed (see {@link #feedKey})
	 */
	public String getFeedKey() {
		return feedKey;
	}

	public void setFeedKey(String feedKey) {
		this.feedKey = feedKey;
	}

	/**
	 * @return the last import of the feed by its network (epoch ms), {@code null} when unknown (see {@link #importedAt})
	 */
	public Long getImportedAt() {
		return importedAt;
	}

	public void setImportedAt(Long importedAt) {
		this.importedAt = importedAt;
	}

	/**
	 * @return the market of the offer, never {@code null} (see {@link #market})
	 */
	public Market getMarket() {
		return market;
	}

	public void setMarket(Market market) {
		this.market = Market.orDefault(market);
	}

	public String getUrl() {
		return url;
	}

	public void setUrl(String url) {
		this.url = url;
	}

	public String getOfferName() {
		return offerName;
	}

	public void setOfferName(String offerName) {
		this.offerName = offerName;
	}

	public ProductCondition getProductState() {
		return productState;
	}

	public void setProductState(ProductCondition productState) {
		this.productState = productState;
	}

	public String getAffiliationToken() {
		return affiliationToken;
	}

	public void setAffiliationToken(String affiliationToken) {
		this.affiliationToken = affiliationToken;
	}

	public Double getCompensation() {
		return compensation;
	}

	public void setCompensation(Double compensation) {
		this.compensation = compensation;
	}

	public Integer getQuantityInStock() {
		return quantityInStock;
	}

	public void setQuantityInStock(Integer quantityInStock) {
		this.quantityInStock = quantityInStock;
	}

	/**
	 * @return the stock state of the offer, {@code null} (to be read as unknown) when read before GOU-4896
	 */
	public InStock getStockStatus() {
		return stockStatus;
	}

	public void setStockStatus(InStock stockStatus) {
		this.stockStatus = stockStatus;
	}

	public Integer getShippingTime() {
		return shippingTime;
	}

	public void setShippingTime(Integer shippingTime) {
		this.shippingTime = shippingTime;
	}

	public Double getShippingCost() {
		return shippingCost;
	}

	public void setShippingCost(Double shippingCost) {
		this.shippingCost = shippingCost;
	}




}
