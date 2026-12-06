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
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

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
 * the reviewed brands and their synonyms, with no fuzzy matching. Other recalls are
 * ignored and only counted in the logs.
 *
 * <p>Each source is loaded lazily on the first {@link #recallsForBrand(String)} call,
 * through {@link RemoteFileCachingService}, then reloaded at most once per
 * {@code refreshInDays}. RappelConso is loaded by the calling thread. Safety Gate, whose
 * first load downloads one file per week, is loaded on a background thread: its alerts
 * appear once that load is over. A failing source keeps its last loaded recalls (none
 * if never loaded), logs a warning and never throws to the caller; it is retried after
 * {@link #RETRY_AFTER_FAILURE}.
 */
public class BrandRecallService {

    private static final Logger LOGGER = LoggerFactory.getLogger(BrandRecallService.class);

    /** Delay before a failed load is attempted again. */
    static final Duration RETRY_AFTER_FAILURE = Duration.ofHours(1);

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");

    private static final Executor CALLING_THREAD = Runnable::run;
    private static final Executor BACKGROUND = task -> Thread.ofVirtual().name("safety-gate-recalls").start(task);

    private final BrandService brandService;
    private final Supplier<Instant> clock;
    private final List<Feed> feeds;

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
     * @param executor runs the loads
     */
    record RecallFeed(String name, RecallReader reader, Duration refreshInterval, Executor executor) {
    }

    public BrandRecallService(RemoteFileCachingService remoteFileCachingService,
            SerialisationService serialisationService, BrandService brandService,
            BrandServiceProperties.Recalls properties) {
        this(brandService, Instant::now, List.of(
                new RecallFeed("RappelConso",
                        rappelConso(() -> remoteFileCachingService.getResource(properties.getRappelConsoUrl(),
                                properties.getRefreshInDays(), "RappelConso"), serialisationService),
                        Duration.ofDays(properties.getRefreshInDays()), CALLING_THREAD),
                new RecallFeed("Safety Gate",
                        new SafetyGateRecalls(remoteFileCachingService::getResource,
                                properties.getSafetyGateReportsUrl(), properties.getSafetyGateWeeks(),
                                properties.getRefreshInDays()),
                        Duration.ofDays(properties.getRefreshInDays()), BACKGROUND)));
    }

    BrandRecallService(BrandService brandService, Supplier<Instant> clock, List<RecallFeed> feeds) {
        this.brandService = brandService;
        this.clock = clock;
        this.feeds = feeds.stream().map(Feed::new).toList();
    }

    /**
     * Lists the recalls attached to a brand of the referential.
     *
     * @param brand canonical name of the brand (the one behind {@code GET /brands/{slug}});
     *        a synonym or a non-normalized spelling is accepted
     * @return the brand's recalls of all sources, most recent first; empty when the brand
     *         is unknown or no source has been loaded yet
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
     * Loaded recalls of one source and the schedule of its next load.
     */
    private final class Feed {

        private final RecallFeed config;
        private volatile Map<String, List<ProductRecall>> recallsByBrand = Map.of();
        private Instant nextLoadAt;
        private boolean loading;

        private Feed(RecallFeed config) {
            this.config = config;
        }

        private synchronized void refreshIfDue() {
            Instant now = clock.get();
            if (loading || nextLoadAt != null && now.isBefore(nextLoadAt)) {
                return;
            }
            loading = true;
            try {
                config.executor().execute(() -> reload(now));
            } catch (RuntimeException e) {
                failed(now, e);
            }
        }

        private void reload(Instant startedAt) {
            try {
                Map<String, List<ProductRecall>> loaded = load();
                synchronized (this) {
                    recallsByBrand = loaded;
                    nextLoadAt = startedAt.plus(config.refreshInterval());
                    loading = false;
                }
            } catch (Exception e) {
                failed(startedAt, e);
            } catch (Error e) {
                failed(startedAt, e);
                throw e;
            }
        }

        private synchronized void failed(Instant startedAt, Throwable e) {
            nextLoadAt = startedAt.plus(RETRY_AFTER_FAILURE);
            loading = false;
            LOGGER.warn("{} recalls cannot be loaded, keeping the {} brands already loaded: {}", config.name(),
                    recallsByBrand.size(), e.toString());
        }

        private Map<String, List<ProductRecall>> load() throws Exception {
            List<SourcedRecall> rows = config.reader().read();
            Map<String, List<ProductRecall>> byBrand = new HashMap<>();
            int incomplete = 0;
            int unattached = 0;
            for (SourcedRecall row : rows) {
                if (row.recall() == null) {
                    incomplete++;
                    continue;
                }
                Optional<String> canonical = brandService.reviewedCanonicalName(row.brand());
                if (canonical.isEmpty()) {
                    unattached++;
                    continue;
                }
                byBrand.computeIfAbsent(canonical.get(), ignored -> new ArrayList<>()).add(row.recall());
            }

            byBrand.replaceAll((brand, recalls) -> List.copyOf(recalls));
            LOGGER.info("Loaded {} {} recalls: {} attached to {} brands, {} not attached, {} incomplete",
                    rows.size(), config.name(), rows.size() - unattached - incomplete, byBrand.size(), unattached,
                    incomplete);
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
