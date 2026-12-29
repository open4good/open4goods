package org.open4goods.api.services;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.open4goods.model.localization.Market;
import org.open4goods.model.price.MarketPriceFields;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.TwinOffers;
import org.open4goods.model.product.TwinOffers.Difference;
import org.open4goods.model.product.TwinPrices;
import org.open4goods.services.productrepository.services.ProductIndexWriter;
import org.open4goods.services.productrepository.services.ProductIndexWriter.ScriptedUpdate;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
 * Refreshes, between two batches, the offers that the joined pages of a product carry for each other
 * ({@code modelGroup.twins}, ADR 0027 section 3, GOU-5504).
 *
 * <p>For each vertical whose joined view is on, a pass reads the joined pages from the index of the vertical, computes
 * their twins again ({@link TwinOffers}) and writes only the pages that differ, to the global index and to the index of
 * the vertical. One pass covers every writer of prices. Without such a vertical it neither reads nor writes.
 *
 * <p>The script replaces {@code modelGroup.twins} alone and does nothing ({@code noop}) when the page no longer has the
 * GTINs the pass read: the batch grouped it again meanwhile. It is not guarded by {@code lastChange}, which says
 * nothing of the twins. A group of which one page carries another list of GTINs is being written by the batch: it is
 * left for the next pass.
 */
public class TwinOffersSweepService {

	private static final Logger logger = LoggerFactory.getLogger(TwinOffersSweepService.class);

	/** Fields read for each page: its GTIN ({@link Product#gtin()}), the group and the offers of every market. */
	private static final String[] SOURCE_FIELDS = Stream.concat(
			Stream.of("id", "attributes.referentielAttributes.GTIN", "modelGroup"),
			Arrays.stream(Market.values()).map(market -> MarketPriceFields.path(market, MarketPriceFields.OFFERS)))
			.toArray(String[]::new);

	/** Replaces the twins, or removes them without {@code params.twins}, unless the group of the page changed. */
	private static final String UPDATE_SCRIPT = "def g = ctx._source.modelGroup; "
			+ "if (g == null || g.gtins == null || !g.gtins.equals(params.gtins)) { ctx.op = 'noop'; } "
			+ "else if (params.twins == null) { g.remove('twins'); } "
			+ "else { g.twins = params.twins; }";

	/** Conflicts with a concurrent update of the same page are retried, and the guard read again. */
	private static final int RETRY_ON_CONFLICT = 3;

	private static final Duration MAX_OFFER_AGE = Duration.ofMillis(ProductRepository.VALID_UNTIL_DURATION);

	private final ProductRepository productRepository;
	private final ElasticsearchClient client;
	private final String index;
	private final Supplier<List<String>> enabledVerticals;
	private final int pageSize;
	private final int maxWritesPerPass;

	/**
	 * Pages whose last write to the global index failed: written again whatever the difference, since the next pass
	 * reads the index of the vertical, where the write may have succeeded.
	 */
	private final Set<Long> toRepeat = new HashSet<>();

	/**
	 * @param productRepository reads the pages
	 * @param client            writes the updates
	 * @param index             global products index
	 * @param enabledVerticals  ids of the verticals whose joined view is on, read at each pass
	 * @param pageSize          pages read per search and written per bulk, at least 1
	 * @param maxWritesPerPass  pages written at most per pass, at least 1
	 */
	public TwinOffersSweepService(ProductRepository productRepository, ElasticsearchClient client, String index,
			Supplier<List<String>> enabledVerticals, int pageSize, int maxWritesPerPass) {
		if (pageSize < 1 || maxWritesPerPass < 1) {
			throw new IllegalArgumentException("pageSize and maxWritesPerPass must be at least 1");
		}
		this.productRepository = Objects.requireNonNull(productRepository, "productRepository");
		this.client = Objects.requireNonNull(client, "client");
		this.index = Objects.requireNonNull(index, "index");
		this.enabledVerticals = Objects.requireNonNull(enabledVerticals, "enabledVerticals");
		this.pageSize = pageSize;
		this.maxWritesPerPass = maxWritesPerPass;
	}

	/** Counters of a pass. */
	public static final class SweepReport {
		/** Pages read. */
		int read;
		/** Groups of joined pages. */
		int groups;
		/** Groups left for the next pass, the batch being writing them. */
		int skippedGroups;
		/** Head pages without active offer of their own, whose twins have some. */
		int headsWithoutOffer;
		/** Pages to write because an offer came, left or changed. */
		int changed;
		/** Pages to write because a copied date is old, or to repeat a failed write. */
		int renewed;
		/** Pages left for the next pass by the maximum of writes. */
		int postponed;
		/** Pages written. */
		int updated;
		/** Pages left as they were: grouped again since the read, or deleted. */
		int noop;
		/** Pages whose write to the global index failed, repeated at the next pass. */
		int failed;
		/** First error, {@code null} without any. */
		String firstFailure;

		private void fail(int pages, String message) {
			failed += pages;
			firstFailure = firstFailure == null ? message : firstFailure;
		}
	}

	/** Scheduled pass; an error is logged and the next pass runs as planned. */
	@Scheduled(fixedDelayString = "${api.twin-offers-sweep.interval:PT10M}",
			initialDelayString = "${api.twin-offers-sweep.initial-delay:PT5M}")
	public void scheduledSweep() {
		try {
			sweep(System.currentTimeMillis());
		} catch (RuntimeException e) {
			logger.error("Twin offers sweep failed", e);
		}
	}

	/**
	 * Runs one pass. A vertical that cannot be read is logged as an error and does not stop the others.
	 *
	 * @param now current time, epoch millis
	 * @return the counters of the pass, also logged on one line (WARN when a write failed or was postponed); all zero,
	 *         without any log nor request, when no vertical has the joined view
	 */
	public SweepReport sweep(long now) {
		SweepReport report = new SweepReport();
		List<String> verticals = enabledVerticals.get();
		if (verticals.isEmpty()) {
			return report;
		}
		long started = System.currentTimeMillis();
		// The changed pages of every vertical first: a renewal can wait for the next passes
		List<ScriptedUpdate> changed = new ArrayList<>();
		List<ScriptedUpdate> renewed = new ArrayList<>();
		for (String vertical : verticals) {
			try {
				compare(vertical, now, report, changed, renewed);
			} catch (RuntimeException e) {
				logger.error("Twin offers sweep: vertical {} could not be read", vertical, e);
			}
		}
		report.changed = changed.size();
		report.renewed = renewed.size();
		List<ScriptedUpdate> updates = changed;
		updates.addAll(renewed);
		report.postponed = Math.max(0, updates.size() - maxWritesPerPass);
		updates = updates.subList(0, updates.size() - report.postponed);
		for (int from = 0; from < updates.size(); from += pageSize) {
			write(updates.subList(from, Math.min(from + pageSize, updates.size())), report);
		}

		String line = String.format(
				"Twin offers sweep: %d verticals, %d pages read, %d groups (%d being rewritten, skipped), %d heads "
						+ "without own offer, %d changed, %d renewed, %d postponed, %d updated, %d noop, %d failed in %d ms",
				verticals.size(), report.read, report.groups, report.skippedGroups, report.headsWithoutOffer,
				report.changed, report.renewed, report.postponed, report.updated, report.noop, report.failed,
				System.currentTimeMillis() - started);
		if (report.failed > 0) {
			logger.warn("{}, first failure: {}", line, report.firstFailure);
		} else if (report.postponed > 0) {
			logger.warn(line);
		} else {
			logger.info(line);
		}
		return report;
	}

	/** Computes the twins of the joined pages of a vertical and adds an update for each page that differs. */
	private void compare(String vertical, long now, SweepReport report, List<ScriptedUpdate> changed,
			List<ScriptedUpdate> renewed) {
		String verticalIndex = productRepository.verticalSearchIndex(vertical);
		if (verticalIndex == null) {
			// Never a scan of the global index
			logger.warn("Twin offers sweep: vertical {} has no index of its own, skipped", vertical);
			return;
		}
		List<Product> pages = read(vertical, verticalIndex);
		report.read += pages.size();
		Map<String, List<String>> gtinsByPage = new HashMap<>();
		pages.forEach(page -> gtinsByPage.put(page.gtin(), page.getModelGroup().getGtins()));

		for (Map.Entry<List<String>, List<Product>> entry : TwinOffers.groups(pages).entrySet()) {
			List<String> gtins = entry.getKey();
			List<Product> group = entry.getValue();
			report.groups++;
			if (gtins.stream().anyMatch(gtin -> gtinsByPage.containsKey(gtin)
					&& !gtins.equals(gtinsByPage.get(gtin)))) {
				report.skippedGroups++;
				continue;
			}
			for (Product page : group) {
				Map<Market, TwinPrices> twins = TwinOffers.of(page, group, now, MAX_OFFER_AGE);
				if (twins != null && page.getModelGroup().isHead() && !TwinOffers.hasOwnOffer(page, now, MAX_OFFER_AGE)) {
					report.headsWithoutOffer++;
				}
				Difference difference = TwinOffers.difference(page.getModelGroup().getTwins(), twins, now);
				if (difference == Difference.CHANGED) {
					changed.add(update(page, vertical, twins));
				} else if (difference == Difference.RENEWED || toRepeat.contains(page.getId())) {
					renewed.add(update(page, vertical, twins));
				}
			}
		}
	}

	/**
	 * Every page of the vertical whose proof is certain: the joined ones, and those alone in their case.
	 *
	 * @throws IllegalStateException when fewer pages are read than the first search counts (batch writing meanwhile):
	 *                               the offers of a missing page would be removed from its twins. A vertical index has
	 *                               one shard, so a failed shard fails the search itself
	 */
	private List<Product> read(String vertical, String verticalIndex) {
		List<Product> pages = new ArrayList<>();
		List<Object> after = null;
		long expected = 0;
		SearchHits<Product> hits;
		do {
			hits = productRepository.search(query(vertical, after), verticalIndex);
			expected = after == null ? hits.getTotalHits() : expected;
			for (SearchHit<Product> hit : hits.getSearchHits()) {
				pages.add(hit.getContent());
				after = hit.getSortValues();
			}
		} while (hits.getSearchHits().size() == pageSize);
		if (pages.size() < expected) {
			throw new IllegalStateException(pages.size() + " pages read out of " + expected);
		}
		return pages;
	}

	/** No filter on {@code lastChange}: a head whose own offers all expired still answers for its twins. */
	private NativeQuery query(String vertical, List<Object> after) {
		NativeQueryBuilder builder = new NativeQueryBuilder()
				.withQuery(Query.of(q -> q.bool(b -> b
						.filter(f -> f.term(t -> t.field("vertical").value(vertical)))
						.filter(f -> f.term(t -> t.field("modelGroup.confidence").value(Confidence.CERTAIN.name()))))))
				.withSourceFilter(ProductRepository.customSourceFilter(SOURCE_FIELDS,
						new String[] { "modelGroup.evidence" }))
				.withSort(Sort.by(Sort.Order.asc("modelGroup.headId"), ProductRepository.stableSortTieBreak()))
				.withTrackTotalHits(after == null)
				.withPageable(PageRequest.of(0, pageSize));
		if (after != null) {
			builder.withSearchAfter(after);
		}
		return builder.build();
	}

	private static ScriptedUpdate update(Product page, String vertical, Map<Market, TwinPrices> twins) {
		Map<String, JsonData> params = new HashMap<>();
		params.put("gtins", JsonData.of(page.getModelGroup().getGtins()));
		if (twins != null) {
			params.put("twins", JsonData.of(twins));
		}
		return new ScriptedUpdate(String.valueOf(page.getId()), vertical, UPDATE_SCRIPT, params);
	}

	/** Sends one bulk, without refresh, to both indexes ({@link ProductIndexWriter#update}). */
	private void write(List<ScriptedUpdate> updates, SweepReport report) {
		List<BulkResponseItem> response;
		try {
			response = productRepository.getIndexWriter().update(client, index, updates, RETRY_ON_CONFLICT,
					Refresh.False);
		} catch (IOException | ElasticsearchException e) {
			// Elasticsearch unavailable or overloaded (429)
			updates.forEach(update -> toRepeat.add(Long.valueOf(update.id())));
			report.fail(updates.size(), e.getMessage());
			return;
		}
		for (BulkResponseItem item : response) {
			Long id = Long.valueOf(item.id());
			if (item.error() != null && item.status() != 404) {
				toRepeat.add(id);
				report.fail(1, "page " + item.id() + ": " + item.status() + " " + item.error().type() + " "
						+ item.error().reason());
				continue;
			}
			toRepeat.remove(id);
			if (item.error() != null || "noop".equals(item.result())) {
				report.noop++;
			} else {
				report.updated++;
			}
		}
	}
}
