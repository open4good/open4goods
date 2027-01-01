
package org.open4goods.model.price;

import java.text.DecimalFormat;
import java.util.Comparator;
import java.util.Set;

import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.localization.Market;
import org.open4goods.model.localization.SecondMarket;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.ProductCondition;
import org.springframework.beans.BeanUtils;
import org.springframework.data.annotation.Transient;

import com.fasterxml.jackson.annotation.JsonInclude;

public class AggregatedPrice extends Price {

	/**
	 * Shared formatter for prices with a single decimal (max).
	 */
	public static final DecimalFormat numberFormater = new DecimalFormat("0.#");

	/**
	 * Display order of the offers: cheapest first, then, at equal price, the lowest shipping cost, the offers of the
	 * page before those of its twins ({@link #getGtin()}, GOU-5504), the merchant, the URL (GOU-4562) and the condition, in {@link ProductCondition} declaration order: one merchant can hold an
	 * {@code OCCASION} and a {@code REFURBISHED} offer that tie on everything else (GOU-4578). Offers live in a hash
	 * set and {@link Price} has no {@code hashCode}, so without these tie breakers two offers at the same price would
	 * swap from one read to the next. Unknown values come last.
	 */
	public static final Comparator<AggregatedPrice> DISPLAY_ORDER = Comparator
			.comparing(AggregatedPrice::getPrice, Comparator.nullsLast(Comparator.naturalOrder()))
			.thenComparing(AggregatedPrice::getShippingCost, Comparator.nullsLast(Comparator.naturalOrder()))
			.thenComparing(offer -> offer.getGtin() != null)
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
	 * End of validity of the offer (epoch ms, GOU-5705): the offer stays valid until then, even when it was seen more
	 * than 2 days ago ({@link OfferValidity}). {@code null}, the default, keeps the 2-day rule. Written only beyond 2
	 * days, for a feed row the api may skip while unchanged ({@link DataFragment#getExpiresAt()}, GOU-5707). Searchable on the
	 * best offer ({@code price.minPrice.expiresAt}). Not {@link Price#validUntil()}, the date of the microdata.
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	private Long expiresAt;

	/**
	 * Only for an offer read outside a feed pass (GOU-5438): when a pass last saw an offer of the same merchant and
	 * condition (epoch ms), 0 when none did. The offer competes as if it was seen in that pass, so that reading one feed
	 * again never pushes out the offers of the other feeds; {@link #getTimeStamp()} stays the date it was really seen.
	 * {@code null} for an offer read in a pass, for one that comes from no feed, and for one stored before GOU-5438.
	 * Stored in {@code _source} of {@code price.offers} and {@code price.feedOffers} only, which are not mapped:
	 * {@link AggregatedPrices#setMinPrice} leaves it out of {@code price.minPrice}, whose mapping is strict.
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	private Long lastPassSeenAt;

	/**
	 * Market the offer is shown on (ADR 0025), copied from {@link DataFragment#getMarket()}: that of its source, except
	 * for an offer {@link #forSecondMarket(SecondMarket)}. An offer read before the markets existed has none in the index
	 * and reads {@link Market#FR}. Stored in {@code _source} only.
	 */
	private Market market = Market.FR;

	/**
	 * Market of the source of the offer, when it is not {@link #market} (GOU-5237): the merchant is in another country
	 * than the buyer. {@code null} for the offer of a source of its own market, so for every French offer: the strict
	 * mapping of {@code price.minPrice} has no such field.
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	private Market homeMarket;

	/**
	 * Verticals the source is declared for on {@link #market}, only with a {@link #homeMarket} (GOU-5237). Kept with the
	 * offer, since the prices are also computed far from the configuration of the source (sweeps, batch merge).
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	private Set<String> declaredVerticals;

	/**
	 * Language of the feed of the offer, so of its {@link #offerName} (ISO 639-1, GOU-5237), on a market with several
	 * languages. {@code null} elsewhere, so for every French offer: read as the main language of the market.
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	private String language;

	/**
	 * GTIN of the page the offer belongs to, only on the copy that a page of the same product carries
	 * ({@code modelGroup.twins}, ADR 0027). {@code null} on the offers of the page itself: neither {@code price} in the
	 * index nor any answer built from it has this field.
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	private String gtin;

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
		expiresAt = df.getExpiresAt();
		market = df.getMarket();
		language = languageOn(market, df.getLanguage());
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
	 * Offer of the same row on a second market its source is declared for (GOU-5237): same merchant, URL, price,
	 * condition, feed and dates. The delivery cost and time of the feed are those of the home market: they are left out,
	 * and the stock is unknown.
	 *
	 * @param second the second market
	 * @return a new offer of that market, which carries the home market of its source
	 */
	public AggregatedPrice forSecondMarket(SecondMarket second) {
		AggregatedPrice copy = new AggregatedPrice(getPrice(), getCurrency());
		copy.datasourceName = datasourceName;
		copy.feedKey = feedKey;
		copy.importedAt = importedAt;
		copy.expiresAt = expiresAt;
		copy.market = second.market();
		copy.homeMarket = market;
		copy.declaredVerticals = second.verticals();
		// An offer without language is in the main language of its own market
		copy.language = languageOn(second.market(), language == null ? market.languages().getFirst() : language);
		copy.url = url;
		copy.offerName = offerName;
		copy.productState = productState;
		copy.stockStatus = InStock.UNKNOWN;
		copy.setTimeStamp(getTimeStamp());
		return copy;
	}

	/**
	 * @return this offer, or a copy of it without {@link #lastPassSeenAt} when it has one
	 */
	AggregatedPrice withoutLastPass() {
		if (lastPassSeenAt == null) {
			return this;
		}
		AggregatedPrice copy = new AggregatedPrice();
		BeanUtils.copyProperties(this, copy, "lastPassSeenAt");
		return copy;
	}

	/**
	 * Copy of this offer for the other pages of the same product (ADR 0027).
	 *
	 * @param gtin GTIN of the page the offer belongs to
	 * @return the copy, without what only serves the aggregation ({@link #feedKey}, {@link #lastPassSeenAt})
	 */
	public AggregatedPrice forTwin(String gtin) {
		AggregatedPrice copy = new AggregatedPrice();
		BeanUtils.copyProperties(this, copy, "feedKey", "lastPassSeenAt");
		copy.gtin = gtin;
		return copy;
	}

	/**
	 * Tells whether the offer can be shown on a product of a vertical: always for a source of the market itself, only
	 * for the declared verticals for a source of another market (GOU-5237).
	 *
	 * @param vertical vertical of the product, {@code null} when it has none
	 * @return false when the source is not declared for that vertical on this market
	 */
	public boolean isDeclaredFor(String vertical) {
		return homeMarket == null
				|| vertical != null && declaredVerticals != null && declaredVerticals.contains(vertical);
	}

	/**
	 * @return true when the offer is in the main language of its market, or its language is unknown
	 */
	public boolean inMainLanguage() {
		return language == null || language.equals(market.languages().getFirst());
	}

	private static String languageOn(Market market, String language) {
		return market.languages().size() > 1 ? language : null;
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
	 * @return the end of validity of the offer (epoch ms), {@code null} for the 2-day rule (see {@link #expiresAt})
	 */
	public Long getExpiresAt() {
		return expiresAt;
	}

	public void setExpiresAt(Long expiresAt) {
		this.expiresAt = expiresAt;
	}

	/**
	 * @return when a pass last saw an offer of the same merchant and condition, for an offer read outside a pass only
	 *         (see {@link #lastPassSeenAt})
	 */
	public Long getLastPassSeenAt() {
		return lastPassSeenAt;
	}

	public void setLastPassSeenAt(Long lastPassSeenAt) {
		this.lastPassSeenAt = lastPassSeenAt;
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

	/**
	 * @return the market of the source, {@code null} when it is {@link #getMarket()} (see {@link #homeMarket})
	 */
	public Market getHomeMarket() {
		return homeMarket;
	}

	public void setHomeMarket(Market homeMarket) {
		this.homeMarket = homeMarket;
	}

	public Set<String> getDeclaredVerticals() {
		return declaredVerticals;
	}

	public void setDeclaredVerticals(Set<String> declaredVerticals) {
		this.declaredVerticals = declaredVerticals;
	}

	/**
	 * @return the language of the offer, {@code null} on a market with one language (see {@link #language})
	 */
	public String getLanguage() {
		return language;
	}

	public void setLanguage(String language) {
		this.language = language;
	}

	/**
	 * @return the GTIN of the page the offer belongs to, {@code null} on that page itself (see {@link #gtin})
	 */
	public String getGtin() {
		return gtin;
	}

	public void setGtin(String gtin) {
		this.gtin = gtin;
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
