package org.open4goods.mcpserver.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.GlobalSearchRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ProductSearchRequest;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.edition.Edition;
import org.open4goods.mcpserver.exception.InvalidInputException;
import org.open4goods.mcpserver.exception.NotFoundException;
import org.open4goods.mcpserver.exception.UnavailableException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * front-api failures become the agent-facing error that tells the agent what to do, and the bulkhead caps the
 * concurrent calls.
 */
class FrontApiClientTest {

    private static final String FRONT = "http://front";

    @Test
    void anInputRefusedByFrontApiAsTooLargeIsAnInputErrorNotAnOutage() {
        for (HttpStatus status : new HttpStatus[] { HttpStatus.URI_TOO_LONG, HttpStatus.CONTENT_TOO_LARGE }) {
            Fixture fixture = new Fixture(new McpServerProperties());
            fixture.server.expect(requestTo(Matchers.startsWith(FRONT + "/products/search")))
                    .andRespond(withStatus(status));

            assertThatThrownBy(() -> fixture.client.globalSearch(Edition.FR_FR, new GlobalSearchRequest("x", null, null, 0, 5)))
                    .as("HTTP %s", status.value())
                    .isInstanceOf(InvalidInputException.class)
                    .hasMessage(InvalidInputException.REJECTED_BY_FRONT_API)
                    .hasMessageNotContaining("indisponible");
            fixture.server.verify();
        }
    }

    @Test
    void aMalformedRequestRejectedByFrontApiIsAnInternalErrorNotTheAgentsFault() {
        // mcp-server builds every parameter front-api validates: a 400 or 422 is a contract bug on our side.
        for (HttpStatus status : new HttpStatus[] { HttpStatus.BAD_REQUEST, HttpStatus.UNPROCESSABLE_CONTENT }) {
            Fixture fixture = new Fixture(new McpServerProperties());
            fixture.server.expect(requestTo(Matchers.startsWith(FRONT + "/products/search")))
                    .andRespond(withStatus(status));

            assertThatThrownBy(() -> fixture.client.globalSearch(Edition.FR_FR, new GlobalSearchRequest("x", null, null, 0, 5)))
                    .as("HTTP %s", status.value())
                    .isInstanceOf(UnavailableException.class)
                    .hasMessage(UnavailableException.INTERNAL);
            fixture.server.verify();
        }
    }

    @Test
    void notFoundUnavailableAndConfigurationErrorsAreToldApart() {
        McpServerProperties properties = new McpServerProperties();
        Fixture fixture = new Fixture(properties);
        fixture.server.expect(requestTo(Matchers.startsWith(FRONT + "/products?verticalId=nowhere")))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        fixture.server.expect(requestTo(Matchers.startsWith(FRONT + "/products/12345678?")))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        fixture.server.expect(requestTo(Matchers.startsWith(FRONT + "/products/87654321?")))
                .andRespond(withStatus(HttpStatus.URI_TOO_LONG));
        fixture.server.expect(requestTo(Matchers.startsWith(FRONT + "/stats/categories")))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));
        fixture.server.expect(requestTo(Matchers.startsWith(FRONT + "/products/search")))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        fixture.server.expect(requestTo(Matchers.startsWith(FRONT + "/products/search")))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        fixture.server.expect(requestTo(Matchers.startsWith(FRONT + "/products/search")))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));

        assertThatThrownBy(() -> fixture.client.searchProducts(Edition.FR_FR, "nowhere", null, new ProductSearchRequest(null, null),
                FrontApiClient.COUNT_INCLUDE, 0, 1)).isInstanceOf(NotFoundException.class);
        // The lookups keep "unknown" as an empty result; a size refusal stays an input error.
        assertThat(fixture.client.product(Edition.FR_FR, 12345678L)).isEmpty();
        assertThatThrownBy(() -> fixture.client.product(Edition.FR_FR, 87654321L)).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> fixture.client.categoriesStats(Edition.FR_FR)).isInstanceOf(UnavailableException.class)
                .hasMessage(UnavailableException.UNAVAILABLE);
        for (int call = 0; call < 3; call++) {
            assertThatThrownBy(() -> fixture.client.globalSearch(Edition.FR_FR, new GlobalSearchRequest("x", null, null, 0, 5)))
                    .isInstanceOf(UnavailableException.class)
                    .hasMessage(UnavailableException.UNAVAILABLE);
        }
        fixture.server.verify();
    }

    @Test
    void theQueryIsSentAsAValueNotAsAUriTemplate() {
        Fixture fixture = new Fixture(new McpServerProperties());
        fixture.server.expect(requestTo(Matchers.containsString("&query=%7Bx%7D%20a%2Bb")))
                .andRespond(withSuccess("{\"products\":{\"data\":[]}}", MediaType.APPLICATION_JSON));

        assertThat(fixture.client.searchInCategory(Edition.FR_FR, "tv", "{x} a+b", new ProductSearchRequest(null, null), 5)).isEmpty();
        fixture.server.verify();
    }

    @Test
    @Timeout(10)
    void theBulkheadFailsFastWhenEveryPermitIsTaken() throws Exception {
        McpServerProperties properties = new McpServerProperties();
        properties.getBulkhead().setMaxConcurrentCalls(1);
        properties.getBulkhead().setAcquireTimeout(Duration.ofMillis(100));
        Fixture fixture = new Fixture(properties);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        fixture.server.expect(once(), requestTo(Matchers.startsWith(FRONT + "/products/search")))
                .andRespond(request -> {
                    entered.countDown();
                    try {
                        release.await(5, TimeUnit.SECONDS);
                    }
                    catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IOException(exception);
                    }
                    return withSuccess("{}", MediaType.APPLICATION_JSON).createResponse(request);
                });
        try {
            CompletableFuture<?> first = CompletableFuture.runAsync(
                    () -> fixture.client.globalSearch(Edition.FR_FR, new GlobalSearchRequest("x", null, null, 0, 5)));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

            long start = System.nanoTime();
            assertThatThrownBy(() -> fixture.client.globalSearch(Edition.FR_FR, new GlobalSearchRequest("y", null, null, 0, 5)))
                    .isInstanceOf(UnavailableException.class)
                    .hasMessage("Nudger est très sollicité, réessaie dans une minute.");
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));

            release.countDown();
            first.get(5, TimeUnit.SECONDS);
        }
        finally {
            release.countDown();
        }
        // Only the first call reached front-api, and its permit came back.
        fixture.server.verify();
        fixture.server.reset();
        fixture.server.expect(requestTo(Matchers.startsWith(FRONT + "/products/search")))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        fixture.client.globalSearch(Edition.FR_FR, new GlobalSearchRequest("z", null, null, 0, 5));
        fixture.server.verify();
    }

    /** A client bound to a mock front-api. */
    private static final class Fixture {

        private final MockRestServiceServer server;
        private final FrontApiClient client;

        private Fixture(McpServerProperties properties) {
            RestClient.Builder builder = RestClient.builder().baseUrl(FRONT);
            this.server = MockRestServiceServer.bindTo(builder).build();
            this.client = new FrontApiClient(builder.build(), properties);
        }
    }
}
