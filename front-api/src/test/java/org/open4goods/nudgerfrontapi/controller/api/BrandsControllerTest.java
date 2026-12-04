package org.open4goods.nudgerfrontapi.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.BrandsProperties;
import org.open4goods.nudgerfrontapi.service.BrandPageService;
import org.open4goods.nudgerfrontapi.service.BrandScoreService;
import org.open4goods.nudgerfrontapi.service.BrandScoreService.BrandScore;
import org.open4goods.nudgerfrontapi.service.BrandScoreService.VerticalBrandScores;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * HTTP-level tests of {@link BrandsController} through {@link BrandPageService} and a real {@link BrandService} loaded
 * from a referential excerpt: disabled flag (404 on both routes), unknown brand and category (404), brand below the
 * threshold ({@code score} null), ranked category, manufacturer and group resolved per category.
 */
class BrandsControllerTest {

    /**
     * Excerpt of {@code brands-company-mapping.json} with the {@code manufacturers} field of card B: PHILIPS is made by
     * TP Vision for {@code tv}, by Philips elsewhere.
     */
    private static final String REFERENTIAL = """
            {
              "version": 3,
              "updatedAt": "2026-12-03",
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
                  "synonyms": [], "sources": [], "official-domains": [] },
                { "canonicalName": "BRANDT", "normalizedName": "BRANDT",
                  "company-id": null, "status": "reviewed",
                  "synonyms": [], "sources": [], "official-domains": ["brandt.com"] }
              ],
              "suggestions": []
            }
            """;

    private static final Map<String, String> COMPANIES = Map.of(
            "koninklijke-philips-nv", """
                    { "schemaVersion": 3, "id": "koninklijke-philips-nv", "name": "Koninklijke Philips NV" }
                    """,
            "tp-vision", """
                    { "schemaVersion": 3, "id": "tp-vision", "name": "TP Vision", "parentCompanyId": "tpv-technology" }
                    """,
            "tpv-technology", """
                    { "schemaVersion": 3, "id": "tpv-technology", "name": "TPV Technology Ltd" }
                    """,
            "samsung-electronics-co-ltd", """
                    { "schemaVersion": 3, "id": "samsung-electronics-co-ltd", "name": "Samsung Electronics Co., Ltd." }
                    """);

    private BrandsProperties properties;
    private BrandScoreService brandScoreService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() throws Exception {
        properties = new BrandsProperties();
        properties.setEnabled(true);
        BrandService brandService = new BrandService(mock(RemoteFileCachingService.class), new SerialisationService(),
                () -> REFERENTIAL, id -> {
                    String json = COMPANIES.get(id);
                    if (json == null) {
                        throw new IllegalArgumentException("Not found: " + id);
                    }
                    return json;
                });

        VerticalConfig tv = vertical("tv", 1, "Téléviseurs", "televiseurs", true);
        VerticalConfig oven = vertical("oven", 2, "Fours", "fours", true);
        VerticalConfig hidden = vertical("wine-cooler", 3, "Caves à vin", "caves-a-vin", false);
        VerticalsConfigService verticals = mock(VerticalsConfigService.class);
        when(verticals.getConfigsWithoutDefault(true)).thenReturn(List.of(tv, oven));
        when(verticals.getConfigById("tv")).thenReturn(tv);
        when(verticals.getConfigById("oven")).thenReturn(oven);
        when(verticals.getConfigById("wine-cooler")).thenReturn(hidden);

        brandScoreService = mock(BrandScoreService.class);
        // tv: 3 ranked brands, PHILIPS 2nd; CONTINENTAL EDISON below the threshold.
        when(brandScoreService.scores("tv")).thenReturn(Optional.of(new VerticalBrandScores("tv", 63, 11.02, 3, List.of(
                new BrandScore("SAMSUNG", 30, 13.5, 1, List.of("SAMSUNG")),
                new BrandScore("PHILIPS", 20, 12.25, 2, List.of("PHILIPS", "Philips")),
                new BrandScore("BRANDT", 10, 9.1, 3, List.of("BRANDT")),
                new BrandScore("CONTINENTAL EDISON", 3, null, null, List.of("CONTINENTAL EDISON"))))));
        // oven: PHILIPS below the threshold, BRANDT alone ranked.
        when(brandScoreService.scores("oven")).thenReturn(Optional.of(new VerticalBrandScores("oven", 14, 10.4, 1,
                List.of(new BrandScore("BRANDT", 12, 10.6, 1, List.of("BRANDT")),
                        new BrandScore("PHILIPS", 2, null, null, List.of("PHILIPS"))))));

        BrandPageService service = new BrandPageService(brandScoreService, brandService, verticals);
        mockMvc = MockMvcBuilders.standaloneSetup(new BrandsController(service, properties))
                .setMessageConverters(new JacksonJsonHttpMessageConverter())
                .build();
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
    void disabledFlag_bothRoutesAre404WithoutReadingScores() throws Exception {
        properties.setEnabled(false);

        mockMvc.perform(get("/brands/philips").param("domainLanguage", "fr")).andExpect(status().isNotFound());
        mockMvc.perform(get("/brands").param("verticalId", "tv").param("domainLanguage", "fr"))
                .andExpect(status().isNotFound());
        verifyNoInteractions(brandScoreService);
    }

    @Test
    void unknownBrand_is404() throws Exception {
        mockMvc.perform(get("/brands/not-a-brand").param("domainLanguage", "fr")).andExpect(status().isNotFound());
    }

    @Test
    void slugIsExact_canonicalNameOrUpperCaseIs404() throws Exception {
        mockMvc.perform(get("/brands/PHILIPS").param("domainLanguage", "fr")).andExpect(status().isNotFound());
    }

    @Test
    void brand_givesManufacturerGroupAndScorePerVertical_nullScoreBelowThreshold() throws Exception {
        mockMvc.perform(get("/brands/philips").param("domainLanguage", "fr"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Locale", "fr"))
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

    @Test
    void brandBelowThresholdEverywhere_isServedWithoutScoreNorManufacturer() throws Exception {
        mockMvc.perform(get("/brands/continental-edison").param("domainLanguage", "fr"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("CONTINENTAL EDISON"))
                .andExpect(jsonPath("$.verticals.length()").value(1))
                .andExpect(jsonPath("$.verticals[0].productCount").value(3))
                .andExpect(jsonPath("$.verticals[0].score").value(nullValue()))
                .andExpect(jsonPath("$.verticals[0].manufacturer").value(nullValue()));
    }

    @Test
    void ranking_listsOnlyRankedBrandsWithSlug() throws Exception {
        mockMvc.perform(get("/brands").param("verticalId", "tv").param("domainLanguage", "fr"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Locale", "fr"))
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
        mockMvc.perform(get("/brands").param("verticalId", "unknown").param("domainLanguage", "fr"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/brands").param("verticalId", "wine-cooler").param("domainLanguage", "fr"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/brands").param("domainLanguage", "fr")).andExpect(status().isBadRequest());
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
