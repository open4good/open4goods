package org.open4goods.brand.service;

import java.io.File;
import java.io.FileNotFoundException;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.brand.config.BrandServiceProperties;
import org.open4goods.brand.model.ProductRecall;
import org.open4goods.brand.model.RecallSource;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import tools.jackson.core.type.TypeReference;

/**
 * Product recalls of the referential brands, from two open sources, listed dated and
 * sourced, never scored:
 * <ul>
 * <li>RappelConso ({@code rappelconso-v2-gtin-espaces} on data.economie.gouv.fr,
 * Licence Ouverte 2.0, Etalab);</li>
 * <li>Safety Gate, the EU rapid alert system for dangerous non-food products (French XML
 * weekly reports of the European Commission, CC0 1.0, {@code rapex-rapid-alert-system-non-food}
 * on data.europa.eu).</li>
 * </ul>
 * A product present in both sources is listed twice, once per source.
 *
 * <p>The raw brand of a recall is attached through
 * {@link BrandService#reviewedCanonicalName(String)}: normalized, then looked up among
 * the reviewed brands and their synonyms, with no fuzzy matching. A recall whose category is
 * one of the configured {@code excludedCategories} (toys, childcare: no vertical covers them,
 * and an exact brand there is mostly a namesake, such as toys branded {@code LG}) is not
 * attached either. Other recalls are ignored and only counted in the logs.
 *
 * <p>Each source is loaded by {@link #preload()}, or else on the first {@link #recallsForBrand(String)}
 * call, through {@link RemoteFileCachingService}, then reloaded at most once per
 * {@code refreshInDays}. Loads run on a bounded pool of daemon threads named
 * {@code brand-recalls-<n>}, never in the calling thread: a call never waits for a load and
 * gets the last loaded recalls of each source (none before its first load). A source has at
 * most one load in flight, however many calls arrive meanwhile. A failing source keeps its
 * last loaded recalls, logs a warning and never throws to the caller; it is retried after
 * {@link #RETRY_AFTER_FAILURE}. {@link #close()} stops the pool, interrupting a running load.
 */
public class BrandRecallService implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger(BrandRecallService.class);

    /** Delay before a failed load is attempted again. */
    static final Duration RETRY_AFTER_FAILURE = Duration.ofHours(1);

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");

    /** Number of sources, hence of loads that can run at the same time. */
    private static final int SOURCES = 2;

    private final BrandService brandService;
    private final Supplier<Instant> clock;
    /** Excluded recall categories, as {@link #categoryKey(String)} keys. */
    private final Set<String> excludedCategories;
    private final List<Feed> feeds;
    /** Pool owned by this service and stopped by {@link #close()}, or {@code null}. */
    private final ExecutorService loader;

    /**
     * Source file of the recalls, already cached locally.
     */
    @FunctionalInterface
    public interface RecallFileLoader {

        /**
         * @return the cached source file; its last modification date is the retrieval date
         * @throws Exception when the source cannot be read
         */
        File load() throws Exception;
    }

    /**
     * Reads all the recalls of a source.
     */
    @FunctionalInterface
    interface RecallReader {

        /**
         * @return the recalls with their raw brand
         * @throws Exception when the source cannot be read; the last recalls are then kept
         */
        List<SourcedRecall> read() throws Exception;
    }

    /**
     * A recall with the brand written by its source.
     *
     * @param brand raw brand, possibly blank
     * @param recall the recall, or {@code null} when the source row is incomplete
     */
    record SourcedRecall(String brand, ProductRecall recall) {
    }

    /**
     * A source of recalls and how it is loaded.
     *
     * @param name source name, for the logs
     * @param reader reads the source
     * @param refreshInterval minimum delay between two successful loads
     * @param executor runs the loads; {@code Runnable::run} loads in the calling thread
     */
    record RecallFeed(String name, RecallReader reader, Duration refreshInterval, Executor executor) {
    }

    public BrandRecallService(RemoteFileCachingService remoteFileCachingService,
            SerialisationService serialisationService, BrandService brandService,
            BrandServiceProperties.Recalls properties) {
        this(remoteFileCachingService, serialisationService, brandService, properties, newLoader());
    }

    /**
     * @param loader runs the loads of both sources; stopped by {@link #close()}
     */
    BrandRecallService(RemoteFileCachingService remoteFileCachingService, SerialisationService serialisationService,
            BrandService brandService, BrandServiceProperties.Recalls properties, ExecutorService loader) {
        this(brandService, Instant::now, properties.getExcludedCategories(), List.of(
                new RecallFeed("RappelConso",
                        rappelConso(() -> remoteFileCachingService.getResource(properties.getRappelConsoUrl(),
                                properties.getRefreshInDays(), "RappelConso"), serialisationService),
                        Duration.ofDays(properties.getRefreshInDays()), loader),
                new RecallFeed("Safety Gate",
                        new SafetyGateRecalls(remoteFileCachingService::getResource,
                                properties.getSafetyGateReportsUrl(), properties.getSafetyGateWeeks(),
                                properties.getRefreshInDays()),
                        Duration.ofDays(properties.getRefreshInDays()), loader)),
                loader);
    }

    /**
     * Excludes the default categories of {@link BrandServiceProperties.Recalls#getExcludedCategories()}.
     */
    BrandRecallService(BrandService brandService, Supplier<Instant> clock, List<RecallFeed> feeds) {
        this(brandService, clock, new BrandServiceProperties().getRecalls().getExcludedCategories(), feeds);
    }

    BrandRecallService(BrandService brandService, Supplier<Instant> clock, Collection<String> excludedCategories,
            List<RecallFeed> feeds) {
        this(brandService, clock, excludedCategories, feeds, null);
    }

    private BrandRecallService(BrandService brandService, Supplier<Instant> clock,
            Collection<String> excludedCategories, List<RecallFeed> feeds, ExecutorService loader) {
        this.brandService = brandService;
        this.clock = clock;
        this.excludedCategories = excludedCategories == null ? Set.of()
                : excludedCategories.stream().map(BrandRecallService::categoryKey).filter(StringUtils::isNotEmpty)
                        .collect(Collectors.toUnmodifiableSet());
        this.feeds = feeds.stream().map(Feed::new).toList();
        this.loader = loader;
    }

    /**
     * @return the key a recall category is compared on: lower case, without accents, spaces normalized; empty for
     *         a blank category
     */
    static String categoryKey(String category) {
        if (category == null) {
            return "";
        }
        return StringUtils.stripAccents(StringUtils.normalizeSpace(category)).toLowerCase(Locale.ROOT);
    }

    private boolean isExcluded(ProductRecall recall) {
        return excludedCategories.contains(categoryKey(recall.productCategory()));
    }

    /**
     * Pool of the loads: one daemon thread per source at most, released after a minute idle. A source never has more
     * than one load submitted, so the queue never fills; a rejected load is handled as a failed one.
     */
    static ExecutorService newLoader() {
        AtomicInteger threads = new AtomicInteger();
        ThreadPoolExecutor pool = new ThreadPoolExecutor(SOURCES, SOURCES, 1, TimeUnit.MINUTES,
                new ArrayBlockingQueue<>(SOURCES), task -> {
                    Thread thread = new Thread(task, "brand-recalls-" + threads.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                });
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    /**
     * Stops the loads (Spring calls it when the context closes): a running load is interrupted and no new load
     * starts; calls keep being answered with the last loaded recalls.
     */
    @Override
    public void close() {
        if (loader != null) {
            loader.shutdownNow();
        }
    }

    /**
     * Starts the loads that are due, all of them at startup, without waiting for a {@link #recallsForBrand(String)}
     * call. Returns at once and never throws because of a source: same threads, single load in flight and retry as
     * the loads started by a call.
     */
    public void preload() {
        feeds.forEach(Feed::refreshIfDue);
    }

    /**
     * Lists the recalls attached to a brand of the referential.
     *
     * @param brand canonical name of the brand (the one behind {@code GET /brands/{slug}});
     *        a synonym or a non-normalized spelling is accepted
     * @return the brand's recalls of all sources, most recent first; empty when the brand
     *         is unknown or no source has been loaded yet; never waits for a load
     */
    public List<ProductRecall> recallsForBrand(String brand) {
        Optional<String> canonical = brandService.reviewedCanonicalName(brand);
        if (canonical.isEmpty()) {
            return List.of();
        }
        List<ProductRecall> recalls = new ArrayList<>();
        for (Feed feed : feeds) {
            feed.refreshIfDue();
            recalls.addAll(feed.recallsByBrand.getOrDefault(canonical.get(), List.of()));
        }
        recalls.sort(Comparator.comparing(ProductRecall::date).reversed()
                .thenComparing(recall -> recall.source().name())
                .thenComparing(ProductRecall::reference));
        return List.copyOf(recalls);
    }

    /**
     * Loaded recalls of one source and the schedule of its next load. Lock-free: readers only read
     * {@link #recallsByBrand}, replaced as a whole by a load; {@link #loading} lets one caller submit the load.
     */
    private final class Feed {

        private final RecallFeed config;
        /** Last loaded recalls by canonical brand, published by a single write. */
        private volatile Map<String, List<ProductRecall>> recallsByBrand = Map.of();
        /** Earliest start of the next load; {@code null} before the first one. */
        private volatile Instant nextLoadAt;
        /** Set from the submission of a load until its end: at most one load in flight. */
        private final AtomicBoolean loading = new AtomicBoolean();

        private Feed(RecallFeed config) {
            this.config = config;
        }

        private void refreshIfDue() {
            Instant now = clock.get();
            if (!isDue(now) || !loading.compareAndSet(false, true)) {
                return;
            }
            // A load may have ended between the check and the claim: its schedule is visible now
            if (!isDue(now)) {
                loading.set(false);
                return;
            }
            try {
                config.executor().execute(() -> reload(now));
            } catch (RuntimeException e) {
                failed(now, e);
            }
        }

        private boolean isDue(Instant now) {
            Instant next = nextLoadAt;
            return next == null || !now.isBefore(next);
        }

        private void reload(Instant startedAt) {
            try {
                recallsByBrand = load();
                nextLoadAt = startedAt.plus(config.refreshInterval());
                // Released last, so that the next claimer sees the recalls and the schedule
                loading.set(false);
            } catch (Exception e) {
                failed(startedAt, e);
            } catch (Error e) {
                failed(startedAt, e);
                throw e;
            }
        }

        private void failed(Instant startedAt, Throwable e) {
            nextLoadAt = startedAt.plus(RETRY_AFTER_FAILURE);
            loading.set(false);
            LOGGER.warn("{} recalls cannot be loaded, keeping the {} brands already loaded: {}", config.name(),
                    recallsByBrand.size(), e.toString());
        }

        private Map<String, List<ProductRecall>> load() throws Exception {
            List<SourcedRecall> rows = config.reader().read();
            Map<String, List<ProductRecall>> byBrand = new HashMap<>();
            int incomplete = 0;
            int unattached = 0;
            int excluded = 0;
            int inExcludedCategory = 0;
            for (SourcedRecall row : rows) {
                if (row.recall() == null) {
                    incomplete++;
                    continue;
                }
                boolean excludedCategory = isExcluded(row.recall());
                if (excludedCategory) {
                    inExcludedCategory++;
                }
                Optional<String> canonical = brandService.reviewedCanonicalName(row.brand());
                if (canonical.isEmpty()) {
                    unattached++;
                    continue;
                }
                // Counted apart from "not attached": that count stays the one of the brand lookup alone
                if (excludedCategory) {
                    excluded++;
                    LOGGER.debug("{} recall {} of brand {} not attached, excluded category: {}", config.name(),
                            row.recall().reference(), canonical.get(), row.recall().productCategory());
                    continue;
                }
                byBrand.computeIfAbsent(canonical.get(), ignored -> new ArrayList<>()).add(row.recall());
            }

            byBrand.replaceAll((brand, recalls) -> List.copyOf(recalls));
            LOGGER.info("Loaded {} {} recalls: {} attached to {} brands, {} not attached, {} incomplete, "
                    + "{} excluded by category", rows.size(), config.name(),
                    rows.size() - unattached - incomplete - excluded, byBrand.size(), unattached, incomplete,
                    excluded);
            // Toys are about a fifth of each source: none read means a category was likely renamed at the source
            if (!excludedCategories.isEmpty() && rows.size() > incomplete && inExcludedCategory == 0) {
                LOGGER.warn("None of the {} {} recalls read is in an excluded category {}: check that the source has "
                        + "not renamed them", rows.size() - incomplete, config.name(), excludedCategories);
            }
            return Map.copyOf(byBrand);
        }
    }

    /**
     * Reads the RappelConso JSON export.
     */
    static RecallReader rappelConso(RecallFileLoader loader, SerialisationService serialisationService) {
        return () -> {
            File file = loader.load();
            if (file == null || !file.isFile()) {
                throw new FileNotFoundException("no cached copy of the RappelConso dataset");
            }
            Instant retrievedAt = Instant.ofEpochMilli(file.lastModified());
            List<RappelConsoRow> rows = serialisationService.jsonMapper().readValue(Files.readString(file.toPath()),
                    new TypeReference<List<RappelConsoRow>>() {
                    });
            return rows.stream().map(row -> new SourcedRecall(row.brand(), row.toRecall(retrievedAt))).toList();
        };
    }

    /**
     * One row of the RappelConso JSON export, limited to the fields used.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record RappelConsoRow(
            @JsonProperty("numero_fiche") String reference,
            @JsonProperty("date_publication") String publishedAt,
            @JsonProperty("marque_produit") String brand,
            @JsonProperty("libelle") String label,
            @JsonProperty("categorie_produit") String category,
            @JsonProperty("risques_encourus") String risk,
            @JsonProperty("lien_vers_la_fiche_rappel") String url) {

        /**
         * @return the recall, or {@code null} when its reference, date, label or link is missing
         */
        ProductRecall toRecall(Instant retrievedAt) {
            if (StringUtils.isAnyBlank(reference, publishedAt, label, url)) {
                return null;
            }
            LocalDate date;
            try {
                date = OffsetDateTime.parse(publishedAt).atZoneSameInstant(PARIS).toLocalDate();
            } catch (RuntimeException e) {
                return null;
            }
            return new ProductRecall(RecallSource.RAPPELCONSO, reference, date, label,
                    StringUtils.trimToNull(category), StringUtils.trimToNull(risk), url, retrievedAt);
        }
    }
}
