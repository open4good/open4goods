package org.open4goods.nudgerfrontapi.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.open4goods.brand.model.BrandNews;
import org.open4goods.brand.model.BrandNewsReview;
import org.open4goods.brand.model.ProductRecall;
import org.open4goods.brand.model.RecallSource;
import org.open4goods.brand.service.BrandRecallService;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.EditionConversion;
import org.open4goods.nudgerfrontapi.config.properties.BrandsProperties;
import org.open4goods.nudgerfrontapi.dto.brand.BrandTopProductDto;
import org.open4goods.nudgerfrontapi.service.BrandPageService;
import org.open4goods.nudgerfrontapi.service.BrandScoreService;
import org.open4goods.nudgerfrontapi.service.BrandTopProductsService;
import org.open4goods.nudgerfrontapi.service.ImpactScoreBrandSourceService;
import org.open4goods.nudgerfrontapi.service.BrandScoreService.BrandScore;
import org.open4goods.nudgerfrontapi.service.BrandScoreService.VerticalBrandScores;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.VerticalsConfigService;
import org.skyscreamer.jsonassert.JSONAssert;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * HTTP-level tests of {@link BrandsController} through {@link BrandPageService} and a real {@link BrandService} loaded
 * from a referential excerpt: unknown brand and category (404), brand below the
 * threshold ({@code score} null), ranked category, manufacturer and group resolved per category; since GOU-3732, the
 * commitments of the manufacturers and groups, the brand's recalls (limited, with their total), empty lists when nothing
 * is known and a failing recall service, and the lot 1 response kept field for field; since GOU-4000, the Baromètre SAV
 * notes (two families and two editions, sorted; none; publisher brand) and the lot 1 and lot 2 fields unchanged by them;
 * since GOU-4412, the manufacturing sites per vertical (sourced group factory, merchant-declared country reduced to the
 * country, empty list when unknown, no coordinates) and the other fields unchanged by them; since GOU-4474, the press
 * articles (validated only, 12-month window on a fixed clock, 5 most recent, never the review, empty array by default,
 * rules checked again in front-api); since GOU-4660, the list of the served brands ({@code GET /brands/slugs}) crossed
 * with the brand page, a slug collision and an empty list.
 */
class BrandsControllerTest {

    /**
     * Excerpt of {@code brands-company-mapping.json} with the {@code manufacturers} field of card B: PHILIPS is made by
     * TP Vision for {@code tv}, by Philips elsewhere. Baromètre SAV (GOU-3998 shape): BOSCH has notes in two families of
     * the 2026 edition, one of the 2025 edition and one of an edition the referential does not describe, listed out of
     * order; PROLINE is a publisher brand of the 2026 edition.
     */
    private static final String REFERENTIAL = """
            {
              "version": 3,
              "updatedAt": "2026-12-03",
              "serviceBarometerEditions": [
                { "edition": "2025", "number": 8, "publishedAt": "2025-03-10", "url": "https://example.org/barometre-2025",
                  "publisherBrands": ["PROLINE"],
                  "families": [ { "family": "lave-linge-hublot", "verticalIds": ["washing-machine"] } ] },
                { "edition": "2026", "number": 9, "publishedAt": "2026-03-12", "url": "https://example.org/barometre-2026",
                  "methodologyUrl": "https://example.org/methodologie", "publisherBrands": ["Proline"],
                  "families": [
                    { "family": "lave-vaisselle", "verticalIds": ["dishwasher"] },
                    { "family": "lave-linge-hublot", "verticalIds": ["washing-machine"],
                      "routing": { "attribute": "LOADING_TYPE", "values": ["FRONT"] } },
                    { "family": "televiseur", "verticalIds": ["tv"] }
                  ] }
              ],
              "brands": [
                { "canonicalName": "PHILIPS", "normalizedName": "PHILIPS",
                  "company-id": "koninklijke-philips-nv", "status": "reviewed",
                  "synonyms": [], "sources": [], "official-domains": ["philips.com"],
                  "manufacturers": [
                    { "categories": ["tv"], "company-id": "tp-vision",
                      "sources": [{ "url": "https://www.tpvision.com", "label": "TP Vision", "retrievedAt": "2026-12-03" }] }
                  ] },
                { "canonicalName": "SAMSUNG", "normalizedName": "SAMSUNG",
                  "company-id": "samsung-electronics-co-ltd", "status": "reviewed",
                  "synonyms": [], "sources": [], "official-domains": ["samsung.com"] },
                { "canonicalName": "CONTINENTAL EDISON", "normalizedName": "CONTINENTAL EDISON",
                  "company-id": null, "status": "reviewed",
                  "synonyms": ["Edison TV"], "sources": [], "official-domains": [] },
                { "canonicalName": "BRANDT", "normalizedName": "BRANDT",
                  "company-id": null, "status": "reviewed",
                  "synonyms": [], "sources": [], "official-domains": ["brandt.com"] },
                { "canonicalName": "BOSCH", "normalizedName": "BOSCH",
                  "company-id": "bsh-hausgerate-gmbh", "status": "reviewed",
                  "synonyms": [], "sources": [], "official-domains": ["bosch-home.fr"],
                  "serviceBarometer": [
                    { "edition": "2025", "family": "lave-linge-hublot", "reliability": 150, "repairability": 130,
                      "durability": 140, "url": "https://example.org/bosch-ll-2025", "retrievedAt": "2026-12-07" },
                    { "edition": "2019", "family": "four", "reliability": 250, "repairability": 120,
                      "url": "https://example.org/bosch-four-2019" },
                    { "edition": "2026", "family": "lave-vaisselle", "reliability": 170, "durability": 160,
                      "url": "https://example.org/bosch-lv-2026", "retrievedAt": "2026-12-07" },
                    { "edition": "2026", "family": "lave-linge-hublot", "reliability": 160, "repairability": 142,
                      "durability": 151, "url": "https://example.org/bosch-ll-2026", "retrievedAt": "2026-12-07" }
                  ] },
                { "canonicalName": "PROLINE", "normalizedName": "PROLINE",
                  "company-id": null, "status": "reviewed",
                  "synonyms": [], "sources": [], "official-domains": [],
                  "serviceBarometer": [
                    { "edition": "2026", "family": "televiseur", "reliability": 155, "repairability": 101,
                      "durability": 149, "url": "https://example.org/proline-tv-2026", "retrievedAt": "2026-12-07" }
                  ] }
              ],
              "suggestions": []
            }
            """;

    private static final Map<String, String> COMPANIES = Map.of(
            "koninklijke-philips-nv", """
                    { "schemaVersion": 3, "id": "koninklijke-philips-nv", "name": "Koninklijke Philips NV" }
                    """,
            // PHILIPS tv (GOU-4412): one sourced group factory for tv, served with its licensed source only; a site
            // without licensed source and a site of another category, never served.
            "tp-vision", """
                    { "schemaVersion": 3, "id": "tp-vision", "name": "TP Vision", "parentCompanyId": "tpv-technology",
                      "manufacturing": [
                        { "categories": ["tv"], "country": "PL", "city": "Gorzów Wielkopolski",
                          "lat": 52.73, "lon": 15.24, "type": "factory", "confidence": "group_factory",
                          "operator": "TPV Displays Polska",
                          "sources": [
                            { "url": "https://www.tpv-tech.com/sites", "label": "TPV – Sites de production",
                              "retrievedAt": "2026-12-16", "license": "Données publiées par la société" },
                            { "url": "https://example.org/blog", "label": "Blog", "retrievedAt": "2026-12-16" }
                          ] },
                        { "categories": ["tv"], "country": "CN", "city": "Fuqing", "type": "factory",
                          "confidence": "group_factory",
                          "sources": [ { "url": "https://example.org/fuqing", "retrievedAt": "2026-12-16" } ] },
                        { "categories": ["monitor"], "country": "CN", "type": "factory", "confidence": "group_factory",
                          "sources": [ { "url": "https://example.org/monitors", "license": "CC0-1.0" } ] }
                      ] }
                    """,
            "tpv-technology", """
                    { "schemaVersion": 3, "id": "tpv-technology", "name": "TPV Technology Ltd" }
                    """,
            "samsung-electronics-co-ltd", """
                    { "schemaVersion": 3, "id": "samsung-electronics-co-ltd", "name": "Samsung Electronics Co., Ltd." }
                    """,
            // BOSCH: the manufacturer holds no commitment, its group holds them (CTO precision of 06/12).
            // BOSCH (GOU-4412): a country declared by the merchant, served without city nor operator; a site whose
            // country is not an ISO code, never served.
            "bsh-hausgerate-gmbh", """
                    { "schemaVersion": 3, "id": "bsh-hausgerate-gmbh", "name": "BSH Hausgeräte GmbH",
                      "parentCompanyId": "robert-bosch-gmbh",
                      "manufacturing": [
                        { "country": "tr ", "city": "Çerkezköy", "lat": 41.28, "lon": 28.0,
                          "confidence": "merchant_declared_country", "operator": "BSH Türkiye",
                          "sources": [ { "url": "https://example.org/offre", "label": "Fiche marchand",
                                         "license": "Licence Ouverte 2.0",
                                         "licenseUrl": "https://www.etalab.gouv.fr/licence-ouverte-open-licence/",
                                         "retrievedAt": "not-a-date" } ] },
                        { "country": "Germany", "type": "assembly", "confidence": "group_factory",
                          "sources": [ { "url": "https://example.org/de", "license": "CC0-1.0" } ] }
                      ] }
                    """,
            "robert-bosch-gmbh", """
                    { "schemaVersion": 3, "id": "robert-bosch-gmbh", "name": "Robert Bosch GmbH",
                      "commitments": [
                        { "type": "sbti_validated", "value": true,
                          "url": "https://sciencebasedtargets.org/target-dashboard", "retrievedAt": "2026-12-01" },
                        { "type": "cdp_score", "value": true, "detail": "A-",
                          "url": "https://www.cdp.net/en/responses", "retrievedAt": "2026-11-20",
                          "validUntil": "2027-12-31" },
                        { "type": "sbti_validated", "value": true,
                          "url": "https://sciencebasedtargets.org/target-dashboard", "retrievedAt": "2026-12-01" },
                        { "type": "bcorp", "value": false, "retrievedAt": "2026-12-01" },
                        { "type": "iso_14001", "value": true, "url": "https://example.org", "retrievedAt": "2026-12-01" }
                      ] }
                    """);

    private static final Instant RETRIEVED = Instant.parse("2026-12-06T06:00:00Z");

    /** Clock of the brand pages: the 12-month window of the press articles starts at 2025-12-18T12:00:00Z. */
    private static final Instant NOW = Instant.parse("2026-12-18T12:00:00Z");

    private BrandsProperties properties;
    private BrandScoreService brandScoreService;
    private BrandRecallService brandRecallService;
    private VerticalsConfigService verticals;
    private BrandPageService brandPageService;
    private BrandTopProductsService brandTopProductsService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() throws Exception {
        properties = new BrandsProperties();
        BrandService brandService = brandService(REFERENTIAL);

        VerticalConfig tv = vertical("tv", 1, "Téléviseurs", "televiseurs", true);
        VerticalConfig oven = vertical("oven", 2, "Fours", "fours", true);
        VerticalConfig hidden = vertical("wine-cooler", 3, "Caves à vin", "caves-a-vin", false);
        verticals = mock(VerticalsConfigService.class);
        when(verticals.getConfigsWithoutDefault(true)).thenReturn(List.of(tv, oven));
        when(verticals.getConfigById("tv")).thenReturn(tv);
        when(verticals.getConfigById("oven")).thenReturn(oven);
        when(verticals.getConfigById("wine-cooler")).thenReturn(hidden);

        brandScoreService = mock(BrandScoreService.class);
        // tv: 3 ranked brands, PHILIPS 2nd; CONTINENTAL EDISON and PROLINE below the threshold.
        when(brandScoreService.scores("tv")).thenReturn(Optional.of(new VerticalBrandScores("tv", 63, 11.02, 3, List.of(
                new BrandScore("SAMSUNG", 30, 13.5, 1, List.of("SAMSUNG")),
                new BrandScore("PHILIPS", 20, 12.25, 2, List.of("PHILIPS", "Philips")),
                new BrandScore("BRANDT", 10, 9.1, 3, List.of("BRANDT")),
                new BrandScore("CONTINENTAL EDISON", 3, null, null, List.of("CONTINENTAL EDISON")),
                new BrandScore("BOSCH", 4, null, null, List.of("BOSCH")),
                new BrandScore("PROLINE", 2, null, null, List.of("PROLINE"))))));
        // oven: PHILIPS below the threshold, BRANDT alone ranked.
        when(brandScoreService.scores("oven")).thenReturn(Optional.of(new VerticalBrandScores("oven", 14, 10.4, 1,
                List.of(new BrandScore("BRANDT", 12, 10.6, 1, List.of("BRANDT")),
                        new BrandScore("PHILIPS", 2, null, null, List.of("PHILIPS")),
                        new BrandScore("BOSCH", 3, null, null, List.of("BOSCH"))))));

        brandRecallService = mock(BrandRecallService.class);
        when(brandRecallService.recallsForBrand(anyString())).thenReturn(List.of());
        // BOSCH: three recalls, most recent first as given by BrandRecallService.
        when(brandRecallService.recallsForBrand("BOSCH")).thenReturn(List.of(
                new ProductRecall(RecallSource.SAFETY_GATE, "A12/01234/26", LocalDate.of(2026, 11, 27),
                        "Lave-linge – WAN28", "Appareils électroménagers", "Choc électrique",
                        "https://ec.europa.eu/safety-gate-alerts/screen/webReport/alertDetail/10001234", RETRIEVED),
                new ProductRecall(RecallSource.RAPPELCONSO, "2026-10-0042", LocalDate.of(2026, 10, 3),
                        "Bouilloire TWK", null, null, "https://rappel.conso.gouv.fr/fiche-rappel/20042/Interne",
                        RETRIEVED),
                new ProductRecall(RecallSource.RAPPELCONSO, "2025-02-0007", LocalDate.of(2025, 2, 14),
                        "Four HBA", "Appareils électriques", "Risque de brûlure",
                        "https://rappel.conso.gouv.fr/fiche-rappel/10007/Interne", RETRIEVED)));
        properties.setMaxRecalls(2);
        brandTopProductsService = mock(BrandTopProductsService.class);

        mockMvc = mockMvc(brandService);
    }

    private MockMvc mockMvc(BrandService brandService) {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        brandPageService = new BrandPageService(brandScoreService, brandService, verticals,
                brandRecallService, properties, new ImpactScoreBrandSourceService(brandService, clock),
                brandTopProductsService, clock);
        return MockMvcBuilders.standaloneSetup(new BrandsController(brandPageService))
                .setConversionService(EditionConversion.service())
                .setMessageConverters(new JacksonJsonHttpMessageConverter())
                .build();
    }

    private static BrandService brandService(String referential) throws Exception {
        return brandService(referential, COMPANIES);
    }

    private static BrandService brandService(String referential, Map<String, String> companies) throws Exception {
        return new BrandService(mock(RemoteFileCachingService.class), new SerialisationService(),
                () -> referential, id -> {
                    String json = companies.get(id);
                    if (json == null) {
                        throw new IllegalArgumentException("Not found: " + id);
                    }
                    return json;
                });
    }

    private static VerticalConfig vertical(String id, int order, String title, String homeUrl, boolean enabled) {
        ProductI18nElements fr = new ProductI18nElements();
        fr.setVerticalHomeTitle(title);
        fr.setVerticalHomeUrl(homeUrl);
        VerticalConfig vertical = new VerticalConfig();
        vertical.setId(id);
        vertical.setOrder(order);
        vertical.setEnabled(enabled);
        vertical.setI18n(Map.of("fr", fr));
        return vertical;
    }

    @Test
    void unknownBrand_is404() throws Exception {
        mockMvc.perform(get("/brands/not-a-brand").param("edition", "fr-FR")).andExpect(status().isNotFound());
    }

    @Test
    void slugIsCaseInsensitive_canonicalSlugIsReturned() throws Exception {
        // GOU-4747: the requested slug is normalized; the response always carries the canonical slug.
        for (String requested : List.of("PHILIPS", "Philips", " philips ", "philips")) {
            mockMvc.perform(get("/brands/" + requested).param("edition", "fr-FR"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.slug").value("philips"))
                    .andExpect(jsonPath("$.name").value("PHILIPS"));
        }
        mockMvc.perform(get("/brands/Continental Edison").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value("continental-edison"));
    }

    @Test
    void unknownBrandInAnyCase_orEmptyNormalizedSlug_is404() throws Exception {
        for (String requested : List.of("ZZZ", "zzz", "---", "…")) {
            mockMvc.perform(get("/brands/" + requested).param("edition", "fr-FR")).andExpect(status().isNotFound());
        }
    }

    @Test
    void brand_givesManufacturerGroupAndScorePerVertical_nullScoreBelowThreshold() throws Exception {
        mockMvc.perform(get("/brands/philips").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value("philips"))
                .andExpect(jsonPath("$.name").value("PHILIPS"))
                .andExpect(jsonPath("$.verticals.length()").value(2))
                // tv: category-scoped manufacturer of the referential and its group, ranked 2nd out of 3.
                .andExpect(jsonPath("$.verticals[0].verticalId").value("tv"))
                .andExpect(jsonPath("$.verticals[0].verticalName").value("Téléviseurs"))
                .andExpect(jsonPath("$.verticals[0].verticalHomeUrl").value("televiseurs"))
                .andExpect(jsonPath("$.verticals[0].manufacturer.companyId").value("tp-vision"))
                .andExpect(jsonPath("$.verticals[0].manufacturer.name").value("TP Vision"))
                .andExpect(jsonPath("$.verticals[0].group.companyId").value("tpv-technology"))
                .andExpect(jsonPath("$.verticals[0].group.name").value("TPV Technology Ltd"))
                .andExpect(jsonPath("$.verticals[0].productCount").value(20))
                .andExpect(jsonPath("$.verticals[0].brandValues[0]").value("PHILIPS"))
                .andExpect(jsonPath("$.verticals[0].brandValues[1]").value("Philips"))
                .andExpect(jsonPath("$.verticals[0].brandValues.length()").value(2))
                .andExpect(jsonPath("$.verticals[0].score.average").value(12.25))
                .andExpect(jsonPath("$.verticals[0].score.productCount").value(20))
                .andExpect(jsonPath("$.verticals[0].score.rank").value(2))
                .andExpect(jsonPath("$.verticals[0].score.rankedBrandCount").value(3))
                .andExpect(jsonPath("$.verticals[0].verticalAverage").value(11.02))
                .andExpect(jsonPath("$.verticals[0].minRatedProducts").value(5))
                // oven: brand-wide company, no group; 2 products, below the threshold: no score, the count stays.
                .andExpect(jsonPath("$.verticals[1].verticalId").value("oven"))
                .andExpect(jsonPath("$.verticals[1].manufacturer.companyId").value("koninklijke-philips-nv"))
                .andExpect(jsonPath("$.verticals[1].group").value(nullValue()))
                .andExpect(jsonPath("$.verticals[1].productCount").value(2))
                .andExpect(jsonPath("$.verticals[1].score").value(nullValue()))
                .andExpect(jsonPath("$.verticals[1].verticalAverage").value(10.4));
    }

    /**
     * GOU-4438: a vertical whose brand criterion is active gives its source, edition in force and weight; the brand
     * score stays the mean ImpactScore of the brand's rated products, and a vertical without active criterion has no
     * {@code brandCriteria} key.
     */
    @Test
    void brand_givesTheBrandPartOfAVerticalOnlyWhereItIsActive() throws Exception {
        ImpactScoreV2Config v2 = new ImpactScoreV2Config();
        v2.setCriteriasPonderation(new HashMap<>(Map.of("ENERGY", 1.0)));
        v2.setBrandCriteriasPonderation(new HashMap<>(Map.of("BRAND_RELIABILITY", 0.05)));
        ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
        impactScoreConfig.setCriteriasPonderation(new HashMap<>(Map.of("ENERGY", 1.0)));
        impactScoreConfig.setV2(v2);
        impactScoreConfig.setMethodologyVersionOverride(2);
        impactScoreConfig.setBrandCriteriaEnabled(true);
        verticals.getConfigById("tv").setImpactScoreConfig(impactScoreConfig);

        mockMvc.perform(get("/brands/philips").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verticals[0].verticalId").value("tv"))
                .andExpect(jsonPath("$.verticals[0].brandCriteria.length()").value(1))
                .andExpect(jsonPath("$.verticals[0].brandCriteria[0].criterion").value("BRAND_RELIABILITY"))
                .andExpect(jsonPath("$.verticals[0].brandCriteria[0].source").value("FNAC_DARTY_SERVICE_BAROMETER"))
                .andExpect(jsonPath("$.verticals[0].brandCriteria[0].edition").value("2026"))
                .andExpect(jsonPath("$.verticals[0].brandCriteria[0].publishedAt").value("2026-03-12"))
                .andExpect(jsonPath("$.verticals[0].brandCriteria[0].url").value("https://example.org/barometre-2026"))
                .andExpect(jsonPath("$.verticals[0].brandCriteria[0].weight").value(0.05))
                .andExpect(jsonPath("$.verticals[0].score.average").value(12.25))
                .andExpect(jsonPath("$.verticals[1].verticalId").value("oven"))
                .andExpect(jsonPath("$.verticals[1].brandCriteria").doesNotExist());
    }

    @Test
    void brandBelowThresholdEverywhere_isServedWithoutScoreNorManufacturer() throws Exception {
        mockMvc.perform(get("/brands/continental-edison").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("CONTINENTAL EDISON"))
                .andExpect(jsonPath("$.verticals.length()").value(1))
                .andExpect(jsonPath("$.verticals[0].productCount").value(3))
                .andExpect(jsonPath("$.verticals[0].score").value(nullValue()))
                .andExpect(jsonPath("$.verticals[0].manufacturer").value(nullValue()));
    }

    @Test
    void brand_givesCommitmentsOfTheGroupAndMostRecentRecallsWithTotal() throws Exception {
        mockMvc.perform(get("/brands/bosch").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("BOSCH"))
                .andExpect(jsonPath("$.verticals.length()").value(2))
                .andExpect(jsonPath("$.verticals[0].manufacturer.companyId").value("bsh-hausgerate-gmbh"))
                .andExpect(jsonPath("$.verticals[0].group.companyId").value("robert-bosch-gmbh"))
                // Held by the group only; the group of both verticals is listed once, the repeated SBTi entry once,
                // the entries without url or of unknown type dropped by the referential.
                .andExpect(jsonPath("$.commitments.length()").value(2))
                .andExpect(jsonPath("$.commitments[0].companyId").value("robert-bosch-gmbh"))
                .andExpect(jsonPath("$.commitments[0].companyName").value("Robert Bosch GmbH"))
                .andExpect(jsonPath("$.commitments[0].type").value("sbti_validated"))
                .andExpect(jsonPath("$.commitments[0].value").value(true))
                .andExpect(jsonPath("$.commitments[0].detail").value(nullValue()))
                .andExpect(jsonPath("$.commitments[0].url").value("https://sciencebasedtargets.org/target-dashboard"))
                .andExpect(jsonPath("$.commitments[0].retrievedAt").value("2026-12-01"))
                .andExpect(jsonPath("$.commitments[0].validUntil").value(nullValue()))
                .andExpect(jsonPath("$.commitments[1].type").value("cdp_score"))
                .andExpect(jsonPath("$.commitments[1].detail").value("A-"))
                .andExpect(jsonPath("$.commitments[1].url").value("https://www.cdp.net/en/responses"))
                .andExpect(jsonPath("$.commitments[1].retrievedAt").value("2026-11-20"))
                .andExpect(jsonPath("$.commitments[1].validUntil").value("2027-12-31"))
                // front.brands.max-recalls = 2: the two most recent of three, and the total.
                .andExpect(jsonPath("$.recallCount").value(3))
                .andExpect(jsonPath("$.recalls.length()").value(2))
                .andExpect(jsonPath("$.recalls[0].source").value("SAFETY_GATE"))
                .andExpect(jsonPath("$.recalls[0].reference").value("A12/01234/26"))
                .andExpect(jsonPath("$.recalls[0].date").value("2026-11-27"))
                .andExpect(jsonPath("$.recalls[0].productLabel").value("Lave-linge – WAN28"))
                .andExpect(jsonPath("$.recalls[0].productCategory").value("Appareils électroménagers"))
                .andExpect(jsonPath("$.recalls[0].risk").value("Choc électrique"))
                .andExpect(jsonPath("$.recalls[0].url")
                        .value("https://ec.europa.eu/safety-gate-alerts/screen/webReport/alertDetail/10001234"))
                .andExpect(jsonPath("$.recalls[1].source").value("RAPPELCONSO"))
                .andExpect(jsonPath("$.recalls[1].reference").value("2026-10-0042"))
                .andExpect(jsonPath("$.recalls[1].date").value("2026-10-03"))
                .andExpect(jsonPath("$.recalls[1].productCategory").value(nullValue()))
                .andExpect(jsonPath("$.recalls[1].risk").value(nullValue()))
                .andExpect(jsonPath("$.recalls[1].url")
                        .value("https://rappel.conso.gouv.fr/fiche-rappel/20042/Interne"));
    }

    @Test
    void brandWithoutCommitmentNorRecall_givesEmptyLists() throws Exception {
        mockMvc.perform(get("/brands/samsung").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commitments.length()").value(0))
                .andExpect(jsonPath("$.recalls.length()").value(0))
                .andExpect(jsonPath("$.recallCount").value(0))
                .andExpect(jsonPath("$.serviceBarometer.length()").value(0))
                .andExpect(jsonPath("$.barometerPublisherBrand").value(false));
    }

    @Test
    void failingRecallService_gives200WithoutRecalls() throws Exception {
        when(brandRecallService.recallsForBrand("BOSCH")).thenThrow(new IllegalStateException("source down"));

        mockMvc.perform(get("/brands/bosch").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recalls.length()").value(0))
                .andExpect(jsonPath("$.recallCount").value(0))
                .andExpect(jsonPath("$.commitments.length()").value(2))
                .andExpect(jsonPath("$.verticals.length()").value(2));
    }

    /**
     * The lot 1 fields of {@code GET /brands/{slug}} are unchanged, field for field: the response without the lot 2
     * fields ({@code commitments}, {@code recalls}, {@code recallCount}), the Baromètre SAV fields and the
     * {@code manufacturing} of each vertical equals, strictly, the lot 1 response.
     */
    @Test
    void lot1Fields_areUnchangedFieldForField() throws Exception {
        String body = mockMvc.perform(get("/brands/philips").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        JSONObject actual = new JSONObject(body);
        assertThat(actual.getJSONArray("commitments").length()).isZero();
        assertThat(actual.getJSONArray("recalls").length()).isZero();
        assertThat(actual.getInt("recallCount")).isZero();
        assertThat(actual.getJSONArray("serviceBarometer").length()).isZero();
        assertThat(actual.getBoolean("barometerPublisherBrand")).isFalse();
        assertThat(actual.getJSONArray("news").length()).isZero();
        actual.remove("news");
        actual.remove("commitments");
        actual.remove("recalls");
        actual.remove("recallCount");
        actual.remove("serviceBarometer");
        actual.remove("barometerPublisherBrand");
        removeManufacturing(actual);
        removeEmptyTopProducts(actual);

        JSONAssert.assertEquals("""
                {"slug":"philips","name":"PHILIPS","verticals":[
                  {"verticalId":"tv","verticalName":"Téléviseurs","verticalHomeUrl":"televiseurs",
                   "manufacturer":{"companyId":"tp-vision","name":"TP Vision"},
                   "group":{"companyId":"tpv-technology","name":"TPV Technology Ltd"},
                   "productCount":20,"brandValues":["PHILIPS","Philips"],
                   "score":{"average":12.25,"productCount":20,"rank":2,"rankedBrandCount":3},
                   "verticalAverage":11.02,"minRatedProducts":5},
                  {"verticalId":"oven","verticalName":"Fours","verticalHomeUrl":"fours",
                   "manufacturer":{"companyId":"koninklijke-philips-nv","name":"Koninklijke Philips NV"},
                   "group":null,"productCount":2,"brandValues":["PHILIPS"],"score":null,
                   "verticalAverage":10.4,"minRatedProducts":5}]}
                """, actual, true);
    }

    /**
     * GOU-5589: each vertical gives the brand's best rated product pages, in the order of the service, and an empty
     * list when none qualifies.
     */
    @Test
    void brand_givesTopProductPagesPerVertical_emptyWhenNone() throws Exception {
        when(brandTopProductsService.topProducts(org.mockito.ArgumentMatchers.argThat(v -> v != null
                && "tv".equals(v.getId())), anyString(), org.mockito.ArgumentMatchers.anyCollection(),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(new BrandTopProductDto("Philips OLED 55", "/televiseurs/8710103-philips-oled-55", 16.4),
                        new BrandTopProductDto("Philips LED 43", "/televiseurs/8710104-philips-led-43", 14.1)));

        mockMvc.perform(get("/brands/philips").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verticals[0].verticalId").value("tv"))
                .andExpect(jsonPath("$.verticals[0].topProducts.length()").value(2))
                .andExpect(jsonPath("$.verticals[0].topProducts[0].name").value("Philips OLED 55"))
                .andExpect(jsonPath("$.verticals[0].topProducts[0].fullSlug")
                        .value("/televiseurs/8710103-philips-oled-55"))
                .andExpect(jsonPath("$.verticals[0].topProducts[0].impactScore").value(16.4))
                .andExpect(jsonPath("$.verticals[0].topProducts[1].fullSlug")
                        .value("/televiseurs/8710104-philips-led-43"))
                .andExpect(jsonPath("$.verticals[1].verticalId").value("oven"))
                .andExpect(jsonPath("$.verticals[1].topProducts.length()").value(0));
    }

    @Test
    void brandWithTwoFamilies_givesSeparateNotesMostRecentEditionFirstThenByFamily() throws Exception {
        mockMvc.perform(get("/brands/bosch").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.barometerPublisherBrand").value(false))
                .andExpect(jsonPath("$.serviceBarometer.length()").value(4))
                // 2026, two families in alphabetical order.
                .andExpect(jsonPath("$.serviceBarometer[0].edition").value("2026"))
                .andExpect(jsonPath("$.serviceBarometer[0].editionNumber").value(9))
                .andExpect(jsonPath("$.serviceBarometer[0].publishedAt").value("2026-03-12"))
                .andExpect(jsonPath("$.serviceBarometer[0].family").value("lave-linge-hublot"))
                .andExpect(jsonPath("$.serviceBarometer[0].verticalIds.length()").value(1))
                .andExpect(jsonPath("$.serviceBarometer[0].verticalIds[0]").value("washing-machine"))
                .andExpect(jsonPath("$.serviceBarometer[0].reliability").value(160))
                .andExpect(jsonPath("$.serviceBarometer[0].repairability").value(142))
                .andExpect(jsonPath("$.serviceBarometer[0].durability").value(151))
                .andExpect(jsonPath("$.serviceBarometer[0].url").value("https://example.org/bosch-ll-2026"))
                .andExpect(jsonPath("$.serviceBarometer[0].retrievedAt").value("2026-12-07"))
                .andExpect(jsonPath("$.serviceBarometer[1].edition").value("2026"))
                .andExpect(jsonPath("$.serviceBarometer[1].family").value("lave-vaisselle"))
                .andExpect(jsonPath("$.serviceBarometer[1].verticalIds[0]").value("dishwasher"))
                .andExpect(jsonPath("$.serviceBarometer[1].reliability").value(170))
                // Not published: null, never 0.
                .andExpect(jsonPath("$.serviceBarometer[1].repairability").value(nullValue()))
                .andExpect(jsonPath("$.serviceBarometer[1].durability").value(160))
                // 2025.
                .andExpect(jsonPath("$.serviceBarometer[2].edition").value("2025"))
                .andExpect(jsonPath("$.serviceBarometer[2].editionNumber").value(8))
                .andExpect(jsonPath("$.serviceBarometer[2].publishedAt").value("2025-03-10"))
                .andExpect(jsonPath("$.serviceBarometer[2].family").value("lave-linge-hublot"))
                .andExpect(jsonPath("$.serviceBarometer[2].reliability").value(150))
                .andExpect(jsonPath("$.serviceBarometer[2].url").value("https://example.org/bosch-ll-2025"))
                // Edition the referential does not describe: kept last, without number, date nor vertical; the note
                // out of bounds is dropped alone.
                .andExpect(jsonPath("$.serviceBarometer[3].edition").value("2019"))
                .andExpect(jsonPath("$.serviceBarometer[3].editionNumber").value(nullValue()))
                .andExpect(jsonPath("$.serviceBarometer[3].publishedAt").value(nullValue()))
                .andExpect(jsonPath("$.serviceBarometer[3].family").value("four"))
                .andExpect(jsonPath("$.serviceBarometer[3].verticalIds.length()").value(0))
                .andExpect(jsonPath("$.serviceBarometer[3].reliability").value(nullValue()))
                .andExpect(jsonPath("$.serviceBarometer[3].repairability").value(120))
                .andExpect(jsonPath("$.serviceBarometer[3].durability").value(nullValue()))
                .andExpect(jsonPath("$.serviceBarometer[3].retrievedAt").value(nullValue()))
                // No aggregated note and no link with the brand score.
                .andExpect(jsonPath("$.serviceBarometer[0].score").doesNotExist())
                .andExpect(jsonPath("$.serviceBarometer[0].average").doesNotExist())
                .andExpect(jsonPath("$.verticals[0].score").value(nullValue()));
    }

    @Test
    void publisherBrand_isFlagged() throws Exception {
        mockMvc.perform(get("/brands/proline").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("PROLINE"))
                .andExpect(jsonPath("$.barometerPublisherBrand").value(true))
                .andExpect(jsonPath("$.serviceBarometer.length()").value(1))
                .andExpect(jsonPath("$.serviceBarometer[0].family").value("televiseur"))
                .andExpect(jsonPath("$.serviceBarometer[0].verticalIds[0]").value("tv"))
                .andExpect(jsonPath("$.serviceBarometer[0].reliability").value(155));
    }

    /**
     * The Baromètre SAV changes no other field: for each brand, the response without {@code serviceBarometer} and
     * {@code barometerPublisherBrand} equals, strictly, the response served from the same referential without any
     * Baromètre SAV data (lot 1 and lot 2 fields: score, manufacturers, commitments, recalls).
     */
    @Test
    void serviceBarometer_leavesLot1AndLot2FieldsUnchanged() throws Exception {
        JSONObject stripped = new JSONObject(REFERENTIAL);
        stripped.remove("serviceBarometerEditions");
        JSONArray brands = stripped.getJSONArray("brands");
        for (int i = 0; i < brands.length(); i++) {
            brands.getJSONObject(i).remove("serviceBarometer");
        }
        MockMvc withoutBarometer = mockMvc(brandService(stripped.toString()));

        for (String slug : List.of("bosch", "proline", "philips", "samsung")) {
            JSONObject actual = new JSONObject(body(mockMvc, slug));
            JSONObject expected = new JSONObject(body(withoutBarometer, slug));
            assertThat(expected.getJSONArray("serviceBarometer").length()).isZero();
            assertThat(expected.getBoolean("barometerPublisherBrand")).isFalse();
            for (JSONObject response : List.of(actual, expected)) {
                response.remove("serviceBarometer");
                response.remove("barometerPublisherBrand");
            }
            JSONAssert.assertEquals(slug, expected, actual, true);
        }
    }

    @Test
    void brand_givesSourcedGroupFactoryPerVertical_emptyListWhenUnknown() throws Exception {
        mockMvc.perform(get("/brands/philips").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                // tv: the sourced group factory of TP Vision, its licensed source only; no coordinates.
                .andExpect(jsonPath("$.verticals[0].verticalId").value("tv"))
                .andExpect(jsonPath("$.verticals[0].manufacturing.length()").value(1))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].country").value("PL"))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].city").value("Gorzów Wielkopolski"))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].type").value("factory"))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].confidence").value("group_factory"))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].operator").value("TPV Displays Polska"))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].sources.length()").value(1))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].sources[0].label")
                        .value("TPV – Sites de production"))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].sources[0].url")
                        .value("https://www.tpv-tech.com/sites"))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].sources[0].license")
                        .value("Données publiées par la société"))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].sources[0].licenseUrl").value(nullValue()))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].sources[0].retrievedAt").value("2026-12-16"))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].lat").doesNotExist())
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].lon").doesNotExist())
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].distance").doesNotExist())
                // oven: Koninklijke Philips NV declares no site, no group: unknown, an empty list, never null.
                .andExpect(jsonPath("$.verticals[1].verticalId").value("oven"))
                .andExpect(jsonPath("$.verticals[1].manufacturing").isArray())
                .andExpect(jsonPath("$.verticals[1].manufacturing.length()").value(0));
    }

    @Test
    void merchantDeclaredCountry_isServedAsCountryOnly_invalidCountryDropped() throws Exception {
        mockMvc.perform(get("/brands/bosch").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verticals.length()").value(2))
                .andExpect(jsonPath("$.verticals[0].manufacturing.length()").value(1))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].country").value("TR"))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].city").value(nullValue()))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].operator").value(nullValue()))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].type").value("factory"))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].confidence").value("merchant_declared_country"))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].sources[0].label").value("Fiche marchand"))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].sources[0].license").value("Licence Ouverte 2.0"))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].sources[0].licenseUrl")
                        .value("https://www.etalab.gouv.fr/licence-ouverte-open-licence/"))
                .andExpect(jsonPath("$.verticals[0].manufacturing[0].sources[0].retrievedAt").value(nullValue()))
                .andExpect(jsonPath("$.verticals[1].manufacturing.length()").value(1))
                .andExpect(jsonPath("$.verticals[1].manufacturing[0].country").value("TR"));
    }

    /**
     * The manufacturing sites change no other field: for each brand, the response without the {@code manufacturing}
     * of its verticals equals, strictly, the response served from the same referential without any site.
     */
    @Test
    void manufacturing_leavesOtherFieldsUnchanged() throws Exception {
        Map<String, String> withoutSites = new java.util.HashMap<>();
        for (Map.Entry<String, String> company : COMPANIES.entrySet()) {
            JSONObject json = new JSONObject(company.getValue());
            json.remove("manufacturing");
            withoutSites.put(company.getKey(), json.toString());
        }
        MockMvc withoutManufacturing = mockMvc(brandService(REFERENTIAL, withoutSites));

        for (String slug : List.of("bosch", "proline", "philips", "samsung", "continental-edison")) {
            JSONObject actual = new JSONObject(body(mockMvc, slug));
            JSONObject expected = new JSONObject(body(withoutManufacturing, slug));
            JSONArray verticals = expected.getJSONArray("verticals");
            for (int i = 0; i < verticals.length(); i++) {
                assertThat(verticals.getJSONObject(i).getJSONArray("manufacturing").length()).isZero();
            }
            removeManufacturing(actual);
            removeManufacturing(expected);
            JSONAssert.assertEquals(slug, expected, actual, true);
        }
    }

    /**
     * Removes the {@code manufacturing} of every vertical of a brand response, checking it is a list.
     *
     * @param brand brand response
     */
    private static void removeManufacturing(JSONObject brand) throws Exception {
        JSONArray verticals = brand.getJSONArray("verticals");
        for (int i = 0; i < verticals.length(); i++) {
            assertThat(verticals.getJSONObject(i).get("manufacturing")).isInstanceOf(JSONArray.class);
            verticals.getJSONObject(i).remove("manufacturing");
        }
    }

    /**
     * Removes the {@code topProducts} of every vertical of a brand response, checking it is an empty list.
     *
     * @param brand brand response
     */
    private static void removeEmptyTopProducts(JSONObject brand) throws Exception {
        JSONArray verticals = brand.getJSONArray("verticals");
        for (int i = 0; i < verticals.length(); i++) {
            assertThat(verticals.getJSONObject(i).getJSONArray("topProducts").length()).isZero();
            verticals.getJSONObject(i).remove("topProducts");
        }
    }

    private static String body(MockMvc mvc, String slug) throws Exception {
        return mvc.perform(get("/brands/" + slug).param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    /**
     * SAMSUNG company file with a {@code news} array.
     *
     * @param articles JSON objects of the array
     * @return the companies of {@link #COMPANIES}, SAMSUNG's holding these articles
     */
    private static Map<String, String> companiesWithSamsungNews(String... articles) {
        Map<String, String> companies = new HashMap<>(COMPANIES);
        companies.put("samsung-electronics-co-ltd", """
                { "schemaVersion": 3, "id": "samsung-electronics-co-ltd", "name": "Samsung Electronics Co., Ltd.",
                  "news": [ %s ] }
                """.formatted(String.join(",", articles)));
        return companies;
    }

    /**
     * A SAMSUNG article of the referential.
     *
     * @param title    title
     * @param url      URL; its domain is always {@code example.fr}
     * @param seenAt   GDELT seendate
     * @param review   JSON of the {@code review} object, {@code null} for none
     * @return the JSON object
     */
    private static String article(String title, String url, String seenAt, String review) {
        return """
                { "brand": "SAMSUNG", "title": "%s", "url": "%s", "domain": "example.fr", "language": "fr",
                  "seenAt": "%s", "collectedFrom": "GDELT"%s }
                """.formatted(title, url, seenAt, review == null ? "" : ", \"review\": " + review);
    }

    /**
     * @param reviewAt validation date-time
     * @return a complete review of Goulven at this date-time
     */
    private static String review(String reviewAt) {
        return """
                { "by": "goulven", "at": "%s", "ref": "GOU-4481/3f0c1d2e-5b6a-4c7d-8e9f-0a1b2c3d4e5f" }
                """.formatted(reviewAt);
    }

    /**
     * @param title  title
     * @param seenAt GDELT seendate, reviewed one hour later
     * @return a valid SAMSUNG article on {@code https://www.example.fr}
     */
    private static String validArticle(String title, String seenAt) {
        return article(title, "https://www.example.fr/" + title, seenAt,
                review(Instant.parse(seenAt).plusSeconds(3600).toString()));
    }

    @Test
    void news_servesTheFiveMostRecentValidatedArticles_withoutReviewNorInvalidUrl() throws Exception {
        MockMvc mvc = mockMvc(brandService(REFERENTIAL, companiesWithSamsungNews(
                validArticle("a3", "2026-10-01T08:00:00Z"),
                // Criterion 1: no review, or a review without ref; more recent than every valid article.
                article("no-review", "https://www.example.fr/no-review", "2026-12-17T08:00:00Z", null),
                article("no-ref", "https://www.example.fr/no-ref", "2026-12-17T09:00:00Z",
                        "{ \"by\": \"goulven\", \"at\": \"2026-12-17T10:00:00Z\" }"),
                validArticle("a1", "2026-12-15T08:30:00Z"),
                validArticle("a6", "2026-03-02T10:00:00Z"),
                // Criterion 2: reviewed before it was seen.
                article("review-before-seen", "https://www.example.fr/review-before-seen", "2026-12-16T08:00:00Z",
                        review("2026-12-01T10:00:00Z")),
                validArticle("a2", "2026-11-20T07:15:00Z"),
                // Criterion 5: http and javascript URLs, otherwise reviewed.
                article("http", "http://www.example.fr/http", "2026-12-16T09:00:00Z", review("2026-12-17T09:00:00Z")),
                article("javascript", "javascript:alert(1)", "2026-12-16T10:00:00Z", review("2026-12-17T10:00:00Z")),
                validArticle("a7", "2025-12-19T00:00:00Z"),
                validArticle("a4", "2026-08-14T12:00:00Z"),
                validArticle("a5", "2026-05-30T18:45:00Z"))));

        // Criterion 4: 7 valid articles, the 5 most recent, most recent first.
        mvc.perform(get("/brands/samsung").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.news.length()").value(5))
                .andExpect(jsonPath("$.news[0].title").value("a1"))
                .andExpect(jsonPath("$.news[0].url").value("https://www.example.fr/a1"))
                .andExpect(jsonPath("$.news[0].domain").value("example.fr"))
                .andExpect(jsonPath("$.news[0].seenAt").value("2026-12-15T08:30:00Z"))
                .andExpect(jsonPath("$.news[1].title").value("a2"))
                .andExpect(jsonPath("$.news[2].title").value("a3"))
                .andExpect(jsonPath("$.news[3].title").value("a4"))
                .andExpect(jsonPath("$.news[4].title").value("a5"));

        // Criterion 7: only title, url, domain and seenAt; no review anywhere in the JSON.
        String body = body(mvc, "samsung");
        JSONArray news = new JSONObject(body).getJSONArray("news");
        for (int i = 0; i < news.length(); i++) {
            JSONObject entry = news.getJSONObject(i);
            assertThat(entry.length()).isEqualTo(4);
            assertThat(List.of("title", "url", "domain", "seenAt")).allMatch(entry::has);
        }
        assertThat(body).doesNotContain("\"review\"", "goulven", "GOU-4481", "collectedFrom", "\"language\"",
                "\"brand\"");
    }

    @Test
    void news_articleOlderThanTwelveMonths_isNotServed() throws Exception {
        MockMvc mvc = mockMvc(brandService(REFERENTIAL, companiesWithSamsungNews(
                validArticle("too-old", "2025-12-18T11:59:59Z"),
                validArticle("first-day", "2025-12-18T12:00:00Z"),
                validArticle("much-too-old", "2024-06-01T00:00:00Z"))));

        mvc.perform(get("/brands/samsung").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.news.length()").value(1))
                .andExpect(jsonPath("$.news[0].title").value("first-day"));
    }

    @Test
    void brandWithoutNews_givesAnEmptyArray() throws Exception {
        // Criterion 6: PHILIPS has none; SAMSUNG's articles are never served on another brand.
        MockMvc mvc = mockMvc(brandService(REFERENTIAL,
                companiesWithSamsungNews(validArticle("a1", "2026-12-15T08:30:00Z"))));

        for (MockMvc each : List.of(mockMvc, mvc)) {
            each.perform(get("/brands/philips").param("edition", "fr-FR"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.news").isArray())
                    .andExpect(jsonPath("$.news.length()").value(0));
        }
    }

    @Test
    void news_rulesAreCheckedAgainBeforeServing() throws Exception {
        // BrandService already drops these articles at load: front-api must not rely on it alone.
        BrandService brandService = spy(brandService(REFERENTIAL));
        doReturn(List.of(
                news("no-review", "https://www.example.fr/no-review", "2026-12-17T08:00:00Z", null),
                news("review-before-seen", "https://www.example.fr/review-before-seen", "2026-12-16T08:00:00Z",
                        "2026-12-01T10:00:00Z"),
                news("http", "http://www.example.fr/http", "2026-12-16T09:00:00Z", "2026-12-17T09:00:00Z"),
                news("javascript", "javascript:alert(1)", "2026-12-16T10:00:00Z", "2026-12-17T10:00:00Z"),
                news("kept", "https://www.example.fr/kept", "2026-12-10T10:00:00Z", "2026-12-11T10:00:00Z")))
                .when(brandService).news("SAMSUNG");

        mockMvc(brandService).perform(get("/brands/samsung").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.news.length()").value(1))
                .andExpect(jsonPath("$.news[0].title").value("kept"));
    }

    /**
     * An article as {@link BrandService#news(String)} could return it, without the load-time filter.
     *
     * @param title    title
     * @param url      URL; its domain is always {@code example.fr}
     * @param seenAt   GDELT seendate
     * @param reviewAt validation date-time, {@code null} for no review
     * @return the article
     */
    private static BrandNews news(String title, String url, String seenAt, String reviewAt) {
        BrandNews news = new BrandNews();
        news.setBrand("SAMSUNG");
        news.setTitle(title);
        news.setUrl(url);
        news.setDomain("example.fr");
        news.setLanguage("fr");
        news.setSeenAt(seenAt);
        news.setCollectedFrom("GDELT");
        if (reviewAt != null) {
            BrandNewsReview review = new BrandNewsReview();
            review.setBy("goulven");
            review.setAt(reviewAt);
            review.setRef("GOU-4481/3f0c1d2e-5b6a-4c7d-8e9f-0a1b2c3d4e5f");
            news.setReview(review);
        }
        return news;
    }

    @Test
    void slugs_listExactlyTheBrandsServedByTheBrandPage() throws Exception {
        // oven: a name without letter nor digit (empty slug); wine-cooler is disabled, its brand is never read.
        when(brandScoreService.scores("oven")).thenReturn(Optional.of(new VerticalBrandScores("oven", 14, 10.4, 1,
                List.of(new BrandScore("BRANDT", 12, 10.6, 1, List.of("BRANDT")),
                        new BrandScore("PHILIPS", 2, null, null, List.of("PHILIPS")),
                        new BrandScore("BOSCH", 3, null, null, List.of("BOSCH")),
                        new BrandScore("***", 1, null, null, List.of("***"))))));
        when(brandScoreService.scores("wine-cooler")).thenReturn(Optional.of(new VerticalBrandScores("wine-cooler", 8,
                12.0, 1, List.of(new BrandScore("LIEBHERR", 8, 12.0, 1, List.of("LIEBHERR"))))));

        String pageCache = mockMvc.perform(get("/brands/philips").param("edition", "fr-FR"))
                .andReturn().getResponse().getHeader("Cache-Control");
        String body = mockMvc.perform(get("/brands/slugs").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", pageCache))
                .andReturn().getResponse().getContentAsString();

        JSONAssert.assertEquals("""
                [ { "slug": "bosch", "name": "BOSCH" }, { "slug": "brandt", "name": "BRANDT" },
                  { "slug": "continental-edison", "name": "CONTINENTAL EDISON" },
                  { "slug": "philips", "name": "PHILIPS" },
                  { "slug": "proline", "name": "PROLINE" }, { "slug": "samsung", "name": "SAMSUNG" } ]
                """, body, true);
        // Every listed slug is served with the listed name; every other brand of the scores answers 404.
        JSONArray listed = new JSONArray(body);
        List<String> listedSlugs = new ArrayList<>();
        for (int i = 0; i < listed.length(); i++) {
            JSONObject brand = listed.getJSONObject(i);
            listedSlugs.add(brand.getString("slug"));
            mockMvc.perform(get("/brands/" + brand.getString("slug")).param("edition", "fr-FR"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.slug").value(brand.getString("slug")))
                    .andExpect(jsonPath("$.name").value(brand.getString("name")));
        }
        for (String vertical : List.of("tv", "oven", "wine-cooler")) {
            for (BrandScore score : brandScoreService.scores(vertical).orElseThrow().brands()) {
                String slug = BrandPageService.slug(score.brandName());
                if (!slug.isEmpty() && !listedSlugs.contains(slug)) {
                    mockMvc.perform(get("/brands/" + slug).param("edition", "fr-FR"))
                            .andExpect(status().isNotFound());
                }
            }
        }
        mockMvc.perform(get("/brands/liebherr").param("edition", "fr-FR")).andExpect(status().isNotFound());
    }

    @Test
    void slugs_collidingNames_listTheSlugOnceWithTheNameServedByTheBrandPage() throws Exception {
        when(brandScoreService.scores("oven")).thenReturn(Optional.of(new VerticalBrandScores("oven", 14, 10.4, 1,
                List.of(new BrandScore("Hotpoint Ariston", 8, 10.6, 1, List.of("Hotpoint Ariston")),
                        new BrandScore("HOTPOINT/ARISTON", 6, 9.8, 2, List.of("HOTPOINT/ARISTON"))))));

        mockMvc.perform(get("/brands/slugs").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                // bosch, brandt, continental-edison, hotpoint-ariston (once), philips, proline, samsung
                .andExpect(jsonPath("$.length()").value(7))
                .andExpect(jsonPath("$[3].slug").value("hotpoint-ariston"))
                .andExpect(jsonPath("$[3].name").value("HOTPOINT/ARISTON"));
        mockMvc.perform(get("/brands/hotpoint-ariston").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("HOTPOINT/ARISTON"));
    }

    @Test
    void slugs_withoutRatedProduct_isAnEmptyList() throws Exception {
        when(brandScoreService.scores("tv")).thenReturn(Optional.empty());
        when(brandScoreService.scores("oven")).thenReturn(Optional.empty());

        mockMvc.perform(get("/brands/slugs").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void servedSlug_isGivenIfAndOnlyIfTheBrandPageAnswers() throws Exception {
        // GOU-4661: the raw brand of a product goes through BrandService.resolve (case, accents, synonyms) as in
        // BrandScoreService; BOSCH and PROLINE are below the threshold but served; LIEBHERR is rated only in a
        // disabled vertical; ACME has no rated product.
        when(brandScoreService.scores("wine-cooler")).thenReturn(Optional.of(new VerticalBrandScores("wine-cooler", 8,
                12.0, 1, List.of(new BrandScore("LIEBHERR", 8, 12.0, 1, List.of("LIEBHERR"))))));
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("SAMSUNG", "samsung");
        expected.put("Samsung", "samsung");
        expected.put(" samsung ", "samsung");
        expected.put("Edison TV", "continental-edison");
        expected.put("Continental Édison", "continental-edison");
        expected.put("BOSCH", "bosch");
        expected.put("proline", "proline");
        expected.put("LIEBHERR", null);
        expected.put("ACME", null);
        expected.put("***", null);
        expected.put("", null);
        warmCache();

        for (Map.Entry<String, String> entry : expected.entrySet()) {
            assertThat(brandPageService.servedSlug(entry.getKey())).as(entry.getKey())
                    .isEqualTo(Optional.ofNullable(entry.getValue()));
        }
        for (String slug : List.of("samsung", "continental-edison", "bosch", "proline")) {
            mockMvc.perform(get("/brands/" + slug).param("edition", "fr-FR")).andExpect(status().isOk());
        }
        for (String slug : List.of("liebherr", "acme")) {
            mockMvc.perform(get("/brands/" + slug).param("edition", "fr-FR")).andExpect(status().isNotFound());
        }
    }

    @Test
    void servedSlug_followsTheCachedScores() {
        warmCache();
        assertThat(brandPageService.servedSlug("BRANDT")).contains("brandt");

        // Refreshed scores: BRANDT has no rated product any more, oven is no longer cached.
        when(brandScoreService.cachedScores("tv")).thenReturn(Optional.of(new VerticalBrandScores("tv", 30, 13.5, 1,
                List.of(new BrandScore("SAMSUNG", 30, 13.5, 1, List.of("SAMSUNG"))))));
        when(brandScoreService.cachedScores("oven")).thenReturn(Optional.empty());
        assertThat(brandPageService.servedSlug("BRANDT")).isEmpty();
        assertThat(brandPageService.servedSlug("SAMSUNG")).contains("samsung");
    }

    @Test
    void servedSlug_coldCache_isEmptyWithoutComputingTheScores() {
        // GOU-4661: the product page reads the cache only; the brand page would compute and answer 200, the product
        // page gives no link meanwhile, never a link to a 404.
        assertThat(brandPageService.servedSlug("SAMSUNG")).isEmpty();
        assertThat(brandPageService.servedSlug("BRANDT")).isEmpty();
        verify(brandScoreService, never()).scores(anyString());
    }

    /** Cache filled by the scheduled refresh: the cached scores are the ones the brand pages read. */
    private void warmCache() {
        when(brandScoreService.cachedScores(anyString()))
                .thenAnswer(invocation -> brandScoreService.scores(invocation.getArgument(0)));
    }

    @Test
    void ranking_listsOnlyRankedBrandsWithSlug() throws Exception {
        mockMvc.perform(get("/brands").param("verticalId", "tv").param("edition", "fr-FR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verticalId").value("tv"))
                .andExpect(jsonPath("$.verticalName").value("Téléviseurs"))
                .andExpect(jsonPath("$.ratedProductCount").value(63))
                .andExpect(jsonPath("$.verticalAverage").value(11.02))
                .andExpect(jsonPath("$.minRatedProducts").value(5))
                .andExpect(jsonPath("$.brands.length()").value(3))
                .andExpect(jsonPath("$.brands[0].slug").value("samsung"))
                .andExpect(jsonPath("$.brands[0].name").value("SAMSUNG"))
                .andExpect(jsonPath("$.brands[0].average").value(13.5))
                .andExpect(jsonPath("$.brands[0].productCount").value(30))
                .andExpect(jsonPath("$.brands[0].rank").value(1))
                .andExpect(jsonPath("$.brands[1].slug").value("philips"))
                .andExpect(jsonPath("$.brands[2].rank").value(3));
    }

    @Test
    void ranking_unknownOrDisabledVertical_is404_missingVertical_is400() throws Exception {
        mockMvc.perform(get("/brands").param("verticalId", "unknown").param("edition", "fr-FR"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/brands").param("verticalId", "wine-cooler").param("edition", "fr-FR"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/brands").param("edition", "fr-FR")).andExpect(status().isBadRequest());
    }

    @Test
    void slug_isDerivedFromTheCanonicalNameOnly() {
        assertThat(BrandPageService.slug("CONTINENTAL EDISON"))
                .isEqualTo("continental-edison");
        assertThat(BrandPageService.slug("HOTPOINT/ARISTON"))
                .isEqualTo("hotpoint-ariston");
        assertThat(BrandPageService.slug("Miele")).isEqualTo("miele");
        assertThat(BrandPageService.slug(" Électrolux & Co. ")).isEqualTo("electrolux-co");
        assertThat(BrandPageService.slug("  ")).isEmpty();
    }
}
