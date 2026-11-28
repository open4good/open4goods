package org.open4goods.mcpserver.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServiceUnavailable;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * Times front-api calls under a bounded operation name, with their outcome.
 */
class FrontApiMetricsInterceptorTest {

    private static final String FRONT = "http://front-api.test";

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private MockRestServiceServer server;
    private RestClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(FRONT)
                .requestInterceptor(new FrontApiMetricsInterceptor(registry));
        server = MockRestServiceServer.bindTo(builder).build();
        client = builder.build();
    }

    @Test
    void operationsComeFromAFixedTableNeverFromTheRawPath() {
        assertThat(FrontApiMetricsInterceptor.operation(HttpMethod.GET, "/category")).isEqualTo("categories");
        assertThat(FrontApiMetricsInterceptor.operation(HttpMethod.GET, "/category/tv")).isEqualTo("category");
        assertThat(FrontApiMetricsInterceptor.operation(HttpMethod.GET, "/category/tv/impact-score-stats"))
                .isEqualTo("impactScoreStats");
        assertThat(FrontApiMetricsInterceptor.operation(HttpMethod.GET, "/products/4242005321452")).isEqualTo("product");
        assertThat(FrontApiMetricsInterceptor.operation(HttpMethod.POST, "/products")).isEqualTo("searchProducts");
        assertThat(FrontApiMetricsInterceptor.operation(HttpMethod.POST, "/products/search")).isEqualTo("globalSearch");
        assertThat(FrontApiMetricsInterceptor.operation(HttpMethod.GET, "/products/fields/filters/tv"))
                .isEqualTo("filterFields");
        assertThat(FrontApiMetricsInterceptor.operation(HttpMethod.GET, "/stats/categories")).isEqualTo("categoriesStats");
        assertThat(FrontApiMetricsInterceptor.operation(HttpMethod.GET, "/commercial-events")).isEqualTo("other");
        assertThat(FrontApiMetricsInterceptor.operation(HttpMethod.GET, "/products/1/../../admin")).isEqualTo("other");
        assertThat(FrontApiMetricsInterceptor.operation(HttpMethod.DELETE, "/products/1")).isEqualTo("other");
    }

    @Test
    void eachAnswerIsTimedWithItsOutcome() {
        server.expect(requestTo(FRONT + "/products/1")).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(FRONT + "/products/2")).andRespond(withResourceNotFound());
        server.expect(requestTo(FRONT + "/stats/categories")).andRespond(withServiceUnavailable());

        client.get().uri("/products/{gtin}", 1).retrieve().toBodilessEntity();
        assertThatThrownBy(() -> client.get().uri("/products/{gtin}", 2).retrieve().toBodilessEntity())
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> client.get().uri("/stats/categories").retrieve().toBodilessEntity())
                .isInstanceOf(HttpServerErrorException.class);

        assertThat(timerCount("product", "ok")).isEqualTo(1);
        assertThat(timerCount("product", "not_found")).isEqualTo(1);
        assertThat(timerCount("categoriesStats", "unavailable")).isEqualTo(1);
    }

    private long timerCount(String operation, String outcome) {
        return registry.get(FrontApiMetricsInterceptor.METRIC).tag("operation", operation).tag("outcome", outcome)
                .timer().count();
    }
}
