package org.open4goods.api.services.metriks.plausible;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.api.services.metriks.plausible.PlausibleStatsClient.DayTotals;
import org.open4goods.api.services.metriks.plausible.PlausibleStatsClient.Ranked;
import org.open4goods.api.services.metriks.plausible.PlausibleStatsClient.Totals;

import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Tests {@link PlausibleStatsClient} against a simulated Stats API v2 served on the loopback interface: the real
 * Plausible instance is never called.
 */
class PlausibleStatsClientTest {

    private static final String KEY = "PLAUSIBLEKEY0123456789";
    private static final LocalDate START = LocalDate.of(2026, 12, 18);
    private static final LocalDate END = LocalDate.of(2026, 12, 20);

    private final ObjectMapper mapper = new ObjectMapper();
    private final List<JsonNode> bodies = new CopyOnWriteArrayList<>();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private volatile int status = 200;
    private volatile Function<JsonNode, String> answer = query -> "{\"results\":[],\"meta\":{}}";

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            paths.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
            JsonNode query = mapper.readTree(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            bodies.add(query);
            byte[] body = answer.apply(query).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private PlausibleStatsClient client(String key) {
        return new PlausibleStatsClient("http://127.0.0.1:" + server.getAddress().getPort() + "/", "nudger.fr", key,
                java.net.http.HttpClient.newHttpClient());
    }

    @Test
    void defaultBaseUrl_isTheSelfHostedInstance() {
        assertThat(PlausibleStatsClient.DEFAULT_BASE_URL).isEqualTo("https://plausible.nudger.fr");
    }

    @Test
    void aggregate_postsTheV2QueryWithTheBearerKey() throws Exception {
        answer = query -> "{\"results\":[{\"dimensions\":[],\"metrics\":[1078,1210,3400]}],\"meta\":{}}";

        Totals totals = client(KEY).aggregate(START, END);

        assertThat(totals).isEqualTo(new Totals(1078, 1210, 3400));
        assertThat(paths).containsExactly("POST /api/v2/query");
        assertThat(authorizations).containsExactly("Bearer " + KEY);
        JsonNode query = bodies.get(0);
        assertThat(query.get("site_id").asString()).isEqualTo("nudger.fr");
        assertThat(query.get("metrics").toString()).isEqualTo("[\"visitors\",\"visits\",\"pageviews\"]");
        assertThat(query.get("date_range").toString()).isEqualTo("[\"2026-12-18\",\"2026-12-20\"]");
        assertThat(query.has("dimensions")).isFalse();
    }

    @Test
    void aggregate_aPeriodWithoutEventIsARealZero() throws Exception {
        assertThat(client(KEY).aggregate(START, END)).isEqualTo(new Totals(0, 0, 0));
    }

    @Test
    void daily_asksTimeDayAndFillsTheDaysWithoutEvent() throws Exception {
        answer = query -> "{\"results\":[{\"dimensions\":[\"2026-12-18\"],\"metrics\":[10,12,30]},"
                + "{\"dimensions\":[\"2026-12-20\"],\"metrics\":[7,8,9]}],\"meta\":{}}";

        List<DayTotals> days = client(KEY).daily(START, END);

        assertThat(bodies.get(0).get("dimensions").toString()).isEqualTo("[\"time:day\"]");
        assertThat(days).containsExactly(
                new DayTotals(LocalDate.of(2026, 12, 18), new Totals(10, 12, 30)),
                new DayTotals(LocalDate.of(2026, 12, 19), new Totals(0, 0, 0)),
                new DayTotals(LocalDate.of(2026, 12, 20), new Totals(7, 8, 9)));
    }

    @Test
    void topSourcesAndPages_orderByVisitorsAndLimitTheRows() throws Exception {
        answer = query -> "{\"results\":[{\"dimensions\":[\"Google\"],\"metrics\":[50,60,70]},"
                + "{\"dimensions\":[\"Bing\"],\"metrics\":[5,6,7]}],\"meta\":{}}";

        List<Ranked> sources = client(KEY).topSources(START, END, 10);
        client(KEY).topPages(START, END, 20);

        assertThat(sources).containsExactly(new Ranked("Google", new Totals(50, 60, 70)),
                new Ranked("Bing", new Totals(5, 6, 7)));
        assertThat(bodies.get(0).get("dimensions").toString()).isEqualTo("[\"visit:source\"]");
        assertThat(bodies.get(0).get("order_by").toString()).isEqualTo("[[\"visitors\",\"desc\"]]");
        assertThat(bodies.get(0).get("pagination").get("limit").asInt()).isEqualTo(10);
        assertThat(bodies.get(1).get("dimensions").toString()).isEqualTo("[\"event:page\"]");
        assertThat(bodies.get(1).get("pagination").get("limit").asInt()).isEqualTo(20);
    }

    @Test
    void everyRead_leavesTheRobotAndTheOtherHostsOut_exceptTheRawOnes() throws Exception {
        PlausibleStatsClient client = client(KEY);
        client.aggregate(START, END);
        client.daily(START, END);
        client.topSources(START, END, 10);
        client.topPages(START, END, 20);

        assertThat(bodies).hasSize(4).allSatisfy(query -> assertThat(query.get("filters")).isEqualTo(mapper.readTree("""
                [["is", "event:hostname", ["nudger.fr"]],
                 ["not", ["and", [
                   ["is", "visit:source", ["Direct / None"]],
                   ["is", "visit:browser", ["Chrome"]],
                   ["is", "visit:os", ["Windows", "GNU/Linux", "Ubuntu"]],
                   ["is_not", "visit:country", ["FR", "BE", "CH", "LU", "CA", "MC"]]]]]]
                """)));

        bodies.clear();
        client.rawAggregate(START, END);
        client.rawDaily(START, END);

        assertThat(bodies).hasSize(2).allSatisfy(query -> assertThat(query.has("filters")).isFalse());
        assertThat(bodies.get(1).get("dimensions").toString()).isEqualTo("[\"time:day\"]");
    }

    @Test
    void missingKey_failsWithoutCallingPlausible() {
        PlausibleStatsClient client = client(" ");

        assertThat(client.missingCredentials()).containsExactly("metriks.plausible.api-key");
        assertThatThrownBy(() -> client.aggregate(START, END)).isInstanceOf(PlausibleException.class)
                .hasMessage("Credential manquant : metriks.plausible.api-key");
        assertThat(paths).isEmpty();
    }

    @Test
    void httpError_isAnErrorWithItsStatusNeverAZero() {
        status = 401;
        answer = query -> "{\"error\":\"bad key " + KEY + "\"}";

        assertThatThrownBy(() -> client(KEY).aggregate(START, END)).isInstanceOf(PlausibleException.class)
                .hasMessage("Plausible : HTTP 401 (agrégat)");
    }

    @Test
    void unreadableResponse_isAnError() {
        answer = query -> "{\"results\":[{\"dimensions\":[],\"metrics\":[\"x\"]}]}";
        assertThatThrownBy(() -> client(KEY).aggregate(START, END)).hasMessage("Plausible : réponse illisible (agrégat)");

        answer = query -> "<html>" + KEY + "</html>";
        assertThatThrownBy(() -> client(KEY).daily(START, END))
                .hasMessage("Plausible : réponse JSON illisible (série par jour)");

        answer = query -> "{\"meta\":{}}";
        assertThatThrownBy(() -> client(KEY).topPages(START, END, 20)).hasMessage("Plausible : réponse illisible (pages)");
    }

    @Test
    void noMessageCarriesTheKey() {
        List<String> messages = new ArrayList<>();
        status = 500;
        answer = query -> KEY;
        try {
            client(KEY).aggregate(START, END);
        } catch (PlausibleException e) {
            messages.add(e.getMessage());
        }
        server.stop(0);
        try {
            client(KEY).aggregate(START, END);
        } catch (PlausibleException e) {
            messages.add(e.getMessage());
        }
        assertThat(messages).hasSize(2).allSatisfy(message -> assertThat(message).doesNotContain(KEY));
        assertThat(client(KEY).secretValues()).containsExactly(KEY);
    }
}
