package org.open4goods.api.services.metriks.affiliation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.open4goods.api.services.metriks.affiliation.AffiliationTestSupport.CLOCK;
import static org.open4goods.api.services.metriks.affiliation.AffiliationTestSupport.response;

import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.api.dto.metriks.MetriksEvent;
import org.open4goods.api.services.metriks.affiliation.AffiliationTestSupport.FakeHttp;
import org.open4goods.model.localization.Market;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import tools.jackson.databind.ObjectMapper;

/**
 * Shows that no credential reaches a Metriks {@code errorMessage}, the serialised response or a log line, even when
 * the network echoes it in an error body, when a lower-level exception carries the request URL (the Effiliation key
 * travels in the query string) or when a status value happens to contain it.
 */
class AffiliationSecretLeakTest {

    private static final String AWIN_TOKEN = "AWINSECRET0123456789";
    private static final String EFFILIATION_KEY = "EFFISECRET0123456789";
    private static final String KWANKO_TOKEN = "KWANKOSECRET0123456789";
    private static final String TRADETRACKER_PASSPHRASE = "TTSECRET0123456789";
    private static final String MATERIELNET_LOGIN = "MNLOGIN0123456789@example.com";
    private static final String MATERIELNET_PASSWORD = "MNSECRET0123456789";
    private static final String TIMEONE_PARTNER = "TOPARTNER0123456789";
    private static final String TIMEONE_KEY = "TOKEY0123456789";
    private static final List<String> SECRETS = List.of(TIMEONE_PARTNER, TIMEONE_KEY, AWIN_TOKEN, EFFILIATION_KEY, KWANKO_TOKEN, TRADETRACKER_PASSPHRASE,
            MATERIELNET_LOGIN, MATERIELNET_PASSWORD);
    private static final String EFFILIATION_URL =
            "https://api.effinity.fr/apiv3/" + EFFILIATION_KEY + "/publisher/conversions?start=2026-10-01";

    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private Logger root;
    private Level previousLevel;

    @BeforeEach
    void captureLogs() {
        root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        previousLevel = root.getLevel();
        root.setLevel(Level.TRACE);
        ((Logger) LoggerFactory.getLogger("org.open4goods")).setLevel(Level.TRACE);
        appender.start();
        root.addAppender(appender);
    }

    @AfterEach
    void releaseLogs() {
        root.detachAppender(appender);
        root.setLevel(previousLevel);
        ((Logger) LoggerFactory.getLogger("org.open4goods")).setLevel(Level.WARN);
    }

    private List<MetriksEvent> collect(AffiliationReportClient... clients) {
        return new AffiliationMetriksService(List.of(clients), AffiliationTestSupport.noClicks(), CLOCK).collectEvents();
    }

    private void assertNoSecret(List<MetriksEvent> events) {
        List<String> texts = new ArrayList<>();
        events.forEach(event -> texts.add(String.valueOf(event.getErrorMessage())));
        texts.add(new ObjectMapper().writeValueAsString(events));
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
        // The failures were reported, and logged.
        assertThat(events).anyMatch(event -> "error".equals(event.getStatus()));
        assertThat(appender.list).isNotEmpty();
    }

    @Test
    void httpErrorBodiesEchoingTheSecretsAreNeverReported() {
        List<MetriksEvent> events = collect(
                new AwinReportClient("100000", AWIN_TOKEN, new FakeHttp(request -> response(401,
                        "{\"error\":\"invalid token " + AWIN_TOKEN + "\"}")).client),
                new EffiliationReportClient(EFFILIATION_KEY, new FakeHttp(request -> response(500,
                        "Fatal error while processing " + EFFILIATION_URL)).client));

        assertNoSecret(events);
        assertThat(events.get(0).getErrorMessage()).isEqualTo("Awin : HTTP 401 (transactions)");
    }

    @Test
    void lowerLevelExceptionsCarryingTheUrlAreNeverReported() {
        List<MetriksEvent> events = collect(
                new EffiliationReportClient(EFFILIATION_KEY, new FakeHttp(request -> {
                    throw new IOException("HTTP/1.1 header parser received no bytes from " + EFFILIATION_URL);
                }).client),
                new AwinReportClient("100000", AWIN_TOKEN, new FakeHttp(request -> {
                    throw new IllegalArgumentException("Bearer " + AWIN_TOKEN);
                }).client));

        assertNoSecret(events);
    }

    @Test
    void unreadableResponsesContainingTheSecretAreNeverReported() {
        List<MetriksEvent> events = collect(
                new EffiliationReportClient(EFFILIATION_KEY, new FakeHttp(request -> response(200,
                        "<html>" + EFFILIATION_URL + "</html>")).client),
                new AwinReportClient("100000", AWIN_TOKEN, new FakeHttp(request -> response(200,
                        "<html>" + AWIN_TOKEN + "</html>")).client));

        assertNoSecret(events);
    }

    @Test
    void aStatusValueEchoingTheSecretIsScrubbed() {
        List<MetriksEvent> events = collect(new EffiliationReportClient(EFFILIATION_KEY, new FakeHttp(request -> response(200,
                "{\"conversions\":[{\"status\":\"" + EFFILIATION_KEY + "\",\"conversionDate\":\"2026-10-16T09:00:00\","
                        + "\"commissionAmount\":1}]}")).client));

        assertNoSecret(events);
        assertThat(events.get(0).getErrorMessage()).isEqualTo("Effiliation : statut inconnu : ***");
    }

    @Test
    void kwankoTokenIsNeverReported() {
        List<MetriksEvent> events = collect(
                new KwankoReportClient(KWANKO_TOKEN, new FakeHttp(request -> response(401,
                        "{\"error\":\"invalid token " + KWANKO_TOKEN + "\"}")).client),
                new KwankoReportClient(KWANKO_TOKEN, new FakeHttp(request -> {
                    throw new IOException("failure Bearer " + KWANKO_TOKEN);
                }).client),
                new KwankoReportClient(KWANKO_TOKEN, new FakeHttp(request -> response(200,
                        "{\"conversions\":[{\"state\":\"" + KWANKO_TOKEN + "\","
                                + "\"completed_at\":\"2026-10-16T09:00:00+00:00\"}]}")).client));

        assertNoSecret(events);
        assertThat(events.get(0).getErrorMessage()).isEqualTo("Kwanko : HTTP 401 (conversions)");
    }

    @Test
    void tradeTrackerPassphraseIsNeverReported() {
        String fault = "<Envelope><Body><Fault><faultstring>bad " + TRADETRACKER_PASSPHRASE
                + "</faultstring></Fault></Body></Envelope>";
        List<MetriksEvent> events = collect(
                new TradeTrackerReportClient("4321", TRADETRACKER_PASSPHRASE, Market.FR, new FakeHttp(request -> response(401,
                        "denied " + TRADETRACKER_PASSPHRASE)).client),
                new TradeTrackerReportClient("4321", TRADETRACKER_PASSPHRASE, Market.FR, new FakeHttp(request -> {
                    throw new IOException("failure " + TRADETRACKER_PASSPHRASE);
                }).client),
                new TradeTrackerReportClient("4321", TRADETRACKER_PASSPHRASE, Market.FR,
                        new FakeHttp(request -> response(200, fault)).client));

        assertNoSecret(events);
        assertThat(events.get(0).getErrorMessage()).isEqualTo("TradeTracker : HTTP 401 (authenticate)");
    }

    @Test
    void materielNetLoginAndPasswordAreNeverReported() {
        String refused = "{\"success\":\"N\",\"message\":\"Invalid login " + MATERIELNET_LOGIN + " / "
                + MATERIELNET_PASSWORD + "\"}";
        String ok = "{\"fields\":[[\"S\",\"s1\",null,null]],\"success\":\"Y\"}";
        List<MetriksEvent> events = collect(
                new MaterielNetReportClient(MATERIELNET_LOGIN, MATERIELNET_PASSWORD,
                        new FakeHttp(request -> response(401, "denied " + MATERIELNET_PASSWORD)).client),
                new MaterielNetReportClient(MATERIELNET_LOGIN, MATERIELNET_PASSWORD, new FakeHttp(request -> {
                    throw new IOException("failure " + MATERIELNET_PASSWORD);
                }).client),
                new MaterielNetReportClient(MATERIELNET_LOGIN, MATERIELNET_PASSWORD,
                        new FakeHttp(request -> response(200, refused)).client),
                new MaterielNetReportClient(MATERIELNET_LOGIN, MATERIELNET_PASSWORD, new FakeHttp(request -> response(200,
                        AffiliationTestSupport.body(request).contains("authenticate") ? ok
                                : "{\"e\":\"bad session for " + MATERIELNET_LOGIN + "\"}")).client),
                new MaterielNetReportClient(MATERIELNET_LOGIN, MATERIELNET_PASSWORD, new FakeHttp(request -> response(200,
                        AffiliationTestSupport.body(request).contains("authenticate") ? ok
                                : "{\"rows\":[[\"id\",\"commission\",\"dateinserted\",\"rstatus\",\"rtype\"],"
                                        + "[\"1\",\"1.00\",\"2026-10-16 09:00:00\",\"" + MATERIELNET_PASSWORD
                                        + "\",\"S\"]],\"count\":1}")).client));

        assertNoSecret(events);
        assertThat(events.get(0).getErrorMessage()).isEqualTo("Materiel.net : HTTP 401 (authenticate)");
    }

    @Test
    void timeOneKeyIsNeverReported() {
        Clock clock = Clock.systemUTC();
        String base = "https://api.example.test";
        String echoed = "<error>invalid key " + TIMEONE_KEY + " for " + TIMEONE_PARTNER + "</error>";
        List<AffiliationReportClient> clients = List.of(
                // network error path: the exception carries the full request URL
                new TimeOneReportClient(TIMEONE_PARTNER, TIMEONE_KEY, base, new FakeHttp(request -> {
                    throw new IOException("failure on " + request.uri());
                }).client, clock),
                // refused authentication, by status and by body
                new TimeOneReportClient(TIMEONE_PARTNER, TIMEONE_KEY, base,
                        new FakeHttp(request -> AffiliationTestSupport.bytes(403, "denied " + request.uri())).client, clock),
                new TimeOneReportClient(TIMEONE_PARTNER, TIMEONE_KEY, base,
                        new FakeHttp(request -> AffiliationTestSupport.bytes(200, echoed)).client, clock),
                // unreadable body, unknown status echoing the key, invalid base URL
                new TimeOneReportClient(TIMEONE_PARTNER, TIMEONE_KEY, base,
                        new FakeHttp(request -> AffiliationTestSupport.bytes(200, "<html>" + TIMEONE_KEY + "</html")).client, clock),
                new TimeOneReportClient(TIMEONE_PARTNER, TIMEONE_KEY, base,
                        new FakeHttp(request -> AffiliationTestSupport.bytes(200, "<r><sale><date>2026-10-16</date><status>" + TIMEONE_KEY
                                + "</status><commission>1</commission></sale></r>")).client, clock),
                new TimeOneReportClient(TIMEONE_PARTNER, TIMEONE_KEY, "http://bad host/" + TIMEONE_KEY,
                        new FakeHttp(request -> AffiliationTestSupport.bytes(200, "<r/>")).client, clock));

        List<MetriksEvent> events = new ArrayList<>();
        List<String> messages = new ArrayList<>();
        for (AffiliationReportClient client : clients) {
            List<MetriksEvent> one = collect(client);
            events.addAll(one);
            messages.add(one.get(0).getErrorMessage());
        }

        assertNoSecret(events);
        assertThat(messages).containsExactly("TimeOne : erreur réseau (subid, IOException)",
                "TimeOne : authentification refusée", "TimeOne : authentification refusée",
                "TimeOne : réponse XML illisible (subid)", "TimeOne : statuts inconnus : ***/type (absent) (1)",
                "TimeOne : URL de l'API invalide (metriks.affiliation.timeone.base-url)");
    }
}
