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
 * Product recalls of the referential brands, from the RappelConso open dataset
 * ({@code rappelconso-v2-gtin-espaces} on data.economie.gouv.fr, Licence Ouverte 2.0,
 * Etalab). Recalls are listed dated and sourced, never scored.
 *
 * <p>The raw brand of a recall is attached through
 * {@link BrandService#reviewedCanonicalName(String)}: normalized, then looked up among
 * the reviewed brands and their synonyms, with no fuzzy matching. Other recalls are
 * ignored and only counted in the logs.
 *
 * <p>The dataset is loaded lazily on the first {@link #recallsForBrand(String)} call,
 * through {@link RemoteFileCachingService}, then reloaded at most once per
 * {@code refreshInDays}. A failing source keeps the last loaded recalls (an empty list
 * if none), logs a warning and never throws to the caller; it is retried after
 * {@link #RETRY_AFTER_FAILURE}.
 */
public class BrandRecallService {

    private static final Logger LOGGER = LoggerFactory.getLogger(BrandRecallService.class);

    /** Delay before a failed load is attempted again. */
    static final Duration RETRY_AFTER_FAILURE = Duration.ofHours(1);

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");

    private final BrandService brandService;
    private final SerialisationService serialisationService;
    private final RecallFileLoader loader;
    private final Duration refreshInterval;
    private final Supplier<Instant> clock;

    private volatile Map<String, List<ProductRecall>> recallsByBrand = Map.of();
    private Instant nextLoadAt;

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

    public BrandRecallService(RemoteFileCachingService remoteFileCachingService,
            SerialisationService serialisationService, BrandService brandService,
            BrandServiceProperties.Recalls properties) {
        this(brandService, serialisationService,
                () -> remoteFileCachingService.getResource(properties.getRappelConsoUrl(),
                        properties.getRefreshInDays(), "RappelConso"),
                Duration.ofDays(properties.getRefreshInDays()), Instant::now);
    }

    BrandRecallService(BrandService brandService, SerialisationService serialisationService,
            RecallFileLoader loader, Duration refreshInterval, Supplier<Instant> clock) {
        this.brandService = brandService;
        this.serialisationService = serialisationService;
        this.loader = loader;
        this.refreshInterval = refreshInterval;
        this.clock = clock;
    }

    /**
     * Lists the recalls attached to a brand of the referential.
     *
     * @param brand canonical name of the brand (the one behind {@code GET /brands/{slug}});
     *        a synonym or a non-normalized spelling is accepted
     * @return the brand's recalls, most recent first; empty when the brand is unknown or
     *         the source has never been loaded
     */
    public List<ProductRecall> recallsForBrand(String brand) {
        Optional<String> canonical = brandService.reviewedCanonicalName(brand);
        if (canonical.isEmpty()) {
            return List.of();
        }
        refreshIfDue();
        return recallsByBrand.getOrDefault(canonical.get(), List.of());
    }

    private synchronized void refreshIfDue() {
        Instant now = clock.get();
        if (nextLoadAt != null && now.isBefore(nextLoadAt)) {
            return;
        }
        try {
            recallsByBrand = load();
            nextLoadAt = now.plus(refreshInterval);
        } catch (Exception e) {
            nextLoadAt = now.plus(RETRY_AFTER_FAILURE);
            LOGGER.warn("RappelConso recalls cannot be loaded, keeping the {} brands already loaded: {}",
                    recallsByBrand.size(), e.toString());
        }
    }

    private Map<String, List<ProductRecall>> load() throws Exception {
        File file = loader.load();
        if (file == null || !file.isFile()) {
            throw new FileNotFoundException("no cached copy of the RappelConso dataset");
        }
        Instant retrievedAt = Instant.ofEpochMilli(file.lastModified());
        List<RappelConsoRow> rows = serialisationService.jsonMapper().readValue(Files.readString(file.toPath()),
                new TypeReference<List<RappelConsoRow>>() {
                });

        Map<String, List<ProductRecall>> byBrand = new HashMap<>();
        int incomplete = 0;
        int unattached = 0;
        for (RappelConsoRow row : rows) {
            ProductRecall recall = row.toRecall(retrievedAt);
            if (recall == null) {
                incomplete++;
                continue;
            }
            Optional<String> canonical = brandService.reviewedCanonicalName(row.brand());
            if (canonical.isEmpty()) {
                unattached++;
                continue;
            }
            byBrand.computeIfAbsent(canonical.get(), ignored -> new ArrayList<>()).add(recall);
        }

        Map<String, List<ProductRecall>> sorted = new HashMap<>();
        byBrand.forEach((brand, recalls) -> sorted.put(brand, recalls.stream()
                .sorted(Comparator.comparing(ProductRecall::date).reversed()
                        .thenComparing(ProductRecall::reference))
                .toList()));
        LOGGER.info("Loaded {} RappelConso recalls: {} attached to {} brands, {} not attached, {} incomplete",
                rows.size(), rows.size() - unattached - incomplete, sorted.size(), unattached, incomplete);
        return Map.copyOf(sorted);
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
