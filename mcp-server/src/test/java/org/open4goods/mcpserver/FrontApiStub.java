package org.open4goods.mcpserver;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.springframework.core.io.ClassPathResource;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A front-api answering over HTTP from the fixtures: the products by GTIN (404 otherwise), the washing-machine
 * category, two cards for its searches, and for the searches read for their counts and aggregations either empty pages
 * or, once {@link #measured(boolean)}, figures computed from the request. It keeps every request it gets.
 *
 * <p>For {@code edition=fr-BE} it does what front-api does (ADR 0025, amendment of 2026-12-26): only {@link #RATED} has
 * Belgian offers, and the products offered in France only stay in the lists and the counts, without offer, unless the
 * request filters on {@code offersCount}.</p>
 */
final class FrontApiStub implements AutoCloseable {

    static final String RATED = "4242005321452";
    static final String NOT_RATED = "4242005999999";
    static final String UNCLASSIFIED = "3016661234567";
    static final String UNCOVERED_CATEGORY = "4242005777777";
    static final String HISENSE = "6901101830371";
    static final String NO_OFFER = "4242005000001";
    static final String UNKNOWN = "4242005000002";

    private static final String EMPTY_PAGE = "{\"products\":{\"page\":{\"totalElements\":0},\"data\":[]},"
            + "\"aggregations\":[]}";
    private static final String EMPTY_SEARCH = "{\"verticalGroups\":[],\"missingVerticalResults\":[],"
            + "\"accessoryResults\":[]}";

    private final HttpServer server;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private volatile boolean measured;

    private FrontApiStub(HttpServer server) {
        this.server = server;
        server.createContext("/", this::answer);
        server.start();
    }

    static FrontApiStub start() {
        try {
            return new FrontApiStub(HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0));
        }
        catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** @param measured whether {@code POST /products} gives a total, a product and the aggregations asked for */
    void measured(boolean measured) {
        this.measured = measured;
    }

    /** @return the requests received since the last call */
    List<Request> takeRequests() {
        List<Request> taken = new ArrayList<>(requests);
        requests.clear();
        return taken;
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void answer(HttpExchange exchange) throws IOException {
        String request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String path = exchange.getRequestURI().getPath();
        requests.add(new Request(exchange.getRequestMethod(), path, exchange.getRequestURI().getRawQuery(), request));
        boolean belgian = exchange.getRequestURI().getRawQuery().contains("edition=fr-BE");
        boolean franceOnly = !request.contains("\"offersCount\"");
        String body = switch (path) {
            case "/category" -> fixture("categories.json");
            case "/category/washing-machine" -> fixture("category-washing-machine.json");
            case "/category/washing-machine/impact-score-stats" -> fixture("impact-score-stats-washing-machine.json");
            case "/stats/categories" -> fixture("stats-categories.json");
            case "/products/fields/filters/washing-machine" -> fixture("fields-washing-machine.json");
            case "/products/cards" -> belgian ? belgianCards(franceOnly) : fixture("cards-washing-machine.json");
            case "/products" -> measured ? page(request, belgian, franceOnly) : EMPTY_PAGE;
            case "/products/search" -> request.contains("\"query\":\"vide") ? EMPTY_SEARCH
                    : belgian ? belgianSearch(franceOnly) : siteWideSearch();
            default -> belgian ? belgianProduct(path) : product(path);
        };
        byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(body == null ? 404 : 200, body == null ? -1 : bytes.length);
        if (body != null) {
            exchange.getResponseBody().write(bytes);
        }
        exchange.close();
    }

    /**
     * One product of the cards, a total, and one filled aggregation for each one asked for: 40 products, of which 12
     * have a Belgian offer, in the first bucket of each aggregation.
     */
    private String page(String request, boolean belgian, boolean franceOnly) {
        boolean offeredInBelgium = belgian && !franceOnly;
        ObjectNode page = (ObjectNode) jsonMapper.readTree("{\"products\":{\"page\":{\"totalElements\":"
                + (offeredInBelgium ? 12 : 40) + "}}}");
        ((ObjectNode) page.get("products")).putArray("data")
                .add(jsonMapper.readTree(belgian ? belgianCards(false) : fixture("cards-washing-machine.json"))
                        .path("products").path("data").get(0));
        ArrayNode aggregations = page.putArray("aggregations");
        JsonNode asked = request.isBlank() ? null : jsonMapper.readTree(request).path("aggs").path("aggs");
        if (asked != null) {
            asked.forEach(agg -> {
                String buckets = "range".equals(agg.path("type").asString())
                        ? "\"type\":\"range\",\"min\":4.0,\"max\":16.5,\"buckets\":[{\"key\":\"4.0\",\"to\":6.0,"
                                + "\"count\":12}" + (offeredInBelgium ? ""
                                        : ",{\"key\":\"16.0\",\"to\":18.0,\"count\":28}") + "]"
                        : "\"type\":\"terms\",\"buckets\":[{\"key\":\"NEW\",\"count\":"
                                + (offeredInBelgium ? "12}" : "31},{\"key\":\"OCCASION\",\"count\":9}") + "]";
                aggregations.add(jsonMapper.readTree("{\"name\":\"" + agg.path("name").asString() + "\"," + buckets
                        + "}"));
            });
        }
        return page.toString();
    }

    /**
     * A site-wide search across two rated categories, with a product without category apart.
     */
    private static String siteWideSearch() {
        String tv = "{\"gtin\":4242005321469,\"fullSlug\":\"/televiseurs/tv-x\",\"base\":{\"vertical\":\"tv\"},"
                + "\"names\":{\"displayName\":\"TV X 55\"},\"attributes\":{\"indexedAttributes\":{\"DIAGONALE_POUCES\":"
                + "{\"name\":\"Diagonale\",\"value\":\"55\",\"numericValue\":55.0}}},\"scores\":{\"scores\":{\"ECOSCORE\":"
                + "{\"value\":12.0}},\"impactScore\":{\"status\":\"RATED\",\"currentMethodologyVersion\":2,"
                + "\"position\":40,\"ratedCount\":900,\"betterThanPercent\":95,\"level\":\"excellent\"}},"
                + "\"offers\":{\"offersCount\":1,\"bestPrice\":{\"datasourceName\":\"darty.com\",\"condition\":\"NEW\","
                + "\"price\":499.0,\"affiliationToken\":\"H4sI%2Btv%3D\"}}}";
        return "{\"verticalGroups\":[{\"verticalId\":\"washing-machine\",\"results\":[{\"product\":"
                + fixture("product-rated.json") + ",\"score\":3.2}]},{\"verticalId\":\"tv\",\"results\":[{\"product\":"
                + tv + ",\"score\":2.1}]}],\"missingVerticalResults\":[{\"product\":" + fixture("product-not-covered.json")
                + ",\"score\":1.0}],\"accessoryResults\":[]}";
    }

    private static String product(String path) {
        return switch (path.replace("/products/", "")) {
            case RATED -> fixture("product-rated.json");
            case NOT_RATED -> fixture("product-not-rated.json");
            case UNCLASSIFIED -> fixture("product-not-covered.json");
            case UNCOVERED_CATEGORY -> fixture("product-uncovered-category.json");
            case HISENSE -> fixture("product-hisense.json");
            // Rated, without any offer nor history.
            case NO_OFFER -> "{\"gtin\":" + NO_OFFER + ",\"base\":{\"vertical\":\"washing-machine\"},"
                    + "\"scores\":{\"scores\":{\"ECOSCORE\":{\"value\":12.0}},\"impactScore\":{\"status\":\"RATED\","
                    + "\"currentMethodologyVersion\":2,\"methodologyVersion\":2}}}";
            default -> null;
        };
    }

    private String belgianProduct(String path) {
        String product = product(path);
        return product == null ? null : belgian(jsonMapper.readTree(product)).toString();
    }

    private String belgianCards(boolean franceOnly) {
        ObjectNode cards = (ObjectNode) jsonMapper.readTree(fixture("cards-washing-machine.json"));
        ArrayNode data = ((ObjectNode) cards.get("products")).putArray("data");
        jsonMapper.readTree(fixture("cards-washing-machine.json")).path("products").path("data").forEach(card -> {
            if (franceOnly || RATED.equals(card.path("gtin").asString())) {
                data.add(belgian(card));
            }
        });
        return cards.toString();
    }

    private String belgianSearch(boolean franceOnly) {
        JsonNode search = jsonMapper.readTree(siteWideSearch());
        search.path("verticalGroups").forEach(group -> belgianHits((ArrayNode) group.path("results"), franceOnly));
        belgianHits((ArrayNode) search.path("missingVerticalResults"), franceOnly);
        return search.toString();
    }

    private static void belgianHits(ArrayNode hits, boolean franceOnly) {
        hits.removeIf(hit -> !franceOnly && !RATED.equals(hit.path("product").path("gtin").asString()));
        hits.forEach(hit -> belgian(hit.path("product")));
    }

    /** Gives a product its Belgian offers: two for {@link #RATED}, one of a merchant in France, none for the others. */
    private static JsonNode belgian(JsonNode product) {
        ObjectNode offers = ((ObjectNode) product).putObject("offers");
        if (!RATED.equals(product.path("gtin").asString())) {
            offers.put("offersCount", 0);
            return product;
        }
        offers.put("offersCount", 3);
        ArrayNode offersNew = offers.putObject("offersByCondition").putArray("NEW");
        belgianOffer(offersNew.addObject(), "marchand.be", "NEW", 529.0);
        belgianOffer(offersNew.addObject(), "marchand.fr", "NEW", 539.0).put("homeMarket", "FR");
        belgianOffer(((ObjectNode) offers.get("offersByCondition")).putArray("OCCASION").addObject(), "occasion.be",
                "OCCASION", 399.0);
        belgianOffer(offers.putObject("bestNewOffer"), "marchand.be", "NEW", 529.0);
        return product;
    }

    private static ObjectNode belgianOffer(ObjectNode offer, String merchant, String condition, double price) {
        return offer.put("datasourceName", merchant).put("condition", condition).put("price", price)
                .put("currency", "EUR").put("url", "/contrib/" + merchant).put("affiliationToken", merchant);
    }

    static String fixture(String name) {
        try {
            return new ClassPathResource("fixtures/" + name).getContentAsString(StandardCharsets.UTF_8);
        }
        catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * One request received.
     *
     * @param method HTTP method
     * @param path   path
     * @param query  raw query string, possibly {@code null}
     * @param body   body, empty for a GET
     */
    record Request(String method, String path, String query, String body) {
    }
}
