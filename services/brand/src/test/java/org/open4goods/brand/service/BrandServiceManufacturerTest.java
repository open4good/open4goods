package org.open4goods.brand.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.open4goods.brand.model.BrandReferentialEntry;
import org.open4goods.brand.model.ManufacturerResolution;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;

/**
 * Category-scoped manufacturer resolution ({@code manufacturers} field of the
 * brand referential).
 */
class BrandServiceManufacturerTest {

    private final RemoteFileCachingService remoteFileCachingService = mock(RemoteFileCachingService.class);
    private final SerialisationService serialisationService = new SerialisationService();
    private final Map<String, AtomicInteger> loadsById = new ConcurrentHashMap<>();

    /**
     * Excerpt of {@code brands-company-mapping.json} on the {@code main} branch of
     * open4good/brands-company-mapping (0e70aac4), without {@code manufacturers}.
     */
    private static final String MAIN_REFERENTIAL = """
            {
              "version": 3,
              "updatedAt": "2026-06-12",
              "brands": [
                { "canonicalName": "SAMSUNG", "normalizedName": "SAMSUNG",
                  "company-id": "samsung-electronics-co-ltd", "status": "reviewed",
                  "synonyms": [], "sources": [], "official-domains": ["samsung.com"] },
                { "canonicalName": "PHILIPS", "normalizedName": "PHILIPS",
                  "company-id": "koninklijke-philips-nv", "status": "reviewed",
                  "synonyms": [], "sources": [], "official-domains": ["philips.com", "www.philips.com"] },
                { "canonicalName": "BRANDT", "normalizedName": "BRANDT",
                  "company-id": null, "status": "reviewed",
                  "synonyms": [], "sources": [], "official-domains": ["boutique.brandt.fr", "brandt.com"] }
              ],
              "suggestions": []
            }
            """;

    private static final String REFERENTIAL_WITH_MANUFACTURERS = """
            {
              "version": 3,
              "updatedAt": "2026-12-03",
              "brands": [
                { "canonicalName": "PHILIPS", "normalizedName": "PHILIPS",
                  "company-id": "koninklijke-philips-nv", "status": "reviewed",
                  "synonyms": ["Philips TV"], "sources": [], "official-domains": ["philips.com"],
                  "manufacturers": [
                    { "categories": ["tv"], "company-id": "tp-vision",
                      "sources": [{ "url": "https://www.tpvision.com", "label": "TP Vision", "retrievedAt": "2026-12-03" }] },
                    { "categories": ["oven"], "company-id": "unknown-maker" },
                    { "categories": [], "company-id": "never-applies" }
                  ] },
                { "canonicalName": "SAMSUNG", "normalizedName": "SAMSUNG",
                  "company-id": "samsung-electronics-co-ltd", "status": "reviewed",
                  "synonyms": [], "sources": [], "official-domains": ["samsung.com"],
                  "manufacturers": [] }
              ],
              "suggestions": []
            }
            """;

    private static final Map<String, String> COMPANIES = Map.of(
            "koninklijke-philips-nv", """
                    { "schemaVersion": 3, "id": "koninklijke-philips-nv", "name": "Koninklijke Philips NV",
                      "parentCompanyId": null,
                      "manufacturing": [{ "categories": ["shaver"], "country": "NL", "type": "factory" }] }
                    """,
            "tp-vision", """
                    { "schemaVersion": 3, "id": "tp-vision", "name": "TP Vision",
                      "parentCompanyId": "tpv-technology",
                      "manufacturing": [{ "categories": ["tv"], "country": "PL", "type": "factory" }] }
                    """,
            "tpv-technology", """
                    { "schemaVersion": 3, "id": "tpv-technology", "name": "TPV Technology Ltd" }
                    """,
            "samsung-electronics-co-ltd", """
                    { "schemaVersion": 3, "id": "samsung-electronics-co-ltd", "name": "Samsung Electronics Co., Ltd.",
                      "parentCompanyId": "unknown-group",
                      "manufacturing": [{ "categories": ["tv"], "country": "HU", "type": "factory" }] }
                    """);

    @Test
    void mainReferentialWithoutFieldKeepsBrandWideCompany() throws Exception {
        BrandService service = service(MAIN_REFERENTIAL);

        BrandReferentialEntry philips = service.getReferential().getBrands().get(1);
        assertThat(philips.getManufacturers()).isEmpty();

        ManufacturerResolution resolution = service.manufacturer("Philips", "tv").orElseThrow();
        assertThat(resolution.manufacturer().getId()).isEqualTo("koninklijke-philips-nv");
        assertThat(resolution.manufacturer().getName()).isEqualTo("Koninklijke Philips NV");
        assertThat(resolution.categorySpecific()).isFalse();
        assertThat(resolution.sources()).isEmpty();
        assertThat(resolution.group()).isNull();

        assertThat(service.manufacturingSites("PHILIPS", "shaver")).extracting("country").containsExactly("NL");
        assertThat(service.manufacturingSites("PHILIPS", "tv")).isEmpty();
        assertThat(service.manufacturingSites("SAMSUNG", "tv")).extracting("country").containsExactly("HU");
        assertThat(service.getCompaniesById()).containsOnlyKeys("koninklijke-philips-nv", "samsung-electronics-co-ltd");
    }

    @Test
    void mainReferentialWithoutCompanyOrUnknownBrandResolvesNothing() throws Exception {
        BrandService service = service(MAIN_REFERENTIAL);

        assertThat(service.manufacturer("BRANDT", "oven")).isEmpty();
        assertThat(service.manufacturer("NOT A BRAND", "tv")).isEmpty();
        assertThat(service.manufacturer(null, "tv")).isEmpty();
        assertThat(service.manufacturingSites("BRANDT", "oven")).isEmpty();
    }

    @Test
    void categoryManufacturerWinsForItsVerticalWithGroupAndSources() throws Exception {
        BrandService service = service(REFERENTIAL_WITH_MANUFACTURERS);

        ManufacturerResolution resolution = service.manufacturer("Philips TV", "tv").orElseThrow();

        assertThat(resolution.categorySpecific()).isTrue();
        assertThat(resolution.manufacturer().getId()).isEqualTo("tp-vision");
        assertThat(resolution.manufacturer().getName()).isEqualTo("TP Vision");
        assertThat(resolution.group().getId()).isEqualTo("tpv-technology");
        assertThat(resolution.group().getName()).isEqualTo("TPV Technology Ltd");
        assertThat(resolution.sources()).extracting("url").containsExactly("https://www.tpvision.com");
        assertThat(service.manufacturingSites("PHILIPS", "tv")).extracting("country").containsExactly("PL");
        assertThat(service.getCompany("tp-vision")).isPresent();
    }

    @Test
    void groupIsLoadedOnceAndReused() throws Exception {
        BrandService service = service(REFERENTIAL_WITH_MANUFACTURERS);

        service.manufacturer("PHILIPS", "tv");
        service.manufacturer("PHILIPS", "tv");

        assertThat(loadsById.get("tpv-technology")).hasValue(1);
    }

    @Test
    void uncoveredVerticalFallsBackToCompanyId() throws Exception {
        BrandService service = service(REFERENTIAL_WITH_MANUFACTURERS);

        ManufacturerResolution shaver = service.manufacturer("PHILIPS", "shaver").orElseThrow();
        ManufacturerResolution allCategories = service.manufacturer("PHILIPS", null).orElseThrow();
        ManufacturerResolution emptyManufacturers = service.manufacturer("SAMSUNG", "tv").orElseThrow();

        assertThat(shaver.categorySpecific()).isFalse();
        assertThat(shaver.manufacturer().getId()).isEqualTo("koninklijke-philips-nv");
        assertThat(service.manufacturingSites("PHILIPS", "shaver")).extracting("country").containsExactly("NL");
        assertThat(allCategories.manufacturer().getId()).isEqualTo("koninklijke-philips-nv");
        assertThat(emptyManufacturers.categorySpecific()).isFalse();
        assertThat(emptyManufacturers.manufacturer().getId()).isEqualTo("samsung-electronics-co-ltd");
        assertThat(loadsById).doesNotContainKey("never-applies");
    }

    @Test
    void unknownCompanyIdsDoNotThrow() throws Exception {
        BrandService service = service(REFERENTIAL_WITH_MANUFACTURERS);

        ManufacturerResolution oven = service.manufacturer("PHILIPS", "oven").orElseThrow();
        ManufacturerResolution samsung = service.manufacturer("SAMSUNG", "tv").orElseThrow();

        assertThat(oven.categorySpecific()).isTrue();
        assertThat(oven.manufacturer().getId()).isEqualTo("unknown-maker");
        assertThat(oven.manufacturer().getName()).isNull();
        assertThat(oven.group()).isNull();
        assertThat(service.manufacturingSites("PHILIPS", "oven")).isEmpty();
        assertThat(samsung.group().getId()).isEqualTo("unknown-group");
        assertThat(samsung.group().getName()).isNull();
    }

    @Test
    void unknownFieldsAreIgnored() throws Exception {
        String json = """
                {
                  "version": 3,
                  "futureTopLevel": true,
                  "brands": [
                    { "canonicalName": "PHILIPS", "company-id": "koninklijke-philips-nv",
                      "futureBrandField": { "any": "value" },
                      "manufacturers": [
                        { "categories": ["tv"], "company-id": "tp-vision", "confidence": "high",
                          "sources": [{ "url": "https://www.tpvision.com", "lang": "en" }] }
                      ] }
                  ]
                }
                """;

        BrandService service = service(json);

        assertThat(service.manufacturer("PHILIPS", "tv").orElseThrow().manufacturer().getId()).isEqualTo("tp-vision");
    }

    private BrandService service(String referential) throws Exception {
        CompanyLoader loader = id -> {
            loadsById.computeIfAbsent(id, ignored -> new AtomicInteger()).incrementAndGet();
            String json = COMPANIES.get(id);
            if (json == null) {
                throw new IllegalArgumentException("Not found: " + id);
            }
            return json;
        };
        return new BrandService(remoteFileCachingService, serialisationService, () -> referential, loader);
    }
}
