package org.open4goods.api.services;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.open4goods.model.localization.Market;
import org.open4goods.model.price.MarketPriceFields;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.TwinOffers;
import org.open4goods.model.product.TwinOffers.Difference;
import org.open4goods.model.product.TwinPrices;
import org.open4goods.model.product.VariantSummaries;
import org.open4goods.model.product.VariantSummaries.Summary;
import org.open4goods.model.vertical.VerticalConfig;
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
 * nothing of the twins. A group is computed when every page it names was read with the same list of GTINs. If not:
 * <ul>
 * <li>a page carries another list: the batch is writing the group, or a feed has put back the list of before the batch.
 * The group is left as it is, and reported when that lasts for two passes in a row; the next batch repairs it;</li>
 * <li>a page was not read: the batch has not written it yet, or it was deleted or has changed vertical. The group is left
 * as it is, then computed without that page when the next pass misses it too.</li>
 * </ul>
 *
 * <p>On a vertical whose variants are on (ADR 0031, GOU-5760), the same pass also computes the summary of each line and
 * the list of the variants of each model ({@link VariantSummaries}) from the offers it read, and writes the pages that
 * differ with a second script, which does nothing when the batch has linked the page again meanwhile (another model,
 * line, head of line or proof). A page that left the vertical is no longer read, so it leaves the lists of the others at
 * the next pass.</p>
 */
public class TwinOffersSweepService {

	private static final Logger logger = LoggerFactory.getLogger(TwinOffersSweepService.class);

	/** Fields read for each page: GTIN ({@link Product#gtin()}), exclusion, group and offers of every market. */
	private static final String[] SOURCE_FIELDS = Stream.concat(
			Stream.of("id", "excluded", "attributes.referentielAttributes.GTIN", "modelGroup"),
			Arrays.stream(Market.values()).map(market -> MarketPriceFields.path(market, MarketPriceFields.OFFERS)))
			.toArray(String[]::new);

	/** Replaces the twins, or removes them without {@code params.twins}, unless the group of the page changed. */
	private static final String UPDATE_SCRIPT = "def g = ctx._source.modelGroup; "
			+ "if (g == null || g.gtins == null || !g.gtins.equals(params.gtins)) { ctx.op = 'noop'; } "
			+ "else if (params.twins == null) { g.remove('twins'); } "
			+ "else { g.twins = params.twins; }";

	/**
	 * Replaces the summary of the line and the variants, or removes each without its parameter, unless the batch linked
	 * the page again. Painless compares strings and booleans with {@code ==} by value.
	 */
	private static final String VARIANTS_SCRIPT = "def g = ctx._source.modelGroup; "
			+ "if (g == null || g.candidateKey != params.candidateKey || g.lineKey != params.lineKey "
			+ "|| g.lineHead != params.lineHead || g.confidence != params.confidence) { ctx.op = 'noop'; } "
			+ "else { "
			+ "if (params.line == null) { g.remove('line'); } else { g.line = params.line; } "
			+ "if (params.variants == null) { g.remove('variants'); } else { g.variants = params.variants; } }";

	/** Conflicts with a concurrent update of the same page are retried, and the guard read again. */
	private static final int RETRY_ON_CONFLICT = 3;

	private static final Duration MAX_OFFER_AGE = Duration.ofMillis(ProductRepository.VALID_UNTIL_DURATION);

	private final ProductRepository productRepository;
	private final ElasticsearchClient client;
	private final String index;
	private final Supplier<List<String>> enabledVerticals;
	private final Function<String, VerticalConfig> variantVerticals;
	private final int pageSize;
	private final int maxWritesPerPass;

	/**
	 * Pages whose last write to the global index failed: written again whatever the difference, since the next pass
	 * reads the index of the vertical, where the write may have succeeded.
	 */
	private final Set<Long> toRepeat = new HashSet<>();

	/** Same as {@link #toRepeat} for the summaries of the variants. */
	private final Set<Long> variantsToRepeat = new HashSet<>();

	/**
	 * Unfinished groups of the last complete read of each vertical: by their GTINs, those of the pages not read, none
	 * when a page carried another list.
	 */
	private final Map<String, Map<List<String>, List<String>>> unfinishedBefore = new HashMap<>();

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
		this(productRepository, client, index, enabledVerticals, vertical -> null, pageSize, maxWritesPerPass);
	}

	/**
	 * @param productRepository reads the pages
	 * @param client            writes the updates
	 * @param index             global products index
	 * @param enabledVerticals  ids of the verticals whose joined view or variants are on, read at each pass
	 * @param variantVerticals  configuration of a vertical whose variants are on, {@code null} for another
	 * @param pageSize          pages read per search and written per bulk, at least 1
	 * @param maxWritesPerPass  pages written at most per pass, at least 1
	 */
	public TwinOffersSweepService(ProductRepository productRepository, ElasticsearchClient client, String index,
			Supplier<List<String>> enabledVerticals, Function<String, VerticalConfig> variantVerticals, int pageSize,
			int maxWritesPerPass) {
		if (pageSize < 1 || maxWritesPerPass < 1) {
			throw new IllegalArgumentException("pageSize and maxWritesPerPass must be at least 1");
		}
		this.productRepository = Objects.requireNonNull(productRepository, "productRepository");
		this.client = Objects.requireNonNull(client, "client");
		this.index = Objects.requireNonNull(index, "index");
		this.enabledVerticals = Objects.requireNonNull(enabledVerticals, "enabledVerticals");
		this.variantVerticals = Objects.requireNonNull(variantVerticals, "variantVerticals");
		this.pageSize = pageSize;
		this.maxWritesPerPass = maxWritesPerPass;
	}

	/** Counters of a pass. */
	public static final class SweepReport {
		/** Pages read. */
		int read;
		/** Groups of joined pages. */
		int groups;
		/** Groups left as they are: a page they name carries another list of GTINs, or was not read for the first time. */
		int skippedGroups;
		/** Groups among them that the pass before had skipped too, for another list of GTINs. */
		int stuckGroups;
		/** GTIN of a page of such a group, {@code null} without any. */
		String stuckGtin;
		/** Head pages without active offer of their own, whose twins have some. */
		int headsWithoutOffer;
		/** Named pages of the verticals whose variants are on. */
		int variantPages;
		/** Among them, pages whose summary of the line or list of the variants is to write. */
		int variantWrites;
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

	/** Fewer pages read than counted, expected while the batch writes. */
	private static final class IncompleteReadException extends RuntimeException {
		private IncompleteReadException(String message) {
			super(message);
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
	 * Runs one pass. A vertical that cannot be read is logged and does not stop the others: as an error, or as a
	 * warning when the read is only incomplete.
	 *
	 * @param now current time, epoch millis
	 * @return the counters of the pass, also logged on one line (WARN when a write failed or was postponed, or when a
	 *         group is skipped again); all zero, without any log nor request, when no vertical has the joined view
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
			} catch (IncompleteReadException e) {
				logger.warn("Twin offers sweep: vertical {} left for the next pass, {}", vertical, e.getMessage());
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
				"Twin offers sweep: %d verticals, %d pages read, %d groups (%d skipped, %d of them again), "
						+ "%d heads without own offer, %d variant pages (%d to write), %d changed, %d renewed, %d postponed, "
						+ "%d updated, %d noop, %d failed in %d ms",
				verticals.size(), report.read, report.groups, report.skippedGroups, report.stuckGroups,
				report.headsWithoutOffer, report.variantPages, report.variantWrites, report.changed, report.renewed, report.postponed, report.updated, report.noop, report.failed,
				System.currentTimeMillis() - started);
		if (report.failed > 0) {
			logger.warn("{}, first failure: {}", line, report.firstFailure);
		} else if (report.stuckGroups > 0) {
			logger.warn("{}, group skipped again: {}", line, report.stuckGtin);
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
		VerticalConfig variants = variantVerticals.apply(vertical);
		List<Product> pages = read(vertical, verticalIndex, variants);
		report.read += pages.size();
		Map<String, List<String>> gtinsByPage = new HashMap<>();
		pages.forEach(page -> gtinsByPage.put(page.gtin(), page.getModelGroup().getGtins()));

		Map<List<String>, List<String>> before = unfinishedBefore.getOrDefault(vertical, Map.of());
		Map<List<String>, List<String>> unfinished = new HashMap<>();
		for (Map.Entry<List<String>, List<Product>> entry : TwinOffers.groups(pages).entrySet()) {
			List<String> gtins = entry.getKey();
			List<Product> group = entry.getValue();
			report.groups++;
			List<String> missing = gtins.stream().filter(gtin -> !gtinsByPage.containsKey(gtin)).toList();
			boolean conflict = gtins.stream()
					.anyMatch(gtin -> gtinsByPage.containsKey(gtin) && !gtins.equals(gtinsByPage.get(gtin)));
			if (conflict || !missing.isEmpty()) {
				List<String> state = conflict ? List.of() : missing;
				boolean again = state.equals(before.get(gtins));
				unfinished.put(gtins, state);
				if (conflict && again) {
					report.stuckGroups++;
					report.stuckGtin = report.stuckGtin == null ? group.getFirst().gtin() : report.stuckGtin;
				}
				if (conflict || !again) {
					report.skippedGroups++;
					continue;
				}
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
		unfinishedBefore.put(vertical, unfinished);
		if (variants != null) {
			compareVariants(pages, variants, now, report, changed, renewed);
		}
	}

	/** Computes the summaries of the named pages of a vertical and adds an update for each page that differs. */
	private void compareVariants(List<Product> pages, VerticalConfig vertical, long now, SweepReport report,
			List<ScriptedUpdate> changed, List<ScriptedUpdate> renewed) {
		Map<Product, Summary> summaries = VariantSummaries.compute(pages, vertical, now, MAX_OFFER_AGE);
		report.variantPages += summaries.size();
		summaries.forEach((page, summary) -> {
			Difference difference = VariantSummaries.difference(Summary.of(page.getModelGroup()), summary, now);
			if (difference == Difference.CHANGED) {
				changed.add(variantsUpdate(page, vertical.getId(), summary));
				report.variantWrites++;
			} else if (difference == Difference.RENEWED || variantsToRepeat.contains(page.getId())) {
				renewed.add(variantsUpdate(page, vertical.getId(), summary));
				report.variantWrites++;
			}
		});
	}

	/**
	 * Every page of the vertical whose proof is certain: the joined ones, and those alone in their case.
	 *
	 * @throws IncompleteReadException when fewer distinct pages are read than the first search counts (batch writing meanwhile):
	 *                               the offers of a missing page would be removed from its twins. A vertical index has
	 *                               one shard, so a failed shard fails the search itself
	 */
	private List<Product> read(String vertical, String verticalIndex, VerticalConfig variants) {
		// By id: a page that moves in the sort order between two searches can be read twice, and hide a missing one
		Map<Long, Product> pages = new LinkedHashMap<>();
		List<Object> after = null;
		long expected = 0;
		SearchHits<Product> hits;
		do {
			hits = productRepository.search(query(vertical, variants, after), verticalIndex);
			expected = after == null ? hits.getTotalHits() : expected;
			for (SearchHit<Product> hit : hits.getSearchHits()) {
				pages.put(hit.getContent().getId(), hit.getContent());
				after = hit.getSortValues();
			}
		} while (hits.getSearchHits().size() == pageSize);
		if (pages.size() < expected) {
			throw new IncompleteReadException(pages.size() + " pages read out of " + expected);
		}
		return new ArrayList<>(pages.values());
	}

	/**
	 * No filter on {@code lastChange}: a head whose own offers all expired still answers for its twins. With the
	 * variants, every named page too, with its slugs and axes.
	 */
	private NativeQuery query(String vertical, VerticalConfig variants, List<Object> after) {
		Query certain = Query.of(f -> f.term(t -> t.field("modelGroup.confidence").value(Confidence.CERTAIN.name())));
		Query pages = variants == null ? certain
				: Query.of(q -> q.bool(b -> b.should(certain)
						.should(s -> s.exists(e -> e.field("modelGroup.lineKey"))).minimumShouldMatch("1")));
		String[] fields = variants == null ? SOURCE_FIELDS
				: Stream.concat(Arrays.stream(SOURCE_FIELDS), VariantSummaries.sourceFields(variants).stream())
						.distinct().toArray(String[]::new);
		NativeQueryBuilder builder = new NativeQueryBuilder()
				.withQuery(Query.of(q -> q.bool(b -> b
						.filter(f -> f.term(t -> t.field("vertical").value(vertical)))
						.filter(pages))))
				.withSourceFilter(ProductRepository.customSourceFilter(fields,
						new String[] { "modelGroup.evidence", "modelGroup.twinAttributes" }))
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

	private static ScriptedUpdate variantsUpdate(Product page, String vertical, Summary summary) {
		Map<String, JsonData> params = new HashMap<>();
		params.put("candidateKey", JsonData.of(page.getModelGroup().getCandidateKey()));
		params.put("lineKey", JsonData.of(page.getModelGroup().getLineKey()));
		// A missing parameter reads null in the script, as a missing field of the page
		if (page.getModelGroup().getLineHead() != null) {
			params.put("lineHead", JsonData.of(page.getModelGroup().getLineHead()));
		}
		if (page.getModelGroup().getConfidence() != null) {
			params.put("confidence", JsonData.of(page.getModelGroup().getConfidence().name()));
		}
		if (summary.line() != null) {
			params.put("line", JsonData.of(summary.line()));
		}
		if (summary.variants() != null) {
			params.put("variants", JsonData.of(summary.variants()));
		}
		return new ScriptedUpdate(String.valueOf(page.getId()), vertical, VARIANTS_SCRIPT, params);
	}

	/** Sends one bulk, without refresh, to both indexes ({@link ProductIndexWriter#update}). */
	private void write(List<ScriptedUpdate> updates, SweepReport report) {
		List<BulkResponseItem> response;
		try {
			response = productRepository.getIndexWriter().update(client, index, updates, RETRY_ON_CONFLICT,
					Refresh.False);
		} catch (IOException | ElasticsearchException e) {
			// Elasticsearch unavailable or overloaded (429)
			updates.forEach(update -> repeat(update).add(Long.valueOf(update.id())));
			report.fail(updates.size(), e.getMessage());
			return;
		}
		for (int i = 0; i < response.size(); i++) {
			BulkResponseItem item = response.get(i);
			Long id = Long.valueOf(item.id());
			Set<Long> toRepeat = repeat(updates.get(i));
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

	/** Pages whose write of this script must be repeated. */
	private Set<Long> repeat(ScriptedUpdate update) {
		return VARIANTS_SCRIPT.equals(update.script()) ? variantsToRepeat : toRepeat;
	}
}
