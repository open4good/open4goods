package org.open4goods.mcpserver.client;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Component;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/**
 * Times every front-api HTTP call ({@value #METRIC}, tags {@code operation} and {@code outcome}) and counts it in the
 * {@link FrontApiCallTracker} of the running tool call.
 *
 * <p>{@code operation} comes from a fixed table of the front-api paths the client calls, never from the raw path,
 * which holds GTINs and category ids: the tag set stays bounded. The time runs until front-api's status line and
 * headers are received; reading the body comes after.</p>
 */
@Component
public class FrontApiMetricsInterceptor implements ClientHttpRequestInterceptor {

    /** Timer of the front-api calls. */
    public static final String METRIC = "mcp.frontapi.calls";

    /** Operation of a path missing from the table. */
    public static final String OTHER_OPERATION = "other";

    /** Paths of {@link FrontApiClient}, most specific first, named like its operations. */
    private static final List<Operation> OPERATIONS = List.of(
            new Operation(HttpMethod.GET, ".*/category/[^/]+/impact-score-stats", "impactScoreStats"),
            new Operation(HttpMethod.GET, ".*/category/[^/]+", "category"),
            new Operation(HttpMethod.GET, ".*/category", "categories"),
            new Operation(HttpMethod.GET, ".*/products/fields/filters/[^/]+", "filterFields"),
            new Operation(HttpMethod.POST, ".*/products/search", "globalSearch"),
            new Operation(HttpMethod.POST, ".*/products", "searchProducts"),
            new Operation(HttpMethod.GET, ".*/products/[^/]+", "product"),
            new Operation(HttpMethod.GET, ".*/stats/categories", "categoriesStats"),
            new Operation(HttpMethod.GET, ".*/commercial-events", "commercialEvents"));

    private final MeterRegistry registry;

    /**
     * @param registry meter registry
     */
    public FrontApiMetricsInterceptor(MeterRegistry registry) {
        this.registry = registry;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        String operation = operation(request.getMethod(), request.getURI().getPath());
        long start = System.nanoTime();
        String outcome = Outcome.IO_ERROR;
        try {
            ClientHttpResponse response = execution.execute(request, body);
            outcome = Outcome.of(response.getStatusCode().value());
            return response;
        }
        finally {
            Timer.builder(METRIC)
                    .description("front-api HTTP calls of the MCP tools, until the response headers")
                    .tag("operation", operation)
                    .tag("outcome", outcome)
                    .register(registry)
                    .record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
            FrontApiCallTracker.record(Outcome.isFailure(outcome));
        }
    }

    /**
     * @param method HTTP method
     * @param path   request path
     * @return the operation name, or {@value #OTHER_OPERATION}
     */
    static String operation(HttpMethod method, String path) {
        if (path == null) {
            return OTHER_OPERATION;
        }
        return OPERATIONS.stream()
                .filter(operation -> operation.method().equals(method) && operation.path().matcher(path).matches())
                .map(Operation::name)
                .findFirst()
                .orElse(OTHER_OPERATION);
    }

    private record Operation(HttpMethod method, Pattern path, String name) {

        Operation(HttpMethod method, String path, String name) {
            this(method, Pattern.compile(path), name);
        }
    }

    /**
     * Outcome tag of a front-api call. A failure is front-api not doing its job (unreachable, unavailable, refusing
     * the token); a 404 or a 400 is an answer about the agent's input.
     */
    static final class Outcome {

        static final String OK = "ok";
        static final String NOT_FOUND = "not_found";
        static final String BAD_REQUEST = "bad_request";
        static final String AUTH_ERROR = "auth_error";
        static final String UNAVAILABLE = "unavailable";
        static final String IO_ERROR = "io_error";

        private Outcome() {
        }

        static String of(int status) {
            if (status < 400) {
                return OK;
            }
            if (status == 404) {
                return NOT_FOUND;
            }
            if (status == 401 || status == 403) {
                return AUTH_ERROR;
            }
            if (status == 429 || status >= 500) {
                return UNAVAILABLE;
            }
            return BAD_REQUEST;
        }

        static boolean isFailure(String outcome) {
            return AUTH_ERROR.equals(outcome) || UNAVAILABLE.equals(outcome) || IO_ERROR.equals(outcome);
        }
    }
}
