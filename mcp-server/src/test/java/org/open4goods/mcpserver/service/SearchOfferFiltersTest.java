package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.client.FrontApiClient;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.AggregationBucket;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.AggregationResult;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.dto.ToolInputs.SearchQuery;
import org.open4goods.mcpserver.dto.ToolResults.NotCoveredProduct;
import org.open4goods.mcpserver.dto.ToolResults.OfferView;
import org.open4goods.mcpserver.dto.ToolResults.ProductSummary;
import org.open4goods.mcpserver.dto.ToolResults.SearchResult;
import org.open4goods.mcpserver.edition.Edition;
import org.open4goods.mcpserver.edition.Editions;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * {@code search_products} checks {@code maxPrice}, {@code condition} and the active offer on the offer it shows, never
 * on the index alone. The fixtures replay what beta answered on 2026-11-29 (GTINs and shown prices of the report),
 * hand-written in the card format of {@code POST /products/cards}: front-api filters and sorts on the indexed cheapest
 * offer of any condition, older than two days ones included, and shows the offers of the last two days only.
 */
class SearchOfferFiltersTest {

    private static final String FRONT = "http://front";
    private static final String CARDS = FRONT + "/products/cards?verticalId=";
    private static final String COUNT = FRONT + "/products?verticalId=";

    private MockRestServiceServer server;
    private EcoProductService service;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(FRONT);
        server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        McpServerProperties properties = new McpServerProperties();
        properties.setSiteBaseUrl("https://nudger.fr");
        FrontApiClient client = new FrontApiClient(builder.build(), properties);
        LinkService links = new LinkService(new Editions(properties));
        CategoryCatalogService catalog = new CategoryCatalogService(client, links);
        service = new EcoProductService(client, catalog, new CategoryFilterService(client, catalog),
                new ProductViewMapper(links, properties), links,
                new Editions(properties), properties);
        server.expect(manyTimes(), requestTo(Matchers.startsWith(FRONT + "/category?")))
                .andRespond(withSuccess(fixture("categories-beta.json"), MediaType.APPLICATION_JSON));
    }

    @Test
    void aProductWhoseIndexedPriceIsStaleIsLeftOutWhenItsShownOffersExceedMaxPrice() {
        // The index kept an offer under 1200 for the LG: front-api's first cut lets it through.
        server.expect(requestTo(Matchers.startsWith(CARDS + "tv")))
                .andExpect(method(HttpMethod.POST))
                .andExpect(queryParam("pageNumber", "0"))
                .andExpect(content().json("""
                        {"sort":{"sorts":[{"field":"scores.ECOSCORE.value","order":"desc"}]},
                         "filters":{"filters":[{"field":"price.minPrice.price","operator":"range","max":1200.0},
                                               {"field":"offersCount","operator":"range","min":1.0}]}}
                        """, true))
                .andRespond(withSuccess(fixture("cards-tv-55-stale-price.json"), MediaType.APPLICATION_JSON));

        SearchResult result = service.search(Edition.FR_FR, new SearchQuery(null, "tv", "tv_55_inches", 1200.0, null, null, null,
                null, null, null, null), "claude");

        // Front-api's ImpactScore order, the LG removed and nothing reordered.
        assertThat(result.products()).extracting(ProductSummary::gtin)
                .containsExactly("8718863042123", "4548736154562");
        assertThat(result.products()).allSatisfy(product -> assertThat(product.bestOffer().price()).isLessThanOrEqualTo(1200.0));
        assertThat(result.subcategoryId()).isEqualTo("tv_55_inches");
        assertThat(result.note()).isEqualTo("1 produit(s) écarté(s) : plus d'offre active ou offre affichée au-dessus "
                + "de maxPrice.");
        server.verify();
    }

    @Test
    void conditionAndMaxPriceApplyToTheSameShownOffer() {
        server.expect(requestTo(Matchers.startsWith(CARDS + "smartphones")))
                .andExpect(content().json("""
                        {"sort":{"sorts":[{"field":"scores.ECOSCORE.value","order":"desc"}]},
                         "filters":{"filters":[{"field":"price.minPrice.price","operator":"range","max":300.0},
                                               {"field":"price.conditions","operator":"term","terms":["OCCASION","REFURBISHED"]},
                                               {"field":"offersCount","operator":"range","min":1.0}]}}
                        """, true))
                .andRespond(withSuccess(fixture("cards-smartphones-used-under-300.json"), MediaType.APPLICATION_JSON));

        SearchResult result = service.search(Edition.FR_FR, new SearchQuery(null, "smartphones", null, 300.0, "occasion", null, null,
                null, null, null, null), "claude");

        // The Crosscall's offer under 300 is new and its used one above; the Realme has no used offer at all.
        assertThat(result.products()).singleElement().satisfies(product -> {
            assertThat(product.gtin()).isEqualTo("8720254448011");
            assertThat(product.bestOffer().condition()).isEqualTo("occasion");
            assertThat(product.bestOffer().price()).isEqualTo(289.0);
            assertThat(product.bestOffer().merchant()).isEqualTo("backmarket.fr");
        });
        assertThat(result.note()).isEqualTo("2 produit(s) écarté(s) : plus d'offre active, pas d'offre d'occasion "
                + "affichée ou offre affichée au-dessus de maxPrice.");
        server.verify();
    }

    @Test
    void aProductWithoutActiveOfferIsLeftOutAndTheNextPageIsRead() {
        // limit 1: pages of 2. The first page holds products front-api shows without offer.
        server.expect(requestTo(Matchers.startsWith(CARDS + "dishwasher")))
                .andExpect(queryParam("pageNumber", "0"))
                .andExpect(queryParam("pageSize", "2"))
                .andRespond(withSuccess(page("product-dishwasher-medion-no-fresh-offer.json",
                        "product-dishwasher-45-no-capacity.json"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(Matchers.startsWith(CARDS + "dishwasher")))
                .andExpect(queryParam("pageNumber", "1"))
                .andExpect(queryParam("pageSize", "2"))
                .andRespond(withSuccess(page("product-dishwasher-linarie.json", "product-dishwasher-beko.json"),
                        MediaType.APPLICATION_JSON));

        SearchResult result = service.search(Edition.FR_FR, new SearchQuery(null, "dishwasher", null, null, null, null, 1, null,
                null, null, null), "claude");

        assertThat(result.products()).extracting(ProductSummary::gtin).containsExactly("0684910432559");
        assertThat(result.products().getFirst().offersCount()).isPositive();
        assertThat(result.note()).isEqualTo("2 produit(s) écarté(s) : plus d'offre active.");
        server.verify();
    }

    @Test
    void activeOffersOnlyFalseAddsNoProductWithoutOfferAndThreeFullPagesMakeAPartialList() {
        // Every page full of products without a shown offer: three pages at most, then a partial list.
        server.expect(times(3), requestTo(Matchers.startsWith(CARDS + "oven")))
                .andExpect(queryParam("pageSize", "2"))
                .andExpect(content().json("""
                        {"sort":{"sorts":[{"field":"scores.ECOSCORE.value","order":"desc"}]}}
                        """, true))
                .andRespond(withSuccess(fixture("cards-oven-pyrolysis-no-fresh-offer.json"), MediaType.APPLICATION_JSON));

        SearchResult result = service.search(Edition.FR_FR, new SearchQuery(null, "oven", "oven_pyrolysis", null, null, null, 1,
                null, null, false, null), "claude");

        assertThat(result.products()).isEmpty();
        assertThat(result.note()).isEqualTo("2 produit(s) écarté(s) : plus d'offre active. Liste partielle : aucun "
                + "produit conforme parmi les 6 premiers lus, d'autres produits conformes peuvent suivre. La recherche "
                + "Nudger ne liste que des produits ayant une offre active, même avec activeOffersOnly=false.");
        assertThat(result.disclosure()).isNull();
        server.verify();
    }

    @Test
    void aPriceRankingSortsTheShownPricesUpToAPriceNoUnreadProductUndercuts() {
        // limit 2: one page of 4 in the indexed order, then the count of the products indexed below the 2nd price.
        server.expect(requestTo(Matchers.startsWith(CARDS + "tv")))
                .andExpect(queryParam("pageSize", "4"))
                .andExpect(content().json("""
                        {"sort":{"sorts":[{"field":"price.minPrice.price","order":"asc"}]},
                         "filters":{"filters":[{"field":"price.minPrice.price","operator":"range","max":400.0},
                                               {"field":"offersCount","operator":"range","min":1.0}]}}
                        """, true))
                .andRespond(withSuccess(fixture("cards-tv-price-window.json"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(Matchers.startsWith(COUNT + "tv")))
                .andExpect(queryParam("include", FrontApiClient.COUNT_INCLUDE))
                .andExpect(queryParam("pageSize", "1"))
                .andExpect(content().json("""
                        {"aggs":{"aggs":[{"name":"indexedPrice","field":"price.minPrice.price","type":"range","step":%s}]},
                         "filters":{"filters":[{"field":"price.minPrice.price","operator":"range","max":400.0},
                                               {"field":"offersCount","operator":"range","min":1.0},
                                               {"field":"price.minPrice.price","operator":"range","max":136.85,
                                                "maxExclusive":true}]}}
                        """.formatted(136.85 / EcoProductService.PRICE_BOUND_BUCKETS), true))
                .andRespond(withSuccess(countPage(3, ""), MediaType.APPLICATION_JSON));

        SearchResult result = service.search(Edition.FR_FR, new SearchQuery(null, "tv", null, 400.0, null, "prix", 2, null, null,
                null, null), "claude");

        // Ascending shown price, equal prices by GTIN; the 3 products indexed below 136.85 were all read.
        assertThat(result.rankedBy()).isEqualTo("prix croissant");
        assertThat(result.products()).extracting(ProductSummary::gtin).containsExactly("4975769474866", "6942147483642");
        assertThat(result.products()).extracting(product -> product.bestOffer().price()).containsExactly(119.99, 136.85);
        assertThat(result.note()).isNull();
        server.verify();
    }

    @Test
    void aPriceRankingStopsWhereAnUnreadProductCouldBeCheaperAndSaysTheListIsPartial() {
        server.expect(requestTo(Matchers.startsWith(CARDS + "tv")))
                .andRespond(withSuccess(fixture("cards-tv-price-partial.json"), MediaType.APPLICATION_JSON));
        // 9 products indexed below 220 for 4 read: the histogram says up to where the 4 read are all of them.
        server.expect(requestTo(Matchers.startsWith(COUNT + "tv")))
                .andRespond(withSuccess(countPage(9, """
                        {"name":"indexedPrice","field":"price.minPrice.price","type":"range","buckets":[
                          {"key":"217.8","to":220.0,"count":3,"missing":false},
                          {"key":"198.0","to":200.2,"count":3,"missing":false},
                          {"key":"215.6","to":217.8,"count":3,"missing":false}],"min":198.5,"max":219.9}
                        """), MediaType.APPLICATION_JSON));

        SearchResult result = service.search(Edition.FR_FR, new SearchQuery(null, "tv", null, null, null, "price", 2, null, null,
                null, null), "claude");

        assertThat(result.products()).extracting(product -> product.bestOffer().price()).containsExactly(210.0);
        assertThat(result.note()).isEqualTo("Liste partielle : 4 produits lus ; aucun produit non lu n'a d'offre sous "
                + "215.6 €, d'autres produits conformes peuvent suivre au-delà.");
        server.verify();
    }

    @Test
    void aShortPageHoldsEveryProductSoThePriceRankingNeedsNoCount() {
        server.expect(requestTo(Matchers.startsWith(CARDS + "tv")))
                .andExpect(queryParam("pageSize", "10"))
                .andRespond(withSuccess(fixture("cards-tv-price-window.json"), MediaType.APPLICATION_JSON));
        server.expect(never(), requestTo(Matchers.startsWith(COUNT)));

        SearchResult result = service.search(Edition.FR_FR, new SearchQuery(null, "tv", null, null, null, "prix", null, null, null,
                null, null), "claude");

        assertThat(result.products()).extracting(product -> product.bestOffer().price())
                .containsExactly(119.99, 136.85, 136.85, 149.0);
        assertThat(result.products()).extracting(ProductSummary::gtin).startsWith("4975769474866", "6942147483642",
                "8435674780439");
        assertThat(result.note()).isNull();
        server.verify();
    }

    @Test
    void theHistogramBoundIsTheHighestBucketStartBelowWhichTheProductsReadAreAll() {
        List<AggregationBucket> buckets = List.of(new AggregationBucket("10.0", 11.0, 2L, false),
                new AggregationBucket("ES-UNKNOWN", null, 50L, true), new AggregationBucket("12.345", 13.0, 2L, false),
                new AggregationBucket("15.0", 16.0, 5L, false));

        AggregationResult histogram = new AggregationResult("p", null, "range", buckets, null, null);

        // 4 products lie below 15.0: all read when 4 were; down to the cent below 12.345 when 3 were.
        assertThat(EcoProductService.histogramBound(histogram, 4)).isEqualTo(15.0);
        assertThat(EcoProductService.histogramBound(histogram, 3)).isEqualTo(12.34);
        assertThat(EcoProductService.histogramBound(histogram, 1)).isEqualTo(10.0);
        assertThat(EcoProductService.histogramBound(null, 4)).isZero();
    }

    @Test
    void aSiteWideSearchChecksTheShownOfferOfEveryProductItLists() {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products/search")))
                .andExpect(content().json("""
                        {"query":"lave","pageNumber":0,"pageSize":5,
                         "filters":{"filters":[{"field":"price.minPrice.price","operator":"range","max":350.0},
                                               {"field":"offersCount","operator":"range","min":1.0}]}}
                        """, true))
                .andRespond(withSuccess("""
                        {"verticalGroups":[
                           {"verticalId":"washing-machine","results":[{"product":%s},{"product":%s}]},
                           {"verticalId":"dishwasher","results":[{"product":%s}]}],
                         "missingVerticalResults":[{"product":%s}],
                         "accessoryResults":[{"product":%s}]}
                        """.formatted(fixture("product-rated.json"), fixture("product-hisense.json"),
                        fixture("product-dishwasher-medion-no-fresh-offer.json"), fixture("product-not-covered.json"),
                        fixture("product-uncovered-category.json")), MediaType.APPLICATION_JSON));

        SearchResult result = service.search(Edition.FR_FR, new SearchQuery("lave", null, null, 350.0, null, null, null, null, null,
                null, null), "claude");

        // Relevance order kept: the Bosch shows 389 at best, the Medion no offer, the wine cooler 499.
        assertThat(result.products()).extracting(ProductSummary::gtin).containsExactly("6901101830371");
        assertThat(result.products().getFirst().bestOffer().price()).isEqualTo(339.99);
        assertThat(result.notCovered()).extracting("gtin").containsExactly("3016661234567");
        assertThat(result.note()).contains("2 produit(s) écarté(s) : plus d'offre active ou offre affichée au-dessus "
                + "de maxPrice.");
        server.verify();
    }

    @Test
    void aProductWithoutRatedCategoryShowsTheOfferOfTheConditionAskedAndNoneWithoutTrackedLink() {
        String mixed = """
                {"gtin":4548736132580,"base":{"vertical":null},"names":{"displayName":"Casque X"},
                 "offers":{"offersCount":2,"offersByCondition":{
                   "NEW":[{"datasourceName":"darty.com","condition":"NEW","price":249.99,"affiliationToken":"n"}],
                   "REFURBISHED":[{"datasourceName":"backmarket.fr","condition":"REFURBISHED","price":159.5,
                                   "affiliationToken":"r"}]}}}""";
        String untracked = """
                {"gtin":4548736132597,"base":{"vertical":null},"names":{"displayName":"Casque Y"},
                 "offers":{"offersCount":1,"bestPrice":{"datasourceName":"x.fr","condition":"NEW","price":10.0,
                                                        "url":"https://x.fr/casque-y"}}}""";
        server.expect(times(2), requestTo(Matchers.startsWith(FRONT + "/products/search")))
                .andRespond(withSuccess("{\"verticalGroups\":[],\"missingVerticalResults\":[{\"product\":" + mixed
                        + "},{\"product\":" + untracked + "}],\"accessoryResults\":[]}", MediaType.APPLICATION_JSON));

        SearchResult any = service.search(Edition.FR_FR, new SearchQuery("casque", null, null, null, null, null, null, null, null,
                null, null), "claude");
        SearchResult asNew = service.search(Edition.FR_FR, new SearchQuery("casque", null, null, null, "neuf", null, null, null, null,
                null, null), "claude");

        // Any condition: the cheapest offer, as get_product; an offer without tracked link is counted, never shown.
        assertThat(any.notCovered()).containsExactly(
                new NotCoveredProduct("4548736132580", "Casque X", 2,
                        new OfferView("backmarket.fr", "occasion", 159.5, null, null)),
                new NotCoveredProduct("4548736132597", "Casque Y", 1, null));
        assertThat(any.disclosure()).isNull();
        assertThat(asNew.notCovered()).containsExactly(new NotCoveredProduct("4548736132580", "Casque X", 2,
                new OfferView("darty.com", "neuf", 249.99, null, null)));
    }

    @Test
    void anOfferWithoutPriceIsNotTheBestOfferOfAProductWithoutCategory() {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products/search")))
                .andRespond(withSuccess("""
                        {"verticalGroups":[],"accessoryResults":[],"missingVerticalResults":[{"product":
                          {"gtin":4548736132580,"names":{"displayName":"Casque X"},"offers":{"offersCount":2,
                           "bestNewOffer":{"datasourceName":"darty.com","condition":"NEW","affiliationToken":"n"},
                           "offersByCondition":{
                             "NEW":[{"datasourceName":"darty.com","condition":"NEW","affiliationToken":"n"}],
                             "OCCASION":[{"datasourceName":"fnac.com","condition":"OCCASION","price":159.5,
                                          "affiliationToken":"o"}]}}}}]}
                        """, MediaType.APPLICATION_JSON));

        SearchResult result = service.search(Edition.FR_FR, new SearchQuery("casque", null, null, null, "neuf", null, null, null,
                null, null, null), "claude");

        assertThat(result.notCovered()).containsExactly(new NotCoveredProduct("4548736132580", "Casque X", 2, null));
    }

    /** {@code POST /products} answer of a count: its total and optional aggregations (JSON fragment). */
    private static String countPage(long total, String aggregations) {
        return "{\"products\":{\"page\":{\"number\":0,\"size\":1,\"totalElements\":" + total + "},\"data\":[]},"
                + "\"aggregations\":[" + aggregations + "]}";
    }

    private static String page(String... fixtures) {
        return "{\"products\":{\"data\":[" + String.join(",", Arrays.stream(fixtures).map(SearchOfferFiltersTest::fixture)
                .toList()) + "]}}";
    }

    private static String fixture(String name) {
        try {
            return new ClassPathResource("fixtures/" + name).getContentAsString(StandardCharsets.UTF_8);
        }
        catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
