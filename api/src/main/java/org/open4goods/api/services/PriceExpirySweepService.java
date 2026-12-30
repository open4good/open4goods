package org.open4goods.api.services;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.open4goods.api.services.aggregation.services.realtime.PriceAggregationService;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.MarketPriceFields;
import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.services.ProductIndexWriter;
import org.open4goods.services.productrepository.services.ProductIndexWriter.ScriptedUpdate;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.helpers.NOPLogger;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.client.elc.NativeQueryBuilder;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.scheduling.annotation.Scheduled;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.Refresh;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.json.JsonData;

/**
 * Recomputes, between two aggregations, the prices of the products whose best offer has expired (GOU-3099).
 *
 * <p>The aggregation ({@link PriceAggregationService#onProduct}) drops the offers older than
 * {@link ProductRepository#VALID_UNTIL_DURATION} only when it runs. Until the next aggregation of a product, the
 * index keeps an expired {@code price.minPrice}, {@code offersCount} and {@code price.conditions}: price filters,
 * price sorts, condition filters and offer counts of the site and the MCP are wrong for up to about four days.
 *
 * <p>A pass selects the products still alive ({@code lastChange} within {@code VALID_UNTIL_DURATION}) with offers
 * whose best offer has expired on one of their markets, oldest first, by pages ({@code search_after}), up to
 * {@code maxProductsPerPass}. For each one it replays {@link PriceAggregationService#refreshPrices} on {@code price}
 * and {@code offersCount}, then writes those two fields only, by a bulk of painless updates that leave
 * {@code lastChange} as it is. The script does nothing ({@code noop}) when the product's {@code lastChange} differs
 * from the one the pass read: the ingestion or the batch aggregated the product meanwhile, and their prices are newer.
 *
 * <p>{@code expiresAt} (GOU-5705, {@link org.open4goods.model.price.OfferValidity}): a product whose best offer has a
 * future {@code expiresAt} is alive whatever its {@code lastChange}. With {@code honourExpiresAt} off (the current
 * value, also the way back while the expiry by feed read is off), the pass ignores {@code expiresAt} for the offers:
 * every offer older than {@code VALID_UNTIL_DURATION} has expired and is dropped, otherwise the offers removed from a
 * feed would stay up to the 8 days of their {@code expiresAt}. With it on, an offer whose {@code expiresAt} is in the
 * future has not expired.
 *
 * <p>Known limit: an expired offer that is not the best offer is not selected; it stays in {@code price.offers} and
 * in {@code offersCount} until the next aggregation.
 */
public class PriceExpirySweepService {

	private static final Logger logger = LoggerFactory.getLogger(PriceExpirySweepService.class);

	/**
	 * Fields read for each product: the prices, the offers count, the version the update is guarded by and the
	 * vertical whose index gets the same update (ADR 0026).
	 */
	static final String[] SOURCE_FIELDS = { "lastChange", "price", "offersCount", "vertical" };

	/**
	 * Replaces {@code price} and {@code offersCount} unless the product changed since it was read. The guard compares
	 * {@code lastChange} as numbers: a missing or non-numeric value is a change.
	 */
	static final String UPDATE_SCRIPT = "def lc = ctx._source.lastChange; "
			+ "if (!(lc instanceof Number) || ((Number) lc).longValue() != ((Number) params.lastChange).longValue()) { ctx.op = 'noop'; } "
			+ "else { ctx._source.price = params.price; ctx._source.offersCount = params.offersCount; }";

	/** Conflicts with a concurrent update of the same product are retried, and the guard read again. */
	static final int RETRY_ON_CONFLICT = 3;

	private final ProductRepository productRepository;
	private final ElasticsearchClient client;
	private final String index;
	private final int pageSize;
	private final int maxProductsPerPass;

	/**
	 * The per-offer "price too old" lines of the aggregation would be one log line per product: not logged here,
	 * the pass logs its counters only.
	 */
	private final PriceAggregationService priceAggregation;

	/** Whether an offer whose {@code expiresAt} is in the future has not expired yet (GOU-5705). */
	private final boolean honourExpiresAt;

	/**
	 * @param productRepository  reads the products
	 * @param client             writes the updates
	 * @param index              products index, for instance {@code products-moustik}
	 * @param pageSize           products read and updated per page, at least 1
	 * @param maxProductsPerPass products handled at most per pass, at least 1
	 */
	public PriceExpirySweepService(ProductRepository productRepository, ElasticsearchClient client, String index,
			int pageSize, int maxProductsPerPass) {
		this(productRepository, client, index, pageSize, maxProductsPerPass, OfferExpiryByFeedRead.OFF);
	}

	/**
	 * Same, with the expiry of offers by feed read of the realtime aggregation (GOU-4803).
	 *
	 * @param offerExpiry expiry of offers by feed read, {@code null} read as {@link OfferExpiryByFeedRead#OFF}
	 */
	public PriceExpirySweepService(ProductRepository productRepository, ElasticsearchClient client, String index,
			int pageSize, int maxProductsPerPass, OfferExpiryByFeedRead offerExpiry) {
		this(productRepository, client, index, pageSize, maxProductsPerPass, offerExpiry, false);
	}

	/**
	 * Same, choosing whether the {@code expiresAt} of the offers counts (GOU-5705).
	 *
	 * @param offerExpiry     expiry of offers by feed read, {@code null} read as {@link OfferExpiryByFeedRead#OFF}
	 * @param honourExpiresAt {@code false} (current value): every offer older than {@code VALID_UNTIL_DURATION} has
	 *                        expired, whatever its {@code expiresAt}
	 */
	public PriceExpirySweepService(ProductRepository productRepository, ElasticsearchClient client, String index,
			int pageSize, int maxProductsPerPass, OfferExpiryByFeedRead offerExpiry, boolean honourExpiresAt) {
		this.priceAggregation = new PriceAggregationService(NOPLogger.NOP_LOGGER, null, offerExpiry, honourExpiresAt);
		this.honourExpiresAt = honourExpiresAt;
		if (pageSize < 1 || maxProductsPerPass < 1) {
			throw new IllegalArgumentException("pageSize and maxProductsPerPass must be at least 1");
		}
		this.productRepository = Objects.requireNonNull(productRepository, "productRepository");
		this.client = Objects.requireNonNull(client, "client");
		this.index = Objects.requireNonNull(index, "index");
		this.pageSize = pageSize;
		this.maxProductsPerPass = maxProductsPerPass;
	}

	/**
	 * Counters of a pass.
	 *
	 * @param selected   products read
	 * @param updated    products whose prices were replaced
	 * @param noop       products left as they were: changed since the read, or deleted
	 * @param failed     updates that failed, retried at the next pass
	 * @param durationMs duration of the pass
	 */
	public record SweepReport(long selected, long updated, long noop, long failed, long durationMs) {
	}

	/** Scheduled pass; an error is logged and the next pass runs as planned. */
	@Scheduled(fixedDelayString = "${api.price-expiry-sweep.interval:PT30M}",
			initialDelayString = "${api.price-expiry-sweep.initial-delay:PT10M}")
	public void scheduledSweep() {
		try {
			sweep(System.currentTimeMillis());
		} catch (RuntimeException e) {
			logger.error("Expired price sweep failed", e);
		}
	}

	/**
	 * Runs one pass.
	 *
	 * @param now current time, epoch millis: offers seen before {@code now - VALID_UNTIL_DURATION} have expired
	 * @return the counters of the pass, also logged on one line (WARN with the first failure when an update failed);
	 *         a bulk that cannot be sent counts its products as failed and ends the pass
	 */
	public SweepReport sweep(long now) {
		long started = System.currentTimeMillis();
		long expiredBefore = now - ProductRepository.VALID_UNTIL_DURATION;
		long selected = 0;
		long updated = 0;
		long noop = 0;
		long failed = 0;
		List<Object> after = null;
		String firstFailure = null;

		while (selected < maxProductsPerPass) {
			int size = (int) Math.min(pageSize, maxProductsPerPass - selected);
			SearchHits<Product> hits = productRepository.search(query(expiredBefore, now, size, after), index);
			if (hits.getSearchHits().isEmpty()) {
				break;
			}
			List<Product> products = new ArrayList<>(hits.getSearchHits().size());
			for (SearchHit<Product> hit : hits.getSearchHits()) {
				products.add(hit.getContent());
				after = hit.getSortValues();
			}
			selected += products.size();

			List<BulkResponseItem> response;
			try {
				response = write(products, now);
			} catch (IOException | ElasticsearchException e) {
				// Elasticsearch unavailable or overloaded (429): the next pass selects these products again
				failed += products.size();
				firstFailure = firstFailure == null ? e.getMessage() : firstFailure;
				break;
			}
			for (BulkResponseItem item : response) {
				if (item.error() == null) {
					if ("noop".equals(item.result())) {
						noop++;
					} else {
						updated++;
					}
				} else if (item.status() == 404) {
					// Product deleted since it was read: nothing left to correct
					noop++;
				} else {
					failed++;
					if (firstFailure == null) {
						firstFailure = "product " + item.id() + ": " + item.status() + " " + item.error().type() + " "
								+ item.error().reason();
					}
				}
			}
			if (products.size() < size) {
				break;
			}
		}

		SweepReport report = new SweepReport(selected, updated, noop, failed, System.currentTimeMillis() - started);
		String limit = selected >= maxProductsPerPass ? " (max per pass reached)" : "";
		if (failed == 0) {
			logger.info("Expired price sweep: {} selected, {} updated, {} noop, {} failed in {} ms{}", report.selected(),
					report.updated(), report.noop(), report.failed(), report.durationMs(), limit);
		} else {
			logger.warn("Expired price sweep: {} selected, {} updated, {} noop, {} failed in {} ms{}, first failure: {}",
					report.selected(), report.updated(), report.noop(), report.failed(), report.durationMs(), limit,
					firstFailure);
		}
		return report;
	}

	/**
	 * Products alive ({@link ProductRepository#aliveQuery}: {@code lastChange} after {@code expiredBefore}, or a best
	 * offer whose {@code expiresAt} is after {@code now}), with offers on a market whose best offer has expired (seen
	 * before {@code expiredBefore} and, with {@code honourExpiresAt}, no {@code expiresAt} after {@code now}), sorted for {@code search_after}: oldest
	 * best offer first (the French one, a product without French offer last), then {@code lastChange}, then the stable
	 * tie-break of the repository (normalized GTIN). A product updated during the pass leaves the selection, which does
	 * not move the following pages.
	 */
	NativeQuery query(long expiredBefore, long now, int size, List<Object> after) {
		String cutoff = String.valueOf(expiredBefore);
		Query selection = Query.of(q -> q.bool(b -> b
				.filter(ProductRepository.aliveQuery(expiredBefore, now, List.of(Market.values())))
				.filter(f -> f.bool(markets -> {
					for (Market market : Market.values()) {
						markets.should(s -> s.bool(expired -> {
							expired.filter(o -> o.range(r -> r.number(n -> n
									.field(MarketPriceFields.path(market, MarketPriceFields.OFFERS_COUNT)).gt(0d))))
									.filter(o -> o.range(r -> r.date(d -> d
											.field(MarketPriceFields.path(market, MarketPriceFields.MIN_PRICE_TIMESTAMP))
											.lt(cutoff))));
							if (honourExpiresAt) {
								expired.mustNot(o -> o.range(r -> r.date(d -> d
										.field(MarketPriceFields.path(market, MarketPriceFields.MIN_PRICE_EXPIRES_AT))
										.gt(String.valueOf(now)))));
							}
							return expired;
						}));
					}
					return markets.minimumShouldMatch("1");
				}))));
		NativeQueryBuilder builder = new NativeQueryBuilder()
				.withQuery(selection)
				.withSourceFilter(ProductRepository.customSourceFilter(SOURCE_FIELDS, null))
				.withSort(Sort.by(Sort.Order.asc(MarketPriceFields.MIN_PRICE_TIMESTAMP), Sort.Order.asc("lastChange"),
						ProductRepository.stableSortTieBreak()))
				.withPageable(PageRequest.of(0, size));
		if (after != null) {
			builder.withSearchAfter(after);
		}
		return builder.build();
	}

	/**
	 * Recomputes the prices of the page and sends them in one bulk, without refresh, to the global index and to the
	 * index of each product's vertical ({@link ProductIndexWriter#update}).
	 */
	private List<BulkResponseItem> write(List<Product> products, long now) throws IOException {
		List<ScriptedUpdate> updates = new ArrayList<>(products.size());
		for (Product product : products) {
			long readVersion = product.getLastChange();
			priceAggregation.refreshPrices(product, now);
			Map<String, JsonData> params = new LinkedHashMap<>();
			params.put("lastChange", JsonData.of(readVersion));
			params.put("price", JsonData.of(product.getPrice()));
			params.put("offersCount", JsonData.of(product.getOffersCount()));
			updates.add(new ScriptedUpdate(String.valueOf(product.getId()), product.getVertical(), UPDATE_SCRIPT, params));
		}
		return productRepository.getIndexWriter().update(client, index, updates, RETRY_ON_CONFLICT, Refresh.False);
	}
}
