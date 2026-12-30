package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.between;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.client.FrontApiClient;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.edition.Edition;
import org.open4goods.mcpserver.edition.Editions;
import org.open4goods.mcpserver.exception.UnavailableException;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Cache keys of the category tools, through the real Spring cache proxies: identifiers padded with spaces or a blank
 * sub-category share the entry of the trimmed ones, and a front-api failure is not cached.
 */
class CategoryCacheTest {

    private static final String FRONT = "http://front";
    private static final String SEARCH = FRONT + "/products?verticalId=washing-machine";

    private AnnotationConfigApplicationContext context;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigApplicationContext(CacheConfig.class);
        server = context.getBean(MockRestServiceServer.class);
        server.expect(manyTimes(), requestTo(Matchers.startsWith(FRONT + "/category?")))
                .andRespond(withSuccess(fixture("categories.json"), MediaType.APPLICATION_JSON));
        // Read by the filters only: zero calls allowed.
        server.expect(between(0, 100), requestTo(FRONT + "/category/washing-machine?edition=fr-FR"))
                .andRespond(withSuccess(fixture("category-washing-machine.json"), MediaType.APPLICATION_JSON));
        server.expect(between(0, 100), requestTo(FRONT + "/products/fields/filters/washing-machine?edition=fr-FR"))
                .andRespond(withSuccess(fixture("fields-washing-machine.json"), MediaType.APPLICATION_JSON));
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void paddedIdentifiersMakeNoExtraFrontApiCallOnceCached() {
        CategoryFilterService filters = context.getBean(CategoryFilterService.class);
        // One aggregation search for the 7 filters of the category, whatever the spelling of the identifier.
        server.expect(once(), requestTo(Matchers.startsWith(SEARCH)))
                .andRespond(withSuccess(page(612), MediaType.APPLICATION_JSON));

        filters.describe(Edition.FR_FR, "washing-machine");
        filters.describe(Edition.FR_FR, " washing-machine");
        filters.describe(Edition.FR_FR, "washing-machine \t");

        server.verify();
    }

    @Test
    void aBlankSubcategoryIsTheCategoryItselfForTheStatsCache() {
        CategoryStatsService stats = context.getBean(CategoryStatsService.class);
        server.expect(once(), requestTo(FRONT + "/stats/categories?edition=fr-FR"))
                .andRespond(withSuccess(fixture("stats-categories.json"), MediaType.APPLICATION_JSON));
        server.expect(once(), requestTo(FRONT + "/category/washing-machine/impact-score-stats?edition=fr-FR"))
                .andRespond(withSuccess(fixture("impact-score-stats-washing-machine.json"), MediaType.APPLICATION_JSON));
        // Active offers count, then the new price search: no product with a new offer, so no rank lookups.
        server.expect(times(2), requestTo(Matchers.startsWith(SEARCH)))
                .andRespond(withSuccess(page(0), MediaType.APPLICATION_JSON));

        stats.stats(Edition.FR_FR, "washing-machine", null);
        stats.stats(Edition.FR_FR, " washing-machine", " ");
        stats.stats(Edition.FR_FR, "washing-machine ", "");

        server.verify();
    }

    @Test
    void theUsageEventsFindTheCategoriesOfTheEditionInTheCacheTheToolsFill() {
        FrontApiClient client = context.getBean(FrontApiClient.class);
        CacheManager caches = context.getBean(CacheManager.class);

        client.categories(Edition.FR_BE);

        // Under the key the cache proxy computes: another key would empty the category of every event.
        assertThat(McpUsageRecorder.cachedCoveredCategories(caches, Edition.FR_BE)).contains("washing-machine");
        assertThat(McpUsageRecorder.cachedCoveredCategories(caches, Edition.FR_FR)).isEmpty();
        client.categories(Edition.FR_FR);
        assertThat(McpUsageRecorder.cachedCoveredCategories(caches, Edition.FR_FR)).contains("washing-machine");
    }

    @Test
    void aFrontApiFailureIsNotCached() {
        CategoryFilterService filters = context.getBean(CategoryFilterService.class);
        server.expect(once(), requestTo(Matchers.startsWith(SEARCH))).andRespond(withServerError());
        server.expect(once(), requestTo(Matchers.startsWith(SEARCH)))
                .andExpect(queryParam("pageSize", "1"))
                .andRespond(withSuccess(page(612), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> filters.describe(Edition.FR_FR, "washing-machine")).isInstanceOf(UnavailableException.class);
        assertThat(filters.describe(Edition.FR_FR, "washing-machine").categoryId()).isEqualTo("washing-machine");

        server.verify();
    }

    private static String page(long total) {
        return "{\"products\":{\"page\":{\"number\":0,\"size\":1,\"totalElements\":" + total + ",\"totalPages\":"
                + total + "},\"data\":[]},\"aggregations\":[]}";
    }

    private static String fixture(String name) {
        try {
            return new ClassPathResource("fixtures/" + name).getContentAsString(StandardCharsets.UTF_8);
        }
        catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /** The tool services with the cache configuration of the server, front-api mocked. */
    @Configuration(proxyBeanMethods = false)
    @EnableCaching
    static class CacheConfig {

        @Bean
        McpServerProperties properties() {
            McpServerProperties properties = new McpServerProperties();
            properties.setSiteBaseUrl("https://nudger.fr/");
            return properties;
        }

        @Bean
        RestClient.Builder frontApiBuilder() {
            return RestClient.builder().baseUrl(FRONT);
        }

        @Bean
        MockRestServiceServer server(RestClient.Builder frontApiBuilder) {
            return MockRestServiceServer.bindTo(frontApiBuilder).ignoreExpectOrder(true).build();
        }

        @Bean
        FrontApiClient frontApiClient(RestClient.Builder frontApiBuilder, MockRestServiceServer server,
                McpServerProperties properties) {
            return new FrontApiClient(frontApiBuilder.build(), properties);
        }

        @Bean
        CacheManager cacheManager() {
            CaffeineCacheManager manager = new CaffeineCacheManager("categories", "categoryDetails", "filterFields",
                    "categoriesStats", "categoryStats", "categoryFilters");
            manager.setCacheSpecification("maximumSize=200,expireAfterWrite=1h");
            return manager;
        }

        @Bean
        LinkService linkService(McpServerProperties properties) {
            return new LinkService(new Editions(properties));
        }

        @Bean
        CategoryCatalogService catalog(FrontApiClient frontApiClient, LinkService linkService) {
            return new CategoryCatalogService(frontApiClient, linkService);
        }

        @Bean
        CategoryFilterService filterService(FrontApiClient frontApiClient, CategoryCatalogService catalog) {
            return new CategoryFilterService(frontApiClient, catalog);
        }

        @Bean
        CategoryStatsService statsService(FrontApiClient frontApiClient, CategoryCatalogService catalog) {
            return new CategoryStatsService(frontApiClient, catalog,
                    Clock.fixed(Instant.parse("2026-11-28T10:00:00Z"), ZoneId.of("Europe/Paris")));
        }
    }
}
