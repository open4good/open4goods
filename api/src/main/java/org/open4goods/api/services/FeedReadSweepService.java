package org.open4goods.api.services;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.services.FeedReadJournalService.SettledRead;
import org.open4goods.api.services.aggregation.services.realtime.PriceAggregationService;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.Product;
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
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.json.JsonData;

/**
 * Sweep of the offers of a feed after a valid read of it (GOU-4803, lot 3 of GOU-4800, PR 2), in dry run and on; no
 * bean in off.
 *
 * <p>Every {@code api.offer-expiry.sweep-interval}, settles the reads whose fragments are aggregated
 * ({@link FeedReadJournalService#settleReads()}, the wait bounded by {@code settle-timeout}), then sweeps the feed of
 * each settled read that is its last valid read ({@link OfferExpiryByFeedRead#validReadStart}). The sweep reads the
 * products whose {@code price.offerFeedKeys} holds the feed, by pages ({@code search_after}), and counts the offers of
 * the feed, in {@code price.offers} and {@code price.feedOffers}, still within 48 h, and among them those seen before
 * the start of the read: expired. In mode on, the products with an expired offer lose it, get their prices recomputed
 * ({@link PriceAggregationService#refreshPrices}) and written by the guarded script of the expired price sweep
 * ({@link PriceExpirySweepService#UPDATE_SCRIPT}: {@code noop} when {@code lastChange} moved since the read). In dry
 * run nothing is written.
 *
 * <p>Each page read from the index takes the newer offer states still in the indexation queues: a settled read has
 * handed its products to these queues, which may not have written them yet.
 *
 * <p>Measure, one INFO line and one {@link FeedSweep} per feed ({@code GET /feeds/expiry}). {@code cameBack} counts
 * the products whose offer of the feed was expired at the previous sweep of the feed (in this JVM) and that the read
 * gave again: an upper bound of the wrong expiries, whatever their cause (failed aggregation batch, product lookup
 * failed, products rejected by Elasticsearch, update lost by an aggregation reading the index before an earlier write,
 * merchant listing an offer again).
 */
public class FeedReadSweepService {

	private static final Logger logger = LoggerFactory.getLogger(FeedReadSweepService.class);

	/** Products remembered per feed for {@link FeedSweep#cameBack()}. */
	static final int MAX_REMEMBERED_PRODUCTS = 10_000;

	private final ProductRepository productRepository;
	private final ElasticsearchClient client;
	private final String index;
	private final int pageSize;
	private final Mode mode;
	private final FeedReadJournalService journal;
	private final OfferExpiryByFeedRead offerExpiry;

	/** Same rule as the realtime aggregation; per-offer lines not logged, the sweep logs its counters. */
	private final PriceAggregationService priceAggregation;

	/** Last sweep of each feed. */
	private final Map<String, FeedSweep> lastSweeps = new ConcurrentHashMap<>();

	/** Products with an expired offer at the last sweep of each feed. */
	private final Map<String, Set<Long>> expiredProducts = new ConcurrentHashMap<>();

	/**
	 * Counters of the sweep of a feed.
	 *
	 * @param feedKey         key of the feed
	 * @param readStartedAt   start of the valid read swept
	 * @param mode            {@code DRY_RUN}: counted only; {@code ON}: expired offers removed
	 * @param products        products holding an offer of the feed
	 * @param offers          offers of the feed within 48 h, shown or kept apart
	 * @param offersShown     those of {@code price.offers}, shown on the site
	 * @param expired         offers of the feed within 48 h seen before the start of the read
	 * @param expiredShown    those of {@code price.offers}
	 * @param updated         products written (mode on)
	 * @param noop            products left as they were: changed since the read, or deleted (mode on)
	 * @param failed          updates that failed (mode on)
	 * @param previousExpired products with an expired offer at the previous sweep of the feed, at most
	 *                        {@value #MAX_REMEMBERED_PRODUCTS}
	 * @param cameBack        those to which the read gave the offer of the feed again
	 * @param sweptAt         end of the sweep, epoch ms
	 * @param durationMs      duration of the sweep
	 */
	public record FeedSweep(String feedKey, long readStartedAt, Mode mode, long products, long offers,
			long offersShown, long expired, long expiredShown, long updated, long noop, long failed, long previousExpired, long cameBack, long sweptAt,
			long durationMs) {
	}

	/**
	 * @param productRepository reads the products
	 * @param client            writes the updates
	 * @param index             products index
	 * @param pageSize          products per page, at least 1
	 * @param mode              {@link Mode#DRY_RUN} or {@link Mode#ON}
	 * @param journal           feed read journal
	 * @param offerExpiry       expiry of offers by feed read of the realtime aggregation
	 */
	public FeedReadSweepService(ProductRepository productRepository, ElasticsearchClient client, String index,
			int pageSize, Mode mode, FeedReadJournalService journal, OfferExpiryByFeedRead offerExpiry) {
		if (pageSize < 1 || mode == null || mode == Mode.OFF) {
			throw new IllegalArgumentException("pageSize must be at least 1 and mode dry run or on");
		}
		this.productRepository = Objects.requireNonNull(productRepository, "productRepository");
		this.client = Objects.requireNonNull(client, "client");
		this.index = Objects.requireNonNull(index, "index");
		this.pageSize = pageSize;
		this.mode = mode;
		this.journal = Objects.requireNonNull(journal, "journal");
		this.offerExpiry = Objects.requireNonNull(offerExpiry, "offerExpiry");
		this.priceAggregation = new PriceAggregationService(NOPLogger.NOP_LOGGER, null, offerExpiry);
	}

	/** Scheduled check; an error is logged and the next check runs as planned. */
	@Scheduled(fixedDelayString = "${api.offer-expiry.sweep-interval:PT5M}",
			initialDelayString = "${api.offer-expiry.sweep-interval:PT5M}")
	public void scheduledSweep() {
		try {
			sweepSettledReads(System::currentTimeMillis);
		} catch (RuntimeException e) {
			logger.error("Sweep of the offers by feed read failed", e);
		}
	}

	/**
	 * Settles the reads whose fragments are aggregated, then sweeps the feed of each one that is its last valid read.
	 *
	 * @param clock current time, epoch millis, read for each feed: a sweep can take a while
	 * @return the sweeps run
	 */
	public List<FeedSweep> sweepSettledReads(LongSupplier clock) {
		journal.settleReads();
		List<FeedSweep> sweeps = new ArrayList<>();
		for (SettledRead read : journal.drainSettledReads()) {
			OptionalLong valid = offerExpiry.validReadStart(read.feedKey());
			if (valid.isPresent() && valid.getAsLong() == read.startedAt()) {
				try {
					sweeps.add(sweep(read.feedKey(), read.startedAt(), clock.getAsLong()));
				} catch (RuntimeException e) {
					// Elasticsearch unavailable: the next valid read of the feed sweeps it, the other feeds go on
					logger.error("Sweep of feed {} (read started at {}) failed: deferred to its next read",
							read.feedKey(), read.startedAt(), e);
				}
			} else {
				logger.info("Feed read of {} started at {} settled but not the last valid read of the feed: not swept",
						read.feedKey(), read.startedAt());
			}
		}
		return sweeps;
	}

	/**
	 * Sweeps the offers of a feed against a valid read of it. Each page read from the index first gets the newest offer
	 * state of its products still in the indexation queues ({@link ProductRepository#applyNewerOfferStates}): a read is
	 * settled once its fragments are handed to these queues, not written. The products are not changed between the read
	 * and this call, as the method requires, and a product taking a queued state takes its {@code lastChange} too, so
	 * its update in mode on stays {@code noop} until the queued write is indexed.
	 *
	 * @param feedKey   key of the feed
	 * @param readStart start of the read: the offers of the feed seen before it have expired
	 * @param now       current time, epoch millis
	 * @return the counters, also logged on one line
	 */
	public FeedSweep sweep(String feedKey, long readStart, long now) {
		long started = System.currentTimeMillis();
		long aliveSince = now - ProductRepository.VALID_UNTIL_DURATION;
		Set<Long> previous = expiredProducts.getOrDefault(feedKey, Set.of());
		Set<Long> expiredNow = new HashSet<>();
		long products = 0, offers = 0, offersShown = 0, expired = 0, expiredShown = 0, updated = 0, noop = 0, failed = 0;
		long cameBack = 0;
		String firstFailure = null;
		List<Object> after = null;
		while (true) {
			SearchHits<Product> hits = productRepository.search(query(feedKey, after), index);
			List<ScriptedUpdate> updates = new ArrayList<>();
			List<Product> page = new ArrayList<>();
			for (SearchHit<Product> hit : hits.getSearchHits()) {
				after = hit.getSortValues();
				page.add(hit.getContent());
			}
			productRepository.applyNewerOfferStates(page);
			for (Product product : page) {
				products++;
				List<AggregatedPrice> ofFeed = new ArrayList<>();
				product.getPrice().getOffers().stream().filter(o -> feedKey.equals(o.getFeedKey())).forEach(ofFeed::add);
				int shown = ofFeed.size();
				product.getPrice().getFeedOffers().stream().filter(o -> feedKey.equals(o.getFeedKey())).forEach(ofFeed::add);
				// By identity: offers are equal on their price only
				Set<AggregatedPrice> stale = Collections.newSetFromMap(new IdentityHashMap<>());
				boolean fresh = false;
				for (int i = 0; i < ofFeed.size(); i++) {
					AggregatedPrice offer = ofFeed.get(i);
					if (offer.getTimeStamp() == null || offer.getTimeStamp() < aliveSince) {
						continue;
					}
					offers++;
					offersShown += i < shown ? 1 : 0;
					fresh |= offer.getTimeStamp() >= readStart;
					if (offer.getTimeStamp() < readStart) {
						stale.add(offer);
						expired++;
						expiredShown += i < shown ? 1 : 0;
					}
				}
				cameBack += fresh && previous.contains(product.getId()) ? 1 : 0;
				if (!stale.isEmpty() && expiredNow.size() < MAX_REMEMBERED_PRODUCTS) {
					expiredNow.add(product.getId());
				}
				if (!stale.isEmpty() && mode == Mode.ON) {
					updates.add(expire(product, stale, now));
				}
			}
			if (!updates.isEmpty()) {
				try {
					for (BulkResponseItem item : productRepository.getIndexWriter().update(client, index, updates,
							PriceExpirySweepService.RETRY_ON_CONFLICT, Refresh.False)) {
						if (item.error() == null) {
							updated += "noop".equals(item.result()) ? 0 : 1;
							noop += "noop".equals(item.result()) ? 1 : 0;
						} else if (item.status() == 404) {
							noop++;
						} else {
							failed++;
							firstFailure = firstFailure == null ? item.id() + ": " + item.error().reason() : firstFailure;
						}
					}
				} catch (IOException | ElasticsearchException e) {
					// Elasticsearch unavailable or overloaded: the realtime aggregation applies the rule meanwhile
					failed += updates.size();
					firstFailure = firstFailure == null ? e.getMessage() : firstFailure;
					break;
				}
			}
			if (hits.getSearchHits().size() < pageSize) {
				break;
			}
		}
		expiredProducts.put(feedKey, expiredNow);
		FeedSweep sweep = new FeedSweep(feedKey, readStart, mode, products, offers, offersShown, expired, expiredShown,
				updated, noop,
				failed, previous.size(), cameBack, System.currentTimeMillis(), System.currentTimeMillis() - started);
		lastSweeps.put(feedKey, sweep);
		logger.info("Sweep of feed {} ({}, read started at {}): {} products, {} offers ({} shown), {} expired ({} shown), "
				+ "{} updated, {} noop, {} failed, {} of {} previously expired came back in {} ms{}", feedKey, mode,
				readStart, products, offers, offersShown, expired, expiredShown, updated, noop, failed, cameBack,
				previous.size(),
				sweep.durationMs(), firstFailure == null ? "" : ", first failure: " + firstFailure);
		return sweep;
	}

	/**
	 * @return the last sweep of each feed in this JVM, sorted by feed key
	 */
	public List<FeedSweep> lastSweeps() {
		return List.copyOf(new TreeMap<>(lastSweeps).values());
	}

	/**
	 * Removes the expired offers from the product, recomputes its prices and builds their guarded update, on the
	 * {@code lastChange} read from the index or taken from the queue.
	 */
	private ScriptedUpdate expire(Product product, Set<AggregatedPrice> stale, long now) {
		long readVersion = product.getLastChange();
		// A queued state shares its prices with the product waiting in the queue: change a copy
		product.setPrice(BatchOfferMerger.copyOf(product.getPrice()));
		product.getPrice().getOffers().removeIf(stale::contains);
		product.getPrice().getFeedOffers().removeIf(stale::contains);
		priceAggregation.refreshPrices(product, now);
		Map<String, JsonData> params = new LinkedHashMap<>();
		params.put("lastChange", JsonData.of(readVersion));
		params.put("price", JsonData.of(product.getPrice()));
		params.put("offersCount", JsonData.of(product.getOffersCount()));
		return new ScriptedUpdate(String.valueOf(product.getId()), product.getVertical(),
				PriceExpirySweepService.UPDATE_SCRIPT, params);
	}

	/**
	 * Products holding an offer of the feed, sorted by the stable tie-break of the repository for {@code search_after}.
	 */
	NativeQuery query(String feedKey, List<Object> after) {
		NativeQueryBuilder builder = new NativeQueryBuilder()
				.withQuery(q -> q.bool(b -> b.filter(f -> f.term(t -> t.field("price.offerFeedKeys").value(feedKey)))))
				.withSourceFilter(ProductRepository.customSourceFilter(PriceExpirySweepService.SOURCE_FIELDS, null))
				.withSort(Sort.by(ProductRepository.stableSortTieBreak()))
				.withPageable(PageRequest.of(0, pageSize));
		if (after != null) {
			builder.withSearchAfter(after);
		}
		return builder.build();
	}
}
