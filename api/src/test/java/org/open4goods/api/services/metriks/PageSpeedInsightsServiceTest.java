package org.open4goods.api.services.metriks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.ConnectException;
import java.net.http.HttpClient;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.open4goods.api.dto.metriks.MetriksEvent;

import tools.jackson.databind.ObjectMapper;

class PageSpeedInsightsServiceTest {

    private static final String API_KEY = "psi-secret-key";

    private static final String RESPONSE = """
            {"lighthouseResult":{"categories":{"performance":{"score":0.83}},
             "audits":{"largest-contentful-paint":{"numericValue":2400.4},
                       "cumulative-layout-shift":{"numericValue":0.05},
                       "total-blocking-time":{"numericValue":120}}},
             "loadingExperience":{"metrics":{"LARGEST_CONTENTFUL_PAINT_MS":{"percentile":2100},
                       "CUMULATIVE_LAYOUT_SHIFT_SCORE":{"percentile":8}}}}""";

    private PageSpeedInsightsService service(String key) {
        return new PageSpeedInsightsService(key, "https://nudger.fr/", List.of("/", "/blog"), "",
                HttpClient.newHttpClient());
    }

    @Test
    void parsesLabMetricsAndFieldDataWhenPresent() throws Exception {
        List<MetriksEvent> events = service("k").parse("home", "https://nudger.fr/", "2026-11-26T00:00:00Z",
                new ObjectMapper().readTree(RESPONSE));

        assertThat(events).extracting(MetriksEvent::getId).containsExactly("psi.home.performance", "psi.home.lcp",
                "psi.home.cls", "psi.home.tbt", "psi.home.field_lcp", "psi.home.field_cls");
        assertThat(events.get(0).getValue().doubleValue()).isEqualTo(83.0);
        assertThat(events.get(5).getValue().doubleValue()).isEqualTo(0.08);
        assertThat(events.get(0).getParams()).containsEntry("fieldData", true);
    }

    @Test
    void absentMetricIsAnErrorNotZero() throws Exception {
        List<MetriksEvent> events = service("k").parse("home", "https://nudger.fr/", "t",
                new ObjectMapper().readTree("{\"lighthouseResult\":{}}"));

        assertThat(events).hasSize(4).allSatisfy(e -> {
            assertThat(e.getStatus()).isEqualTo("error");
            assertThat(e.getValue()).isNull();
        });
    }

    @Test
    void withoutApiKeyNothingIsMeasuredAndTheSnapshotIsAnError() {
        PageSpeedInsightsService service = service("");

        assertThat(service.refresh()).singleElement().extracting(MetriksEvent::getStatus).isEqualTo("error");
        assertThat(service.latestEvents()).singleElement().satisfies(event -> {
            assertThat(event.getErrorMessage()).contains("api-key");
            assertThat(event.getUrl()).isNull();
        });
    }

    static Stream<Arguments> failures() {
        return Stream.of(
                Arguments.of(new IOException("connection reset"), "connection reset"),
                Arguments.of(new ConnectException(), "ConnectException"),
                Arguments.of(new IOException(" "), "IOException"),
                // Nested: the message of the exception caught, else its own class, never the cause's.
                Arguments.of(new IOException(null, new IllegalStateException("cause")), "IOException"),
                Arguments.of(new IOException("send failed", new ConnectException()), "send failed"),
                Arguments.of(new IOException(new IllegalStateException("GET ?key=" + API_KEY)),
                        "java.lang.IllegalStateException: GET ?key=[redacted]"),
                Arguments.of(new InterruptedException(), "PSI request interrupted"));
    }

    @ParameterizedTest
    @MethodSource("failures")
    void failedMeasureCarriesThePageUrlAndAReadableCauseWithoutTheApiKey(Exception failure, String message)
            throws Exception {
        HttpClient client = mock(HttpClient.class);
        when(client.send(any(), any())).thenThrow(failure);
        PageSpeedInsightsService service = new PageSpeedInsightsService(API_KEY, "https://nudger.fr/",
                List.of("/", "/blog"), "", client);

        List<MetriksEvent> events;
        try {
            events = service.refresh();
        } finally {
            // The service restores the interrupt flag: cleared for the next tests.
            assertThat(Thread.interrupted()).isEqualTo(failure instanceof InterruptedException);
        }

        assertThat(events).extracting(MetriksEvent::getUrl).containsExactly("https://nudger.fr/",
                "https://nudger.fr/blog");
        assertThat(events).allSatisfy(event -> {
            assertThat(event.getStatus()).isEqualTo("error");
            assertThat(event.getErrorMessage()).isEqualTo(message);
        });
        assertThat(new ObjectMapper().writeValueAsString(events)).doesNotContain(API_KEY);
    }

    @Test
    void urlIdFromPath() {
        assertThat(PageSpeedInsightsService.urlId("/")).isEqualTo("home");
        assertThat(PageSpeedInsightsService.urlId("/televiseurs/televiseur-55-pouces"))
                .isEqualTo("televiseurs_televiseur-55-pouces");
    }
}
