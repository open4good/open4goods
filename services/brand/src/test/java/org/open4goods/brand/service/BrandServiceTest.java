package org.open4goods.brand.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.brand.config.BrandServiceProperties;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.model.Company;
import org.open4goods.services.remotefilecaching.config.RemoteFileCachingProperties;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

class BrandServiceTest {

    private final RemoteFileCachingService remoteFileCachingService = mock(RemoteFileCachingService.class);
    private final SerialisationService serialisationService = new SerialisationService();

    @Test
    void defaultsCompanyResourcesToTheCanonicalBrandsDirectory() {
        BrandServiceProperties properties = new BrandServiceProperties();

        assertThat(properties.companyUrl("samsung-electronics-co-ltd"))
                .isEqualTo("https://raw.githubusercontent.com/open4good/brands-company-mapping/refs/heads/main/brands/samsung-electronics-co-ltd.json");
    }

    @Test
    void resolvesCanonicalBrandFromSynonym() throws Exception {
        BrandService brandService = serviceWithCompany();

        Brand resolved = brandService.resolve("LG Electronics Inc.");

        assertThat(resolved.getBrandName()).isEqualTo("LG");
        assertThat(resolved.getCompanyName()).isEqualTo("LG Electronics, Inc.");
    }

    @Test
    void resolvesCompanyDetailsManufacturingAndScores() throws Exception {
        BrandService brandService = serviceWithCompany();

        Brand resolved = brandService.resolve("LG");
        assertThat(resolved.getBrandName()).isEqualTo("LG");
        assertThat(resolved.getCompanyName()).isEqualTo("LG Electronics, Inc.");
        assertThat(resolved.getOfficialDomains()).containsExactly("lg.com");
        assertThat(resolved.getCompany()).isNotNull();
        assertThat(resolved.getCompany().getId()).isEqualTo("lg-electronics-inc");
        assertThat(resolved.getCompany().getManufacturing()).hasSize(1);
        assertThat(resolved.getCompany().getManufacturing().get(0).getCountry()).isEqualTo("KR");
        assertThat(resolved.getCompany().getScores()).containsKey("cdp");

        // Category-aware manufacturing lookup
        assertThat(brandService.manufacturingSites("LG", "tv")).hasSize(1);
        assertThat(brandService.manufacturingSites("LG", "smartphone")).isEmpty();
        assertThat(brandService.getCompany("lg-electronics-inc")).isPresent();
    }

    @Test
    void fallsBackToBasicCompanyOnLoaderFailure() throws Exception {
        CompanyLoader companyLoader = id -> {
            throw new RuntimeException("Simulated load error");
        };

        BrandService brandService = new BrandService(remoteFileCachingService, serialisationService,
                this::v3Referential, companyLoader);

        Brand resolved = brandService.resolve("LG");
        assertThat(resolved.getBrandName()).isEqualTo("LG");
        assertThat(resolved.getCompanyName()).isEqualTo("LG Electronics, Inc.");
        assertThat(resolved.getCompany()).isNotNull();
        assertThat(resolved.getCompany().getId()).isEqualTo("lg-electronics-inc");
        // Handled fallback should retain company name
        assertThat(resolved.getCompany().getName()).isEqualTo("LG Electronics, Inc.");
    }

    @Test
    void appliesLegacyAliasesBeforeCentralResolution() throws Exception {
        BrandService brandService = serviceWithCompany();
        Map<String, String> aliases = new HashMap<>();
        aliases.put("LG Electronics Inc.", "LG");

        Brand resolved = brandService.resolve("LG Electronics Inc.", aliases);

        assertThat(resolved.getBrandName()).isEqualTo("LG");
        assertThat(resolved.getCompanyName()).isEqualTo("LG Electronics, Inc.");
    }

    @Test
    void incrementsMissCounterForUnknownBrands() throws Exception {
        BrandService brandService = serviceWithCompany();

        Brand resolved = brandService.resolve("unknown maker");

        assertThat(resolved.getBrandName()).isEqualTo("UNKNOWN MAKER");
        assertThat(resolved.getCompanyName()).isNull();
        assertThat(brandService.getMissCounter()).containsEntry("UNKNOWN MAKER", 1L);
    }

    @Test
    void rejectsLegacyFlatJsonReferential() {
        String flatJson = """
                {
                  "LG": "LG Electronics, Inc.",
                  "SAMSUNG": "Samsung Electronics Co., Ltd."
                }
                """;

        assertThatThrownBy(() -> service(flatJson))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("v3 schema");
    }

    @Test
    void rejectsLegacyV2Referential() {
        String v2 = """
                {
                  "version": 2,
                  "brands": []
                }
                """;

        assertThatThrownBy(() -> service(v2))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported brand referential version");
    }

    @Test
    void recordsIcecatEvidenceForCanonicalBrand() throws Exception {
        BrandService brandService = serviceWithCompany();

        brandService.addSourceEvidence("LG", "icecat", "293");

        assertThat(brandService.getEvidenceByCanonicalName()).containsKey("LG");
        assertThat(brandService.getEvidenceByCanonicalName().get("LG"))
                .anySatisfy(evidence -> {
                    assertThat(evidence.getSource()).isEqualTo("icecat");
                    assertThat(evidence.getSourceId()).isEqualTo("293");
                });
    }

    @Test
    void suggestionGeneratorKeepsNoisyValuesOutOfReviewQueue() throws Exception {
        BrandService brandService = serviceWithCompany();

        brandService.resolve("FOR SAMSUNG");
        brandService.resolve("OEM");
        brandService.resolve("Sans marque");
        brandService.resolve("Real Candidate");

        assertThat(brandService.generateSuggestions())
                .extracting("normalizedName")
                .containsExactly("REAL CANDIDATE");
    }

    /** The on-disk copy is seconds old: a reload relying on its 24 h freshness would miss the correction. */
    @Test
    void reloadDownloadsTheCorrectionWhateverTheAgeOfTheCachedCopy(@TempDir Path dir) throws Exception {
        Path remote = publishReferential(dir);
        BrandServiceProperties properties = remoteProperties(remote);
        BrandService brandService = new BrandService(cachingService(dir), serialisationService, properties);
        assertThat(brandService.reviewedCanonicalName("GOLDSTAR")).isEmpty();
        assertThat(brandService.manufacturer("LG", "tv").orElseThrow().group().getName()).isEqualTo("Group");

        Files.writeString(remote.resolve("referential.json"), referential("GOLDSTAR"));
        Files.writeString(remote.resolve("maker.json"), company("maker", "Maker renamed", "group"));
        Files.writeString(remote.resolve("group.json"), company("group", "Group renamed", null));
        brandService.reloadReferential();

        assertThat(brandService.reviewedCanonicalName("GOLDSTAR")).contains("LG");
        assertThat(brandService.reviewedCanonicalName("LGE")).isEmpty();
        assertThat(brandService.resolve("LG").getCompanyName()).isEqualTo("Maker renamed");
        assertThat(brandService.manufacturer("LG", "tv").orElseThrow().group().getName()).isEqualTo("Group renamed");

        Files.delete(remote.resolve("referential.json"));
        brandService.reloadReferential();

        assertThat(brandService.reviewedCanonicalName("GOLDSTAR")).contains("LG");
    }

    /** The cached copies are read by the next startup, up to 24 h later: a refused file must not replace them. */
    @ParameterizedTest
    @ValueSource(strings = { "<html>", "{\"version\": 4, \"brands\": []}", "{\"version\": 3, \"brands\": []}",
            "{\"version\": 3, \"brands\": [null]}", "valid" })
    void refusedReloadLeavesTheCachedCopiesToTheNextStartup(String published, @TempDir Path dir) throws Exception {
        Path remote = publishReferential(dir);
        BrandServiceProperties properties = remoteProperties(remote);
        RemoteFileCachingService cache = cachingService(dir);
        BrandService brandService = new BrandService(cache, serialisationService, properties);

        // "valid": the referential is accepted, its companies are not
        Files.writeString(remote.resolve("referential.json"),
                "valid".equals(published) ? referential("GOLDSTAR") : published);
        Files.writeString(remote.resolve("maker.json"), "<html>");
        Files.writeString(remote.resolve("group.json"), "null");
        brandService.reloadReferential();

        BrandService restarted = new BrandService(cache, serialisationService, properties);
        assertThat(restarted.reviewedCanonicalName("valid".equals(published) ? "GOLDSTAR" : "LGE")).contains("LG");
        assertThat(restarted.resolve("LG").getCompanyName()).isEqualTo("Maker");
        assertThat(restarted.manufacturer("LG", "tv").orElseThrow().group().getName()).isEqualTo("Group");
        assertThat(dir.resolve("cache")).isDirectoryNotContaining("glob:**tmp-*");
    }

    /** Each restart has its own caching service, as in production: its negative cache lives in memory. */
    @ParameterizedTest
    @ValueSource(strings = { "unreachable", "", "<html>", "{\"version\": 3, \"brands\": [{\"canonicalName\": \"L",
            "{\"version\": 4, \"brands\": []}", "{\"version\": 3, \"brands\": []}", "{\"version\": 3, \"brands\": [null]}" })
    void startsOnTheOutdatedCopyWhenTheNewReferentialIsUnusable(String published, @TempDir Path dir) throws Exception {
        Path remote = publishReferential(dir);
        BrandServiceProperties properties = remoteProperties(remote);
        new BrandService(cachingService(dir), serialisationService, properties);
        ageCachedCopies(dir);
        Path copy = cachedCopy(dir, properties.getReferentialUrl());
        FileTime copyDate = Files.getLastModifiedTime(copy);

        if ("unreachable".equals(published)) {
            Files.delete(remote.resolve("referential.json"));
        } else {
            Files.writeString(remote.resolve("referential.json"), published);
        }

        for (int restart = 0; restart < 2; restart++) {
            ListAppender<ILoggingEvent> logs = new ListAppender<>();
            logs.start();
            Logger logger = (Logger) LoggerFactory.getLogger(BrandService.class);
            logger.addAppender(logs);
            BrandService restarted;
            try {
                restarted = new BrandService(cachingService(dir), serialisationService, properties);
            } finally {
                logger.detachAppender(logs);
            }
            assertThat(logs.list).filteredOn(event -> event.getLevel() == Level.ERROR).singleElement()
                    .satisfies(event -> assertThat(event.getFormattedMessage())
                            .contains("referential.json", "starting on its cached copy"));
            assertThat(restarted.reviewedCanonicalName("LGE")).contains("LG");
            assertThat(restarted.manufacturer("LG", "tv").orElseThrow().group().getName()).isEqualTo("Group");
            assertThat(copy).hasContent(referential("LGE"));
            // Still outdated: the next startup tries the remote file again
            assertThat(Files.getLastModifiedTime(copy)).isEqualTo(copyDate);
        }
        assertThat(dir.resolve("cache")).isDirectoryNotContaining("glob:**tmp-*");

        Files.writeString(remote.resolve("referential.json"), referential("GOLDSTAR"));
        BrandService repaired = new BrandService(cachingService(dir), serialisationService, properties);
        assertThat(repaired.reviewedCanonicalName("GOLDSTAR")).contains("LG");
        assertThat(copy).hasContent(referential("GOLDSTAR"));
    }

    @Test
    void startsOnTheOutdatedCopyOfAnUnusableCompany(@TempDir Path dir) throws Exception {
        Path remote = publishReferential(dir);
        BrandServiceProperties properties = remoteProperties(remote);
        new BrandService(cachingService(dir), serialisationService, properties);
        ageCachedCopies(dir);
        Files.writeString(remote.resolve("maker.json"), "<html>");
        Files.delete(remote.resolve("group.json"));

        for (int restart = 0; restart < 2; restart++) {
            BrandService restarted = new BrandService(cachingService(dir), serialisationService, properties);
            assertThat(restarted.resolve("LG").getCompanyName()).isEqualTo("Maker");
            assertThat(restarted.manufacturer("LG", "tv").orElseThrow().group().getName()).isEqualTo("Group");
        }
    }

    @Test
    void startsOnRecentCopiesWithoutAnyDownload(@TempDir Path dir) throws Exception {
        Path remote = publishReferential(dir);
        BrandServiceProperties properties = remoteProperties(remote);
        new BrandService(cachingService(dir), serialisationService, properties);
        Files.writeString(remote.resolve("referential.json"), referential("GOLDSTAR"));
        Files.writeString(remote.resolve("maker.json"), company("maker", "Maker renamed", "group"));

        RemoteFileCachingService cache = spy(cachingService(dir));
        BrandService restarted = new BrandService(cache, serialisationService, properties);

        assertThat(restarted.reviewedCanonicalName("LGE")).contains("LG");
        assertThat(restarted.resolve("LG").getCompanyName()).isEqualTo("Maker");
        verify(cache, never()).refresh(anyString(), any());
        verify(cache, never()).download(anyString(), any());
        verify(cache, never()).retrieve(any());
    }

    /** Left by a version that did not check what it cached, or that supported another schema. */
    @ParameterizedTest
    @ValueSource(strings = { "<html>", "{\"version\": 2, \"brands\": []}", "{\"version\": 3, \"brands\": []}" })
    void downloadsAgainARecentCopyThatIsUnusable(String cached, @TempDir Path dir) throws Exception {
        BrandServiceProperties properties = remoteProperties(publishReferential(dir));
        new BrandService(cachingService(dir), serialisationService, properties);
        Files.writeString(cachedCopy(dir, properties.getReferentialUrl()), cached);

        BrandService restarted = new BrandService(cachingService(dir), serialisationService, properties);

        assertThat(restarted.reviewedCanonicalName("LGE")).contains("LG");
        assertThat(cachedCopy(dir, properties.getReferentialUrl())).hasContent(referential("LGE"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "unreachable", "<html>", "{\"version\": 4, \"brands\": []}",
            "{\"version\": 3, \"brands\": []}" })
    void firstStartupFailsOnAnUnusableReferentialAndCachesNothing(String published, @TempDir Path dir)
            throws Exception {
        Path remote = publishReferential(dir);
        BrandServiceProperties properties = remoteProperties(remote);
        if ("unreachable".equals(published)) {
            Files.delete(remote.resolve("referential.json"));
        } else {
            Files.writeString(remote.resolve("referential.json"), published);
        }

        assertThatThrownBy(() -> new BrandService(cachingService(dir), serialisationService, properties))
                .isInstanceOf(Exception.class);
        assertThat(dir.resolve("cache")).isEmptyDirectory();
    }

    /** The local profile of front-api starts on such a loader. */
    @Test
    void startsOnAnEmptyReferentialGivenByALoader() throws Exception {
        BrandService brandService = service("{\"version\":3,\"brands\":[]}");

        assertThat(brandService.getBrandsByName()).isEmpty();
        assertThat(brandService.resolve("LG").getBrandName()).isEqualTo("LG");
    }

    @Test
    void readersNeverSeeAKnownBrandAsUnknownDuringAReload() throws Exception {
        CountDownLatch reloading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<String> maker = new AtomicReference<>("Maker");
        AtomicBoolean blocking = new AtomicBoolean();
        BrandService brandService = new BrandService(remoteFileCachingService, serialisationService,
                () -> referential("LGE"), id -> {
                    if (blocking.get()) {
                        reloading.countDown();
                        release.await(10, TimeUnit.SECONDS);
                    }
                    return company(id, maker.get(), null);
                });

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            // Halfway through a load: the previous index answers, companies included
            blocking.set(true);
            maker.set("Maker renamed");
            Future<?> reload = executor.submit(brandService::reloadReferential);
            assertThat(reloading.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(brandService.resolve("LGE").getBrandName()).isEqualTo("LG");
            assertThat(brandService.manufacturer("LG", "tv").orElseThrow().manufacturer().getName()).isEqualTo("Maker");
            blocking.set(false);
            release.countDown();
            reload.get(10, TimeUnit.SECONDS);
            assertThat(brandService.resolve("LG").getCompanyName()).isEqualTo("Maker renamed");

            // Reads racing with many publications
            AtomicBoolean stop = new AtomicBoolean();
            Future<Integer> misses = executor.submit(() -> {
                int missed = 0;
                while (!stop.get()) {
                    if (!"LG".equals(brandService.resolve("LGE").getBrandName())
                            || brandService.manufacturer("LG", "tv").isEmpty()
                            || brandService.displayedManufacturingSites("LG", "tv").size() != 1) {
                        missed++;
                    }
                }
                return missed;
            });
            for (int i = 0; i < 300; i++) {
                brandService.reloadReferential();
            }
            stop.set(true);
            assertThat(misses.get(10, TimeUnit.SECONDS)).isZero();
        }
        assertThat(brandService.getMissCounter()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "<html>", "{\"version\": 3}", "{\"version\": 4, \"brands\": []}",
            "{\"version\": 3, \"brands\": []}" })
    void failedReloadKeepsThePreviousReferential(String unusable) throws Exception {
        AtomicReference<String> json = new AtomicReference<>(referential("LGE"));
        BrandService brandService = new BrandService(remoteFileCachingService, serialisationService, json::get,
                id -> company(id, "Maker", null));

        json.set(unusable);
        brandService.reloadReferential();

        assertThat(brandService.reviewedCanonicalName("LGE")).contains("LG");
        assertThat(brandService.getReferential().getBrands()).hasSize(1);

        json.set(referential("GOLDSTAR"));
        brandService.reloadReferential();

        assertThat(brandService.reviewedCanonicalName("GOLDSTAR")).contains("LG");
    }

    @Test
    void reloadKeepsThePreviousDetailsOfAnUnreadableCompany() throws Exception {
        Map<String, String> companies = new HashMap<>(Map.of("maker", company("maker", "Maker", "group"),
                "group", company("group", "Group", null)));
        BrandService brandService = new BrandService(remoteFileCachingService, serialisationService,
                () -> referential("LGE"), companies::get);

        companies.put("maker", "<html>");
        companies.remove("group");
        brandService.reloadReferential();

        assertThat(brandService.resolve("LG").getCompanyName()).isEqualTo("Maker");
        assertThat(brandService.displayedManufacturingSites("LG", "tv")).hasSize(1);
        assertThat(brandService.manufacturer("LG", "tv").orElseThrow().group().getName()).isEqualTo("Group");
    }

    @Test
    void reloadKeepsMissesAndAddedEvidence() throws Exception {
        AtomicReference<String> json = new AtomicReference<>(referential("LGE"));
        BrandService brandService = new BrandService(remoteFileCachingService, serialisationService, json::get,
                id -> company(id, "Maker", null));
        brandService.addSourceEvidence("Goldstar", "icecat", "42");
        assertThat(brandService.getEvidenceByCanonicalName()).containsOnlyKeys("GOLDSTAR");

        json.set(referential("GOLDSTAR"));
        brandService.reloadReferential();

        assertThat(brandService.getMissCounter()).containsExactly(Map.entry("GOLDSTAR", 1L));
        // Reviewed since as a synonym of LG
        assertThat(brandService.getEvidenceByCanonicalName()).containsOnlyKeys("LG");
        assertThat(brandService.getEvidenceByCanonicalName().get("LG")).extracting("sourceId").containsExactly("42");
    }

    private static Path publishReferential(Path dir) throws IOException {
        Path remote = Files.createDirectory(dir.resolve("remote"));
        Files.writeString(remote.resolve("referential.json"), referential("LGE"));
        Files.writeString(remote.resolve("maker.json"), company("maker", "Maker", "group"));
        Files.writeString(remote.resolve("group.json"), company("group", "Group", null));
        return remote;
    }

    private static BrandServiceProperties remoteProperties(Path remote) {
        BrandServiceProperties properties = new BrandServiceProperties();
        properties.setReferentialUrl(remote.toUri() + "referential.json");
        properties.setCompanyUrlTemplate(remote.toUri() + "{id}.json");
        return properties;
    }

    private static RemoteFileCachingService cachingService(Path dir) {
        return new RemoteFileCachingService(dir.resolve("cache").toString(), new RemoteFileCachingProperties(),
                dir.resolve("tmp").toFile());
    }

    private static Path cachedCopy(Path dir, String url) {
        return dir.resolve("cache").resolve(RemoteFileCachingService.cacheFileName(url));
    }

    /** Makes every cached copy older than the 24 h of {@code refreshInDays}. */
    private static void ageCachedCopies(Path dir) throws IOException {
        try (Stream<Path> copies = Files.list(dir.resolve("cache"))) {
            for (Path copy : copies.toList()) {
                Files.setLastModifiedTime(copy, FileTime.from(Instant.now().minus(Duration.ofDays(2))));
            }
        }
    }

    private static String referential(String synonym) {
        return """
                { "version": 3, "brands": [
                  { "canonicalName": "LG", "company-id": "maker", "synonyms": ["%s"] } ] }
                """.formatted(synonym);
    }

    private static String company(String id, String name, String parentId) {
        return """
                { "schemaVersion": 3, "id": "%s", "name": "%s", "parentCompanyId": %s,
                  "manufacturing": [{ "categories": ["tv"], "country": "KR", "type": "factory",
                    "confidence": "group_factory",
                    "sources": [{ "url": "https://example.org", "license": "CC0-1.0" }] }] }
                """.formatted(id, name, parentId == null ? "null" : '"' + parentId + '"');
    }

    private BrandService service(String json) throws Exception {
        return new BrandService(remoteFileCachingService, serialisationService, () -> json, id -> "{}");
    }

    private BrandService serviceWithCompany() throws Exception {
        CompanyLoader companyLoader = id -> {
            if ("lg-electronics-inc".equals(id)) {
                return """
                        {
                          "schemaVersion": 3,
                          "id": "lg-electronics-inc",
                          "name": "LG Electronics, Inc.",
                          "manufacturing": [
                            { "categories": ["tv"], "country": "KR", "city": "Gumi",
                              "lat": 36.12, "lon": 128.34, "type": "factory",
                              "sources": [{ "url": "https://example.org", "label": "test", "retrievedAt": "2026-06-01" }] }
                          ],
                          "scores": {
                            "cdp": { "value": 7, "rating": "A-",
                                     "scale": { "min": 0, "max": 8, "higherIsBetter": true },
                                     "url": "https://cdp.example", "retrievedAt": "2026-06-01" }
                          }
                        }
                        """;
            }
            throw new IllegalArgumentException("Not found");
        };
        return new BrandService(remoteFileCachingService, serialisationService, this::v3Referential, companyLoader);
    }

    private String v3Referential() {
        return """
                {
                  "version": 3,
                  "updatedAt": "2026-06-12",
                  "brands": [
                    {
                      "canonicalName": "LG",
                      "normalizedName": "LG",
                      "company-id": "lg-electronics-inc",
                      "companyName": "LG Electronics, Inc.",
                      "official-domains": [
                        "lg.com"
                      ],
                      "status": "reviewed",
                      "synonyms": [
                        "LG ELECTRONICS",
                        "LG ELECTRONICS INC",
                        "LG Electronics",
                        "LG Electronics Inc."
                      ],
                      "sources": [
                        {
                          "source": "icecat",
                          "sourceId": "293",
                          "rawName": "LG",
                          "count": 1
                        }
                      ]
                    }
                  ],
                  "suggestions": []
                }
                """;
    }
}
