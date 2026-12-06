package org.open4goods.brand.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.brand.config.BrandServiceProperties;
import org.open4goods.brand.model.ProductRecall;
import org.open4goods.brand.model.RecallSource;
import org.open4goods.services.remotefilecaching.config.RemoteFileCachingProperties;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;

/**
 * Recalls read from {@code recalls/rappelconso-2026-12-06.json}: rows of the RappelConso
 * JSON export (non-food, fields of the default URL) downloaded on 2026-12-06.
 */
class BrandRecallServiceTest {

    private static final String UNREACHABLE_URL = "http://127.0.0.1:9/rappelconso.json";

    private final SerialisationService serialisationService = new SerialisationService();

    @TempDir
    Path tmp;

    private BrandService brandService;
    private File extract;

    @BeforeEach
    void setUp() throws Exception {
        brandService = new BrandService(mock(RemoteFileCachingService.class), serialisationService,
                BrandRecallServiceTest::referential, id -> "{}");
        extract = tmp.resolve("rappelconso.json").toFile();
        Files.copy(getClass().getResourceAsStream("/recalls/rappelconso-2026-12-06.json"), extract.toPath());
    }

    @Test
    void attachesRecallsOfAReferentialBrandMostRecentFirst() {
        BrandRecallService service = service(() -> extract, Instant::now);

        assertThat(service.recallsForBrand("PHILIPS"))
                .extracting(ProductRecall::reference, ProductRecall::date)
                .containsExactly(
                        tuple("2024-11-0167", LocalDate.of(2024, 12, 24)),
                        tuple("2024-10-0019", LocalDate.of(2024, 10, 3)));

        ProductRecall latest = service.recallsForBrand("Philips").getFirst();
        assertThat(latest.source()).isEqualTo(RecallSource.RAPPELCONSO);
        assertThat(latest.productLabel()).isEqualTo("perfect care centrale vapeur");
        assertThat(latest.productCategory()).isEqualTo("appareils électriques, outils");
        assertThat(latest.risk()).isEqualTo("blessures");
        assertThat(latest.url()).isEqualTo("https://rappel.conso.gouv.fr/fiche-rappel/16603/interne");
        assertThat(latest.retrievedAt()).isEqualTo(Instant.ofEpochMilli(extract.lastModified()));
    }

    @Test
    void ignoresRecallsWhoseBrandIsNotInTheReferential() {
        BrandRecallService service = service(() -> extract, Instant::now);

        // "electrolux" is a synonym of the referential brand AEG ELECTROLUX
        assertThat(service.recallsForBrand("AEG ELECTROLUX")).extracting(ProductRecall::reference)
                .containsExactly("2022-01-0228");
        // "lg imports" and "philips avent" are other brands: no fuzzy matching
        assertThat(service.recallsForBrand("LG")).isEmpty();
        assertThat(service.recallsForBrand("PHILIPS")).extracting(ProductRecall::reference)
                .doesNotContain("2023-07-0035");
        assertThat(service.recallsForBrand("IKEA")).isEmpty();
        // External brands never feed the referential suggestions
        assertThat(brandService.getMissCounter()).isEmpty();
    }

    @Test
    void unreachableSourceWithoutCachedCopyGivesAnEmptyList() {
        BrandRecallService service = new BrandRecallService(cachingService(), serialisationService, brandService,
                recallProperties(UNREACHABLE_URL));

        assertThat(service.recallsForBrand("PHILIPS")).isEmpty();
    }

    @Test
    void unreachableSourceKeepsTheCachedCopy() throws Exception {
        RemoteFileCachingService cachingService = cachingService();
        File cached = RemoteFileCachingService.resolveCacheFile(tmp.resolve("cache").toString(), UNREACHABLE_URL);
        Files.copy(extract.toPath(), cached.toPath());
        cached.setLastModified(System.currentTimeMillis() - Duration.ofDays(3).toMillis());
        BrandRecallService service = new BrandRecallService(cachingService, serialisationService, brandService,
                recallProperties(UNREACHABLE_URL));

        assertThat(service.recallsForBrand("PHILIPS")).hasSize(2);
    }

    @Test
    void failedReloadKeepsTheLastRecallsAndRetriesLater() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-06T10:00:00Z"));
        AtomicInteger loads = new AtomicInteger();
        BrandRecallService service = service(() -> {
            if (loads.incrementAndGet() > 1) {
                throw new IllegalStateException("source down");
            }
            return extract;
        }, now::get);
        assertThat(service.recallsForBrand("PHILIPS")).hasSize(2);

        now.set(now.get().plus(Duration.ofHours(23)));
        assertThat(service.recallsForBrand("PHILIPS")).hasSize(2);
        assertThat(loads).hasValue(1);

        now.set(now.get().plus(Duration.ofHours(2)));
        assertThat(service.recallsForBrand("PHILIPS")).hasSize(2);
        assertThat(loads).hasValue(2);

        now.set(now.get().plus(BrandRecallService.RETRY_AFTER_FAILURE).minusSeconds(1));
        service.recallsForBrand("PHILIPS");
        assertThat(loads).hasValue(2);
        now.set(now.get().plusSeconds(1));
        assertThat(service.recallsForBrand("PHILIPS")).hasSize(2);
        assertThat(loads).hasValue(3);
    }

    @Test
    void downloadsNothingUntilRecallsAreRequested() throws Exception {
        RemoteFileCachingService cachingService = mock(RemoteFileCachingService.class);
        when(cachingService.getResource(anyString(), anyInt(), anyString())).thenReturn(extract);
        BrandServiceProperties.Recalls properties = new BrandServiceProperties().getRecalls();

        BrandRecallService service = new BrandRecallService(cachingService, serialisationService, brandService,
                properties);
        verifyNoInteractions(cachingService);

        assertThat(service.recallsForBrand("PHILIPS")).hasSize(2);
        assertThat(service.recallsForBrand("AEG ELECTROLUX")).hasSize(1);
        verify(cachingService, times(1)).getResource(eq(properties.getRappelConsoUrl()), eq(1), eq("RappelConso"));
    }

    private BrandRecallService service(BrandRecallService.RecallFileLoader loader,
            Supplier<Instant> clock) {
        return new BrandRecallService(brandService, serialisationService, loader, Duration.ofDays(1), clock);
    }

    private RemoteFileCachingService cachingService() {
        RemoteFileCachingProperties properties = new RemoteFileCachingProperties();
        properties.setConnectionTimeout(1000);
        properties.setReadTimeout(1000);
        return new RemoteFileCachingService(tmp.resolve("cache").toString(), properties, tmp.resolve("feeds").toFile());
    }

    private static BrandServiceProperties.Recalls recallProperties(String url) {
        BrandServiceProperties.Recalls properties = new BrandServiceProperties().getRecalls();
        properties.setRappelConsoUrl(url);
        return properties;
    }

    private static String referential() {
        return """
                {
                  "version": 3,
                  "brands": [
                    { "canonicalName": "PHILIPS", "company-id": "koninklijke-philips-nv", "synonyms": [] },
                    { "canonicalName": "AEG ELECTROLUX", "company-id": "electrolux-ab", "synonyms": ["Electrolux"] },
                    { "canonicalName": "LG", "company-id": "lg-electronics-inc", "synonyms": ["LG Electronics"] }
                  ],
                  "suggestions": []
                }
                """;
    }
}
