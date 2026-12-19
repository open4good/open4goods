package org.open4goods.api.services.metriks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.open4goods.api.services.metriks.MetriksLiveTestSupport.service;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.api.dto.metriks.MetriksLiveResponse;
import org.open4goods.api.services.metriks.MetriksLiveTestSupport.FakeClicks;
import org.open4goods.api.services.metriks.MetriksLiveTestSupport.FakeNetwork;
import org.open4goods.api.services.metriks.MetriksLiveTestSupport.FakePlausible;
import org.open4goods.api.services.metriks.MetriksLiveTestSupport.MovableClock;
import org.open4goods.api.services.metriks.affiliation.AffiliationReportException;
import org.open4goods.api.services.metriks.affiliation.AffiliationReportStatus;
import org.open4goods.api.services.metriks.affiliation.AffiliationReportTransaction;
import org.open4goods.api.services.metriks.plausible.PlausibleException;
import org.open4goods.api.services.metriks.plausible.PlausibleStatsClient;
import org.slf4j.LoggerFactory;

import com.sun.net.httpserver.HttpServer;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import tools.jackson.databind.ObjectMapper;

/**
 * Shows that no credential reaches a source message, the serialised {@code GET /api/metriks/live} response or a log
 * line, even when a source echoes it in its error (Plausible key, network secrets, Elasticsearch address).
 */
class MetriksLiveSecretLeakTest {

    private static final String PLAUSIBLE_KEY = "PLAUSIBLESECRET0123456789";
    private static final String AWIN_TOKEN = "AWINSECRET0123456789";
    private static final String EFFILIATION_KEY = "EFFISECRET0123456789";
    private static final String ES_PASSWORD = "ESSECRET0123456789";
    private static final List<String> SECRETS = List.of(PLAUSIBLE_KEY, AWIN_TOKEN, EFFILIATION_KEY, ES_PASSWORD);

    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final MovableClock clock = new MovableClock("2026-10-26T08:00:00Z");
    private final FakeClicks clicks = new FakeClicks();
    private final FakeNetwork awin = new FakeNetwork("awin");
    private final FakeNetwork effiliation = new FakeNetwork("effiliation");
    private Logger root;
    private Level previousLevel;
    private HttpServer server;

    @BeforeEach
    void captureLogs() {
        root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        previousLevel = root.getLevel();
        root.setLevel(Level.TRACE);
        ((Logger) LoggerFactory.getLogger("org.open4goods")).setLevel(Level.TRACE);
        appender.start();
        root.addAppender(appender);
        // The networks and Elasticsearch echo their secrets in their failures.
        awin.secrets = List.of(AWIN_TOKEN);
        awin.failure = new AffiliationReportException("Awin : HTTP 401 invalid token " + AWIN_TOKEN);
        effiliation.secrets = List.of(EFFILIATION_KEY);
        effiliation.crash = new IllegalStateException("GET https://api.effinity.fr/apiv3/" + EFFILIATION_KEY);
        clicks.failure = new IllegalStateException("http://elastic:" + ES_PASSWORD + "@localhost:9200");
    }

    @AfterEach
    void releaseLogs() {
        root.detachAppender(appender);
        root.setLevel(previousLevel);
        ((Logger) LoggerFactory.getLogger("org.open4goods")).setLevel(Level.WARN);
        if (server != null) {
            server.stop(0);
        }
    }

    private void assertNoSecret(MetriksLiveResponse response) {
        assertNoSecretText(response);
        // Every source failed, and was logged.
        assertThat(response.sources()).filteredOn(source -> !"disabled".equals(source.status()))
                .allSatisfy(source -> assertThat(source.status()).isEqualTo("error"));
        assertThat(appender.list).isNotEmpty();
    }

    private void assertNoSecretText(MetriksLiveResponse response) {
        List<String> texts = new ArrayList<>();
        response.sources().forEach(source -> texts.add(String.valueOf(source.message())));
        texts.add(new ObjectMapper().writeValueAsString(response));
        for (ILoggingEvent log : appender.list) {
            texts.add(log.getFormattedMessage());
            if (log.getThrowableProxy() != null) {
                texts.add(ThrowableProxyUtil.asString(log.getThrowableProxy()));
            }
        }
        for (String text : texts) {
            for (String secret : SECRETS) {
                assertThat(text).doesNotContain(secret);
            }
        }
    }

    @Test
    void plausibleAnsweringTheKeyInItsErrorBody_neverReportsIt() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = ("{\"error\":\"Invalid API key " + PLAUSIBLE_KEY + "\"}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(401, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        PlausibleStatsClient plausible = new PlausibleStatsClient(
                "http://127.0.0.1:" + server.getAddress().getPort(), "nudger.fr", PLAUSIBLE_KEY);

        MetriksLiveResponse response = service(clock, plausible, clicks, Duration.ofSeconds(20), awin, effiliation)
                .live();

        assertNoSecret(response);
        assertThat(response.sources().get(0).message()).startsWith("Plausible : HTTP 401");
        assertThat(response.sources()).filteredOn(source -> "awin".equals(source.id()))
                .extracting(source -> source.message()).containsExactly("Awin : HTTP 401 invalid token ***");
    }

    @Test
    void plausibleFailuresEchoingTheKey_areScrubbedOrReducedToTheirType() {
        FakePlausible echoing = new FakePlausible(PLAUSIBLE_KEY);
        echoing.failure = new PlausibleException("Plausible : HTTP 401 " + PLAUSIBLE_KEY);
        FakePlausible crashing = new FakePlausible(PLAUSIBLE_KEY);
        crashing.crash = new IllegalStateException("Bearer " + PLAUSIBLE_KEY);

        assertNoSecret(service(clock, echoing, clicks, Duration.ofSeconds(5), awin, effiliation).live());
        assertNoSecret(service(clock, crashing, clicks, Duration.ofSeconds(5), awin, effiliation).live());
    }

    @Test
    void clickBreakdownAndLookupFailuresEchoingTheirAddress_areReducedToTheirType() {
        awin.failure = null;
        awin.transactions = List.of(new AffiliationReportTransaction(java.time.LocalDate.parse("2026-10-25"),
                AffiliationReportStatus.PENDING, new java.math.BigDecimal("1.00"), "EUR", "1", "Darty", "click-1"));
        clicks.failure = null;
        clicks.breakdownFailure = new IllegalStateException("http://elastic:" + ES_PASSWORD + "@localhost:9200");
        MetriksLiveResponse broken = service(clock, new FakePlausible(), clicks, Duration.ofSeconds(5), awin,
                effiliation).live();
        clicks.breakdownFailure = null;
        clicks.lookupFailure = new IllegalStateException("http://elastic:" + ES_PASSWORD + "@localhost:9200");
        MetriksLiveResponse lookup = service(clock, new FakePlausible(), clicks, Duration.ofSeconds(5), awin,
                effiliation).live();

        for (MetriksLiveResponse response : List.of(broken, lookup)) {
            assertNoSecretText(response);
            assertThat(response.sources()).filteredOn(source -> "clicks".equals(source.id()))
                    .extracting(source -> source.message())
                    .containsExactly("Clics indisponibles : Elasticsearch en erreur (IllegalStateException)");
        }
        assertThat(clicks.lookups).containsExactly(List.of("click-1"), List.of("click-1"));
        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                .anyMatch(log -> log.contains("clics des ventes en erreur"));
    }
}
