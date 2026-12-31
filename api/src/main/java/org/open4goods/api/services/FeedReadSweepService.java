package org.open4goods.api.services;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.LongSupplier;

import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.dto.GroupExpiryReport;
import org.open4goods.api.model.FeedRead;
import org.open4goods.api.services.OfferExpiryByFeedRead.CompletePass;
import org.open4goods.api.services.aggregation.services.realtime.PriceAggregationService;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.Product;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.productrepository.services.ProductIndexWriter.ScriptedUpdate;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.helpers.NOPLogger;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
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
import co.elastic.clients.elasticsearch._types.ShardStatistics;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.json.JsonData;

/**
 * Sweep of the offers of a group, the feeds of one datasource configuration, once a feed pass read them all (GOU-4803,
 * by group since GOU-4952), in dry run and on; no bean in off.
 *
 * <p>Every {@code api.offer-expiry.sweep-interval}, settles the reads whose fragments are aggregated
 * ({@link FeedReadJournalService#settleReads()}, the wait bounded by {@code settle-timeout}), then sweeps each
 * group whose last complete pass ({@link OfferExpiryByFeedRead#expiredBefore}) is newer than its last sweep: one sweep per
 * group and pass, whatever its number of feeds. A pass completed or a sweep cut just before a restart is thus swept after
 * it (GOU-4953). The groups go from the smallest to the largest by the offers of their last sweep, those never swept
 * after them: a large merchant does not hold back the others (GOU-5871). The sweep reads the products whose
 * {@code price.offerFeedKeys} holds a feed of the
 * group, configured or not any more, by pages ({@code search_after}), and counts the offers of the group, in
 * {@code price.offers} and {@code price.feedOffers}, still within 48 h, and among them those seen before the start of
 * the pass: expired. In mode on, the products with an expired offer lose it, get their prices recomputed
 * ({@link PriceAggregationService#refreshPrices}) and written by the guarded script of the expired price sweep
 * ({@link PriceExpirySweepService#UPDATE_SCRIPT}: {@code noop} when {@code lastChange} moved since the read). In dry
 * run nothing is written.
 *
 * <p>Each page read from the index takes the newer offer states still in the indexation queues: a settled read has
 * handed its products to these queues, which may not have written them yet. A product written but not visible to the
 * search yet ({@code refresh_interval}, 80 s) is in neither: a group is swept only {@code sweep-delay} after the last read
 * that completes its pass was settled (GOU-5311).
 *
 * <p>No new page is read while a batch runs, complete or of one vertical ({@link BatchPause}, GOU-5871): a sweep due waits
 * for its end, and a running one finishes the page it has started, its write included, waits before the next one, then
 * goes on from there with its counters. The reads are still settled meanwhile.
 *
 * <p>In mode on, the index is refreshed before the first page of each group swept (GOU-5892): a batch started and ended
 * between two checks pauses nothing, and the products it wrote, whose {@code lastChange} may not have moved, would pass
 * the guard of the script in their previous version. A group whose refresh fails is left to the next check.
 *
 * <p>Measure, one INFO line and one {@link GroupSweep} per group ({@code GET /feeds/expiry}). {@code cameBack} counts
 * the products left without any offer of the group by its previous sweep and to which the pass gave one
 * again: an upper bound of the wrong expiries, whatever their cause (failed aggregation batch, product lookup
 * failed, products rejected by Elasticsearch, update lost by an aggregation reading the index before an earlier write,
 * merchant listing an offer again). The last sweep of each group and the products remembered for {@code cameBack} are
 * written after each sweep to {@link #MEASURE_FILE}, next to the journal, and read back at startup (GOU-4953).
 */
public class FeedReadSweepService {

	private static final Logger logger = LoggerFactory.getLogger(FeedReadSweepService.class);

	/** Products remembered per group for {@link GroupSweep#cameBack()}. */
	static final int MAX_REMEMBERED_PRODUCTS = 10_000;

	/** File of the measure, in the folder of the feed read journal. */
	static final String MEASURE_FILE = "offer-expiry-measure.json";

	/** Bean name of the scheduler of the sweep, which can last for hours: its own thread (GOU-4953). */
	public static final String SCHEDULER = "feedReadSweepScheduler";

	private final ProductRepository productRepository;
	private final ElasticsearchClient client;
	private final String index;
	private final int pageSize;
	private final Mode mode;
	private final Duration sweepDelay;
	private final FeedReadJournalService journal;
	private final OfferExpiryByFeedRead offerExpiry;
	private final BatchPause batchPause;

	/** Same rule as the realtime aggregation; per-offer lines not logged, the sweep logs its counters. */
	private final PriceAggregationService priceAggregation;

	/** Last sweep of each group and what the next one compares with. */
	private final Map<String, GroupMeasure> measures = new ConcurrentHashMap<>();

	/** {@code expiredBefore} of the last sweep of each group, ended or failed. */
	private final Map<String, Long> sweptBefore = new ConcurrentHashMap<>();

	private final JsonStateFile<MeasureFile> measureFile;

	/** Set when the api stops: the running sweep ends at its next page, or at its write if it fails. */
	private volatile boolean stopping;

	/** The index could not be refreshed before the sweep of a group: nothing was read, nothing is recorded. */
	private static final class IndexNotRefreshedException extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private IndexNotRefreshedException(Throwable cause) {
			super(cause);
		}
	}

	/**
	 * Counters of the sweep of a group.
	 *
	 * @param datasourceConfigName datasource configuration of the feeds of the group
	 * @param expiredBefore        start of the complete pass swept, or of the valid read for a group of one feed: the
	 *                             offers seen before it have expired, epoch ms
	 * @param mode                 {@code DRY_RUN}: counted only; {@code ON}: expired offers removed
	 * @param products             products holding an offer of the group
	 * @param offers               offers of the group within 48 h, shown or kept apart
	 * @param offersShown          those of {@code price.offers}, shown on the site
	 * @param expired              offers of the group within 48 h seen before {@code expiredBefore}
	 * @param expiredShown         those of {@code price.offers}
	 * @param movedShown           shown offers not expired that a rule by feed would have made disappear: the product
	 *                             moved to a feed read after the one that no longer gives it
	 * @param updated              products written (mode on)
	 * @param noop                 products left as they were: changed since they were read, or deleted (mode on)
	 * @param failed               updates that failed (mode on)
	 * @param previousExpired      products left with expired offers of the group only by its previous sweep, at most
	 *                             {@value #MAX_REMEMBERED_PRODUCTS}
	 * @param cameBack             those to which the pass gave an offer of the group again
	 * @param sweptAt              end of the sweep, epoch ms
	 * @param durationMs           duration of the sweep, without its pauses during a batch
	 */
	public record GroupSweep(String datasourceConfigName, long expiredBefore, Mode mode, long products, long offers,
			long offersShown, long expired, long expiredShown, long movedShown, long updated, long noop, long failed,
			long previousExpired, long cameBack, long sweptAt, long durationMs) {
	}

	/**
	 * @param productRepository reads the products
	 * @param client            writes the updates
	 * @param index             products index
	 * @param pageSize          products per page, at least 1
	 * @param mode              {@link Mode#DRY_RUN} or {@link Mode#ON}
	 * @param sweepDelay        wait between the last settled read of a complete pass and its sweep
	 * @param journal           feed read journal
	 * @param offerExpiry       expiry of offers by feed read of the realtime aggregation
	 * @param batchPause        waits for the end of the batch in progress
	 */
	public FeedReadSweepService(ProductRepository productRepository, ElasticsearchClient client, String index,
			int pageSize, Mode mode, Duration sweepDelay, FeedReadJournalService journal, OfferExpiryByFeedRead offerExpiry,
			BatchPause batchPause) {
		if (pageSize < 1 || mode == null || mode == Mode.OFF) {
			throw new IllegalArgumentException("pageSize must be at least 1 and mode dry run or on");
		}
		this.productRepository = Objects.requireNonNull(productRepository, "productRepository");
		this.client = Objects.requireNonNull(client, "client");
		this.index = Objects.requireNonNull(index, "index");
		this.pageSize = pageSize;
		this.mode = mode;
		this.sweepDelay = Objects.requireNonNull(sweepDelay, "sweepDelay");
		this.journal = Objects.requireNonNull(journal, "journal");
		this.offerExpiry = Objects.requireNonNull(offerExpiry, "offerExpiry");
		this.batchPause = Objects.requireNonNull(batchPause, "batchPause");
		this.priceAggregation = new PriceAggregationService(NOPLogger.NOP_LOGGER, null, offerExpiry);
		this.measureFile = new JsonStateFile<>(journal.sibling(MEASURE_FILE), MeasureFile.class, "offer expiry measure",
				Clock.systemUTC());
		measureFile.read().map(MeasureFile::groups).orElse(List.of()).stream()
				.filter(measure -> measure != null && measure.lastSweep() != null
						&& measure.lastSweep().datasourceConfigName() != null)
				.forEach(measure -> {
					measures.put(measure.lastSweep().datasourceConfigName(), measure);
					sweptBefore.put(measure.lastSweep().datasourceConfigName(), measure.lastSweep().expiredBefore());
				});
	}

	/** Scheduled check; an error is logged and the next check runs as planned. */
	@Scheduled(fixedDelayString = "${api.offer-expiry.sweep-interval:PT5M}",
			initialDelayString = "${api.offer-expiry.sweep-interval:PT5M}", scheduler = SCHEDULER)
	public void scheduledSweep() {
		try {
			sweepSettledReads(System::currentTimeMillis);
		} catch (RuntimeException e) {
			logger.error("Sweep of the offers by feed read failed", e);
		}
	}

	/**
	 * Ends the running sweep at its next page, or at its write if it fails, when the api stops: its group is swept again
	 * after the restart.
	 */
	@EventListener(ContextClosedEvent.class)
	public void stop() {
		stopping = true;
	}

	/**
	 * Settles the reads whose fragments are aggregated, then sweeps once each group whose last complete pass was not
	 * swept yet: the read that settles last completes the pass. A pass completed less than the sweep delay ago is left to
	 * a next check, the other groups go on; so is a group whose index refresh failed (mode on). While a batch runs, no
	 * group starts: its complete pass and the current time are read after the wait.
	 *
	 * @param clock current time, epoch millis, read for each group: a sweep can take a while
	 * @return the sweeps run
	 */
	public List<GroupSweep> sweepSettledReads(LongSupplier clock) {
		journal.settleReads();
		List<GroupSweep> sweeps = new ArrayList<>();
		for (String group : smallestFirst(journal.groups())) {
			try {
				Duration waited = awaitNoBatch("Sweep of the offers by feed read");
				// In mode on, the sweep of a group due refreshes the index itself
				if (mode == Mode.DRY_RUN && !waited.isZero()) {
					refreshAfterBatch("Sweep of the offers by feed read");
				}
			} catch (CancellationException e) {
				logger.info("Sweep of the offers by feed read stopped with the api during a batch: done after the restart");
				return sweeps;
			}
			long swept = sweptBefore.getOrDefault(group, Long.MIN_VALUE);
			offerExpiry.recordInvalidReads(group, swept);
			Optional<CompletePass> pass = offerExpiry.lastCompletePass(group);
			if (pass.isEmpty() || pass.get().expiredBefore() <= swept) {
				continue;
			}
			long expiredBefore = pass.get().expiredBefore();
			long now = clock.getAsLong();
			if (now - pass.get().settledAt() < sweepDelay.toMillis() || offerExpiry.awaitsRegistry(group)) {
				// Its last products may not be visible to the search yet, or the feed line registry has not merged what
				// the pass saw (GOU-5708): not recorded as swept, taken by a next check
				continue;
			}
			try {
				sweeps.add(sweep(group, expiredBefore, now));
			} catch (CancellationException e) {
				logger.info("Sweep of group {} (offers before {}) stopped with the api: done again after the restart", group,
						expiredBefore);
				return sweeps;
			} catch (IndexNotRefreshedException e) {
				logger.warn("Sweep of group {} (offers before {}) not started, index {} not refreshed: done at the next check",
						group, expiredBefore, index, e.getCause());
				continue;
			} catch (RuntimeException e) {
				// Elasticsearch unavailable: the next complete pass of the group sweeps it, the other groups go on
				logger.error("Sweep of group {} (offers before {}) failed: deferred to its next pass", group,
						expiredBefore, e);
			}
			sweptBefore.put(group, expiredBefore);
		}
		return sweeps;
	}

	/** The groups by the offers of their last sweep, those never swept last, then by name. */
	private List<String> smallestFirst(List<String> groups) {
		return groups.stream().sorted(Comparator.<String>comparingLong(group -> {
			GroupMeasure measure = measures.get(group);
			return measure == null ? Long.MAX_VALUE : measure.lastSweep().offers();
		}).thenComparing(Comparator.naturalOrder())).toList();
	}

	/**
	 * Waits until no batch runs, the reads being settled meanwhile.
	 *
	 * @return the time waited, zero without batch
	 * @throws CancellationException when the api stops during the wait
	 */
	private Duration awaitNoBatch(String paused) {
		return batchPause.awaitNoBatch(paused, () -> stopping, journal::settleReads);
	}

	/**
	 * Before the first page of a group in mode on: refreshes the index, whether a batch was seen or not, then waits until
	 * no batch runs. A batch met by then has written since the refresh: the index is refreshed again after it.
	 *
	 * @return the time waited, zero without batch
	 * @throws CancellationException      when the api stops
	 * @throws IndexNotRefreshedException when a refresh fails
	 */
	private Duration refreshThenAwaitNoBatch(String paused) {
		Duration total = Duration.ZERO;
		Duration waited;
		do {
			try {
				refreshIndex();
			} catch (IOException | RuntimeException e) {
				if (stopping) {
					throw (CancellationException) new CancellationException("The api stops").initCause(e);
				}
				throw new IndexNotRefreshedException(e);
			}
			waited = awaitNoBatch(paused);
			total = total.plus(waited);
		} while (!waited.isZero());
		return total;
	}

	/** Refreshes the index after a pause; a failure is logged and the sweep goes on. */
	private void refreshAfterBatch(String paused) {
		try {
			refreshIndex();
		} catch (IOException | ElasticsearchException e) {
			logger.warn("{}: index {} not refreshed after the batch, its last products may be read in their previous version",
					paused, index, e);
		}
	}

	/**
	 * Makes the products already written visible to the search. A batch writes some without moving their
	 * {@code lastChange}: the guard of the update would not stop a page read in their previous version from overwriting
	 * them.
	 */
	private void refreshIndex() throws IOException {
		ShardStatistics shards = client.indices().refresh(refresh -> refresh.index(index)).shards();
		// Answered 200 even when shards failed
		if (shards != null && shards.failed().intValue() > 0) {
			throw new IOException("Refresh failed on " + shards.failed() + " of " + shards.total() + " shards");
		}
	}

	/**
	 * Sweeps the offers of a group against a complete pass over its feeds. Each page read from the index first gets the
	 * newest offer state of its products still in the indexation queues
	 * ({@link ProductRepository#applyNewerOfferStates}): a read is settled once its fragments are handed to these
	 * queues, not written. The products are not changed between the read and this call, as the method requires, and a
	 * product taking a queued state takes its {@code lastChange} too, so its update in mode on stays {@code noop} until
	 * the queued write is indexed.
	 *
	 * <p>A batch pauses the sweep before a page is read, never between its read and its write. The offers are still counted
	 * as of {@code now} after the pause, as without it; the prices of the products written are computed at {@code now} plus
	 * the time paused, so that an offer that reached 48 h meanwhile is not kept.
	 *
	 * <p>In mode on, the index is refreshed before the first page; a failed refresh throws, nothing being read or recorded.
	 *
	 * @param group         datasource configuration of the feeds
	 * @param expiredBefore the offers of the group seen before this date have expired, epoch millis
	 * @param now           current time, epoch millis
	 * @return the counters, also logged on one line and written to the measure file
	 * @throws CancellationException when the api stops before its last page, or during a write that then fails: nothing is
	 *                               recorded
	 */
	public GroupSweep sweep(String group, long expiredBefore, long now) {
		long started = System.currentTimeMillis();
		long aliveSince = now - ProductRepository.VALID_UNTIL_DURATION;
		GroupMeasure measure = measures.get(group);
		Set<Long> previous = measure == null ? Set.of() : measure.expiredProducts();
		Set<Long> expiredNow = new HashSet<>();
		long products = 0, offers = 0, offersShown = 0, expired = 0, expiredShown = 0, movedShown = 0, updated = 0, noop = 0, failed = 0;
		long cameBack = 0;
		String firstFailure = null;
		Map<String, Optional<FeedRead>> lastValidReads = new HashMap<>();
		List<Object> after = null;
		long paused = 0;
		while (true) {
			if (stopping) {
				throw new CancellationException("The api stops");
			}
			String step = "Sweep of group " + group;
			if (after == null && mode == Mode.ON) {
				paused += refreshThenAwaitNoBatch(step).toMillis();
			} else {
				Duration waited = awaitNoBatch(step);
				paused += waited.toMillis();
				if (!waited.isZero()) {
					refreshAfterBatch(step);
				}
			}
			// A sweep can be long: the reads aggregated meanwhile are settled, a restart would lose them
			journal.settleReads();
			SearchHits<Product> hits = productRepository.search(query(group, after), index);
			List<ScriptedUpdate> updates = new ArrayList<>();
			List<Product> page = new ArrayList<>();
			for (SearchHit<Product> hit : hits.getSearchHits()) {
				after = hit.getSortValues();
				page.add(hit.getContent());
			}
			productRepository.applyNewerOfferStates(page);
			for (Product product : page) {
				products++;
				List<AggregatedPrice> shown = aliveOffers(product, AggregatedPrices::getOffers, group, aliveSince, now);
				List<AggregatedPrice> ofGroup = new ArrayList<>(shown);
				ofGroup.addAll(aliveOffers(product, AggregatedPrices::getFeedOffers, group, aliveSince, now));
				// By identity: offers are equal on their price only
				Set<AggregatedPrice> stale = Collections.newSetFromMap(new IdentityHashMap<>());
				ofGroup.stream().filter(offer -> offerExpiry.isExpiredBefore(offer, product.getId(), expiredBefore))
						.forEach(stale::add);
				offers += ofGroup.size();
				offersShown += shown.size();
				expired += stale.size();
				expiredShown += shown.stream().filter(stale::contains).count();
				movedShown += shown.stream().filter(offer -> !stale.contains(offer) && expiredByFeed(offer, ofGroup,
						feedKey -> lastValidReads.computeIfAbsent(feedKey, offerExpiry::lastValidRead))).count();
				boolean fresh = stale.size() < ofGroup.size();
				cameBack += fresh && previous.contains(product.getId()) ? 1 : 0;
				if (!stale.isEmpty() && !fresh && expiredNow.size() < MAX_REMEMBERED_PRODUCTS) {
					expiredNow.add(product.getId());
				}
				if (!stale.isEmpty() && mode == Mode.ON) {
					updates.add(expire(product, stale, now + paused));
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
					if (stopping) {
						// Cut by the stop, not by Elasticsearch: a partial sweep recorded would not be done again
						throw (CancellationException) new CancellationException("The api stops").initCause(e);
					}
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
		GroupSweep sweep = new GroupSweep(group, expiredBefore, mode, products, offers, offersShown, expired, expiredShown,
				movedShown, updated, noop, failed, previous.size(), cameBack, System.currentTimeMillis(),
				System.currentTimeMillis() - started - paused);
		measures.put(group, new GroupMeasure(sweep, expiredNow));
		measureFile.write(new MeasureFile(List.copyOf(new TreeMap<>(measures).values())));
		logger.info("Sweep of group {} ({}, offers before {}): {} products, {} offers ({} shown), {} expired ({} shown), "
				+ "{} moved shown, {} updated, {} noop, {} failed, {} of {} previously expired came back in {} ms{}",
				group, mode, expiredBefore, products, offers, offersShown, expired, expiredShown, movedShown, updated, noop,
				failed, cameBack, previous.size(), sweep.durationMs(),
				firstFailure == null ? "" : ", first failure: " + firstFailure);
		return sweep;
	}

	/**
	 * Offers of the group seen within 48 h, whatever their market.
	 *
	 * <p>The {@code expiresAt} of an offer is read only while the feed line registry follows the offer (GOU-5708): its
	 * feed rows are skipped, so the offer is alive past 48 h, and the registry, not its date, tells whether the pass
	 * still gives it ({@link OfferExpiryByFeedRead#isExpiredBefore}). Without the registry, an offer valid by its
	 * {@code expiresAt} alone is left out, as before.</p>
	 */
	private List<AggregatedPrice> aliveOffers(Product product, Function<AggregatedPrices, Set<AggregatedPrice>> offers,
			String group, long aliveSince, long now) {
		return product.getPrice().everyMarket().stream().map(offers).filter(Objects::nonNull).flatMap(Set::stream)
				.filter(offer -> group.equals(FeedKeys.datasourceConfigName(offer.getFeedKey())))
				.filter(offer -> offer.getTimeStamp() != null && (offer.getTimeStamp() >= aliveSince
						|| offerExpiry.follows(offer) && offer.getExpiresAt() > now))
				.toList();
	}

	/**
	 * Whether the rule by feed, before GOU-4952, would have made a shown offer disappear although its group still gives
	 * it: its own feed was read again without it, or it replaced the offer that another feed gave for the same market,
	 * merchant and condition, once a read of that feed had ended without it. Fragments are aggregated in the order they
	 * are read: an offer seen after the end of a read was not there yet when this read was settled.
	 */
	private static boolean expiredByFeed(AggregatedPrice shown, List<AggregatedPrice> ofGroup,
			Function<String, Optional<FeedRead>> lastValidRead) {
		return ofGroup.stream().anyMatch(offer -> {
			boolean replaced = offer != shown && Objects.equals(offer.getDatasourceName(), shown.getDatasourceName())
					&& offer.getProductState() == shown.getProductState() && offer.getMarket() == shown.getMarket();
			return (offer == shown || replaced) && lastValidRead.apply(offer.getFeedKey())
					.filter(read -> offer.getTimeStamp() < read.startedAt())
					.filter(read -> offer == shown || shown.getTimeStamp() > read.endedAt()).isPresent();
		});
	}

	/**
	 * @return the last sweep and the incomplete passes of each group that has one of them, sorted by datasource
	 *         configuration
	 */
	public List<GroupExpiryReport> report() {
		Set<String> groups = new TreeSet<>(measures.keySet());
		groups.addAll(journal.groups());
		return groups.stream().map(group -> {
			GroupMeasure measure = measures.get(group);
			return new GroupExpiryReport(group, journal.incompletePasses(group), measure == null ? null : measure.lastSweep());
		}).filter(report -> report.lastSweep() != null || !report.incompletePasses().isEmpty()).toList();
	}

	/**
	 * Removes the expired offers from the product, recomputes its prices and builds their guarded update, on the
	 * {@code lastChange} read from the index or taken from the queue.
	 */
	private ScriptedUpdate expire(Product product, Set<AggregatedPrice> stale, long now) {
		long readVersion = product.getLastChange();
		// A queued state shares its prices with the product waiting in the queue: change a copy
		product.setPrice(BatchOfferMerger.copyOf(product.getPrice()));
		for (AggregatedPrices prices : product.getPrice().everyMarket()) {
			prices.getOffers().removeIf(stale::contains);
			if (prices.getFeedOffers() != null) {
				prices.getFeedOffers().removeIf(stale::contains);
			}
		}
		priceAggregation.refreshPrices(product, now);
		Map<String, JsonData> params = new LinkedHashMap<>();
		params.put("lastChange", JsonData.of(readVersion));
		params.put("price", JsonData.of(product.getPrice()));
		params.put("offersCount", JsonData.of(product.getOffersCount()));
		return new ScriptedUpdate(String.valueOf(product.getId()), product.getVertical(),
				PriceExpirySweepService.UPDATE_SCRIPT, params);
	}

	/**
	 * Products holding an offer of a feed of the group, configured or not any more, sorted by the stable tie-break of
	 * the repository for {@code search_after}.
	 */
	NativeQuery query(String group, List<Object> after) {
		NativeQueryBuilder builder = new NativeQueryBuilder()
				.withQuery(q -> q.bool(b -> b.filter(
						f -> f.prefix(p -> p.field("price.offerFeedKeys").value(FeedKeys.prefix(group))))))
				.withSourceFilter(ProductRepository.customSourceFilter(PriceExpirySweepService.SOURCE_FIELDS, null))
				.withSort(Sort.by(ProductRepository.stableSortTieBreak()))
				.withPageable(PageRequest.of(0, pageSize));
		if (after != null) {
			builder.withSearchAfter(after);
		}
		return builder.build();
	}

	/**
	 * What is kept of the last sweep of a group.
	 *
	 * @param lastSweep       its counters
	 * @param expiredProducts products it left with expired offers of the group only, at most
	 *                        {@value #MAX_REMEMBERED_PRODUCTS}
	 */
	record GroupMeasure(GroupSweep lastSweep, Set<Long> expiredProducts) {

		GroupMeasure {
			expiredProducts = expiredProducts == null ? Set.of() : expiredProducts;
		}
	}

	/**
	 * Content of the measure file.
	 *
	 * @param groups measure of each group, sorted by datasource configuration
	 */
	record MeasureFile(List<GroupMeasure> groups) {
	}
}
