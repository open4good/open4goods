package org.open4goods.api.services.metriks.affiliation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.open4goods.api.services.metriks.affiliation.AffiliationTestSupport.bytes;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.net.http.HttpRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.open4goods.api.services.metriks.affiliation.AffiliationTestSupport.FakeHttp;

/**
 * Tests {@link TimeOneReportClient}.
 * <p>
 * HYPOTHESIS: TimeOne does not publish the schema of the API SubID response. {@link #SAMPLE} is an assumed shape
 * (a {@code sale} element per sale, with {@code date}, {@code status}, {@code commission}, {@code currency},
 * {@code programId}, {@code program} and {@code subid}); the real field names must be confirmed at the beta
 * activation. The request shape ({@code p}, {@code k}, {@code dd}, {@code df}) is the documented one.
 */
class TimeOneReportClientTest {

    private static final LocalDate START = LocalDate.of(2026, 9, 24);
    private static final LocalDate END = LocalDate.of(2026, 10, 21);
    private static final ZoneId ZONE = AffiliationMetriksService.ZONE;
    private static final String PARTNER = "12345";
    private static final String KEY = "fake-key-value";
    private static final String BASE = "https://api.example.test";

    /** ASSUMED response shape, see the class comment. */
    private static final String SAMPLE = """
            <?xml version="1.0" encoding="UTF-8"?>
            <subids>
              <sale><date>2026-10-21 10:00:00</date><status>validated</status><commission>6,50</commission>
                <currency>EUR</currency><programId>77</programId><program>Boutique A</program><subid>click-1</subid></sale>
              <sale><date>2026-10-16</date><status>pending</status><commission>1.40</commission>
                <programId>78</programId></sale>
              <sale><date>2026-10-19T09:00:00+02:00</date><status>refused</status><commission>5.00</commission>
                <programId>77</programId></sale>
              <sale><date>2026-09-20</date><status>validated</status><commission>9.00</commission></sale>
            </subids>""";

    /** A clock moved by the tests. */
    private static final class TestClock extends Clock {
        final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-10-22T08:00:00Z"));

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }

        void advance(Duration duration) {
            now.set(now.get().plus(duration));
        }
    }

    private static TimeOneReportClient client(FakeHttp http, TestClock clock) {
        return new TimeOneReportClient(PARTNER, KEY, BASE, http.client, clock);
    }

    @Test
    void fetchTransactions_readsSalesStatusesProgrammeAndSubId_inOneCall() throws Exception {
        FakeHttp http = new FakeHttp(request -> bytes(200, SAMPLE));

        List<AffiliationReportTransaction> transactions = client(http, new TestClock()).fetchTransactions(START, END, ZONE);

        assertThat(transactions).containsExactly(
                new AffiliationReportTransaction(LocalDate.of(2026, 10, 21), AffiliationReportStatus.VALIDATED,
                        new BigDecimal("6.50"), "EUR", "77", "Boutique A", "click-1"),
                new AffiliationReportTransaction(LocalDate.of(2026, 10, 16), AffiliationReportStatus.PENDING,
                        new BigDecimal("1.40"), "EUR", "78", null, null),
                new AffiliationReportTransaction(LocalDate.of(2026, 10, 19), AffiliationReportStatus.DECLINED,
                        new BigDecimal("5.00"), "EUR", "77", null, null));
        assertThat(http.requests).hasSize(1);
        HttpRequest request = http.requests.get(0);
        assertThat(request.method()).isEqualTo("GET");
        assertThat(request.uri().toString())
                .isEqualTo(BASE + "/subid.php?p=12345&k=fake-key-value&dd=2026-09-24&df=2026-10-21");
    }

    @Test
    void fetchTransactions_encodesTheParameters() throws Exception {
        FakeHttp http = new FakeHttp(request -> bytes(200, "<subids/>"));

        new TimeOneReportClient("a b", "k&x=1#", BASE + "/", http.client, new TestClock()).fetchTransactions(START, END, ZONE);

        assertThat(http.requests.get(0).uri().getRawQuery()).startsWith("p=a+b&k=k%26x%3D1%23&dd=");
        assertThat(http.requests.get(0).uri().getPath()).isEqualTo("/subid.php");
    }

    @Test
    void fetchTransactions_emptyResponseIsAnEmptyList() throws Exception {
        assertThat(client(new FakeHttp(request -> bytes(200, "<subids/>")), new TestClock())
                .fetchTransactions(START, END, ZONE)).isEmpty();
    }

    @Test
    void fetchTransactions_authenticationRefusedByStatusIsOneCallWithoutRetry() {
        for (int status : new int[] { 401, 403 }) {
            FakeHttp http = new FakeHttp(request -> bytes(status, "denied"));

            assertThatThrownBy(() -> client(http, new TestClock()).fetchTransactions(START, END, ZONE))
                    .isInstanceOf(AffiliationReportException.class).hasMessage("TimeOne : authentification refusée");
            assertThat(http.requests).hasSize(1);
        }
    }

    @Test
    void fetchTransactions_authenticationRefusedByBodyIsOneCallWithoutRetry() {
        FakeHttp http = new FakeHttp(request -> bytes(200, "<response><error>Invalid API key</error></response>"));

        assertThatThrownBy(() -> client(http, new TestClock()).fetchTransactions(START, END, ZONE))
                .isInstanceOf(AffiliationReportException.class).hasMessage("TimeOne : authentification refusée");
        assertThat(http.requests).hasSize(1);
    }

    @Test
    void fetchTransactions_anotherApiErrorIsReadableAndSecretFree() {
        FakeHttp http = new FakeHttp(request -> bytes(200, "<response><error>Quota " + KEY + "</error></response>"));

        assertThatThrownBy(() -> client(http, new TestClock()).fetchTransactions(START, END, ZONE))
                .hasMessage("TimeOne : erreur renvoyée par l'API (subid)");
    }

    @Test
    void fetchTransactions_aRefusedRequestOverTheLimitOrAnHtmlPageWithAnAuthorIsNotAnAuthenticationRefusal() {
        assertFailure("<response><error>Requête refusée : limite de 3 appels par 15 minutes</error></response>",
                "TimeOne : erreur renvoyée par l'API (subid)");
        assertFailure("<html><head><meta name=\"author\" content=\"x\"/></head><body>Maintenance</body></html>",
                "TimeOne : structure de réponse inattendue (aucune vente reconnue)");
        assertFailure("<html><head><meta name=\"author\" content=\"x\"></head><body>Maintenance</body></html>",
                "TimeOne : réponse XML illisible (subid)");
        assertFailure("Requête refusée : limite atteinte", "TimeOne : réponse XML illisible (subid)");
        assertFailure("<response><error>Unknown error from API</error></response>",
                "TimeOne : erreur renvoyée par l'API (subid)");
        assertFailure("<response><error>Invalid keyword in article</error></response>",
                "TimeOne : erreur renvoyée par l'API (subid)");
    }

    @Test
    void fetchTransactions_aPlainTextAuthenticationErrorIsARefusal() {
        assertFailure("Invalid API key", "TimeOne : authentification refusée");
        assertFailure("Clé API invalide", "TimeOne : authentification refusée");
        assertFailure("Access denied", "TimeOne : authentification refusée");
        assertFailure("Clé invalide", "TimeOne : authentification refusée");
        assertFailure("Clé inconnue", "TimeOne : authentification refusée");
        assertFailure("Accès refusé", "TimeOne : authentification refusée");
        assertFailure("INVALID_API_KEY", "TimeOne : authentification refusée");
        assertFailure("<response><error>unknown_partner</error></response>", "TimeOne : authentification refusée");
        assertFailure("<response><error>Partenaire inconnu</error></response>", "TimeOne : authentification refusée");
        assertFailure("<response><error>Invalid apiKey</error></response>", "TimeOne : authentification refusée");
        assertFailure("<response><error>Unknown partnerId</error></response>", "TimeOne : authentification refusée");
        assertFailure("<response><error>Clés invalides</error></response>", "TimeOne : authentification refusée");
    }

    @Test
    void fetchTransactions_appliesTheEncodingDeclaredByTheXmlProlog() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><subids><sale><date>2026-10-16</date>"
                + "<status>validé</status><commission>2.00</commission><program>Éco-Boutique é</program></sale></subids>";
        FakeHttp http = new FakeHttp(request -> bytes(200, xml.getBytes(StandardCharsets.ISO_8859_1)));

        assertThat(client(http, new TestClock()).fetchTransactions(START, END, ZONE)).containsExactly(
                new AffiliationReportTransaction(LocalDate.of(2026, 10, 16), AffiliationReportStatus.VALIDATED,
                        new BigDecimal("2.00"), "EUR", null, "Éco-Boutique é", null));
    }

    @Test
    void fetchTransactions_readsTheSubIdFromCb() throws Exception {
        FakeHttp http = new FakeHttp(request -> bytes(200, "<r><sale><date>2026-10-16</date><status>valid</status>"
                + "<commission>1</commission><cb>click-9</cb></sale></r>"));

        assertThat(client(http, new TestClock()).fetchTransactions(START, END, ZONE))
                .extracting(AffiliationReportTransaction::clickRef).containsExactly("click-9");
    }

    @Test
    void fetchTransactions_unreadableOrUnexpectedResponsesAreErrors() {
        assertFailure("not xml", "TimeOne : réponse XML illisible (subid)");
        assertFailure("<?xml version=\"1.0\"?><!DOCTYPE r [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><r>&x;</r>",
                "TimeOne : réponse XML illisible (subid)");
        assertFailure("<r><total>0</total></r>", "TimeOne : structure de réponse inattendue (aucune vente reconnue)");
        assertFailure("<r><sale><date>2026-10-16</date><status>1</status><commission>1</commission></sale></r>",
                "TimeOne : statuts inconnus : 1/type (absent) (1)");
        assertFailure("<r><sale><date>2026-10-16</date><commission>1</commission></sale></r>", "TimeOne : statut absent");
        assertFailure("<r><sale><date>2026-10-16</date><status>valid</status></sale></r>", "TimeOne : commission absente");
        assertFailure("<r><sale><date>2026-10-16</date><status>valid</status><commission>abc</commission></sale></r>",
                "TimeOne : montant illisible dans le champ commission");
        assertFailure("<r><sale><date>demain</date><status>valid</status><commission>1</commission></sale></r>",
                "TimeOne : date illisible : demain");
    }

    @Test
    void fetchTransactions_unknownStatusesListTheirPairsWithTypeAndCount_withoutAmountNorSubId() {
        StringBuilder xml = new StringBuilder("<subids>");
        for (int i = 0; i < 3; i++) {
            xml.append("<sale><date>2026-10-16</date><status>1</status><type>3</type><commission>12.34</commission>"
                    + "<cb>click-secret</cb></sale>");
        }
        xml.append("<sale><date>2026-10-17</date><statut>2</statut><type_action>3</type_action><commission>56.78</commission>"
                + "<subid>click-other</subid></sale>");
        xml.append("<sale><date>2026-10-18</date><status>validated</status><type>3</type><commission>1</commission></sale>");
        xml.append("<sale><date>2026-10-18</date><status>1</status><type>4</type><commission>9.99</commission></sale>");
        xml.append("</subids>");

        assertThatThrownBy(() -> client(new FakeHttp(request -> bytes(200, xml.toString())), new TestClock())
                .fetchTransactions(START, END, ZONE)).isInstanceOf(AffiliationReportException.class)
                .hasMessage("TimeOne : statuts inconnus : 1/type 3 (3), 2/type 3 (1), 1/type 4 (1)")
                .message().doesNotContain("12.34", "56.78", "9.99", "click", KEY, PARTNER);
    }

    @Test
    void fetchTransactions_aNoDataMessageIsAnEmptyList() throws Exception {
        for (String body : List.of("<message>Aucune donnée</message>", "<response><message>aucune DONNEE</message></response>",
                "<response><error>No data found</error></response>", "<r><erreur>Pas de données pour cette période</erreur></r>")) {
            assertThat(client(new FakeHttp(request -> bytes(200, body)), new TestClock()).fetchTransactions(START, END, ZONE))
                    .as(body).isEmpty();
        }
        assertFailure("<response><error>No database connection</error></response>",
                "TimeOne : erreur renvoyée par l'API (subid)");
        assertFailure("<response><message>Aucune donnée</message><error>Quota</error></response>",
                "TimeOne : erreur renvoyée par l'API (subid)");
    }

    @Test
    void fetchTransactions_anAuthenticationRefusalEmptiesTheCache() throws Exception {
        AtomicReference<String> body = new AtomicReference<>(SAMPLE);
        FakeHttp http = new FakeHttp(request -> bytes(200, body.get()));
        TestClock clock = new TestClock();
        TimeOneReportClient client = client(http, clock);

        assertThat(client.fetchTransactions(START, END, ZONE)).hasSize(3);
        clock.advance(Duration.ofMinutes(6));
        body.set("<response><error>Invalid key</error></response>");
        assertThatThrownBy(() -> client.fetchTransactions(START.minusDays(1), END, ZONE))
                .hasMessage("TimeOne : authentification refusée");
        clock.advance(Duration.ofMinutes(1));
        assertThatThrownBy(() -> client.fetchTransactions(START.minusDays(2), END, ZONE))
                .hasMessage("TimeOne : authentification refusée");

        // Limit reached: the response read before the refusal is not served again.
        clock.advance(Duration.ofMinutes(1));
        assertThatThrownBy(() -> client.fetchTransactions(START, END, ZONE))
                .hasMessage("TimeOne : limite de 3 appels par 15 min atteinte");
        assertThat(http.requests).hasSize(3);
    }

    @Test
    void fetchTransactions_anHttpAuthenticationRefusalEmptiesTheCache() throws Exception {
        AtomicReference<Integer> status = new AtomicReference<>(200);
        FakeHttp http = new FakeHttp(request -> bytes(status.get(), SAMPLE));
        TestClock clock = new TestClock();
        TimeOneReportClient client = client(http, clock);

        client.fetchTransactions(START, END, ZONE);
        status.set(401);
        assertThatThrownBy(() -> client.fetchTransactions(START.minusDays(1), END, ZONE))
                .hasMessage("TimeOne : authentification refusée");
        assertThatThrownBy(() -> client.fetchTransactions(START.minusDays(2), END, ZONE))
                .hasMessage("TimeOne : authentification refusée");

        // Within the 5 minutes of the cache and over the limit: still an error, not the old figures.
        assertThatThrownBy(() -> client.fetchTransactions(START, END, ZONE))
                .hasMessage("TimeOne : limite de 3 appels par 15 min atteinte");
    }

    @Test
    void fetchTransactions_withoutPrologEncodingAppliesTheContentTypeCharset() throws Exception {
        String xml = "<subids><sale><date>2026-10-16</date><status>validé</status><commission>2.00</commission>"
                + "<program>Éco-Boutique à Bâle</program></sale></subids>";
        FakeHttp http = new FakeHttp(request -> bytes(200, xml.getBytes(StandardCharsets.ISO_8859_1),
                "text/xml; charset=ISO-8859-1"));

        assertThat(client(http, new TestClock()).fetchTransactions(START, END, ZONE))
                .extracting(AffiliationReportTransaction::status, AffiliationReportTransaction::advertiserName)
                .containsExactly(tuple(AffiliationReportStatus.VALIDATED, "Éco-Boutique à Bâle"));
    }

    @Test
    void fetchTransactions_thePrologEncodingPrevailsOverTheContentTypeCharset() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><subids><sale><date>2026-10-16</date>"
                + "<status>validé</status><commission>2.00</commission><program>Éco</program></sale></subids>";
        FakeHttp http = new FakeHttp(request -> bytes(200, xml.getBytes(StandardCharsets.ISO_8859_1),
                "application/xml; charset=\"UTF-8\""));

        assertThat(client(http, new TestClock()).fetchTransactions(START, END, ZONE))
                .extracting(AffiliationReportTransaction::advertiserName).containsExactly("Éco");
    }

    @Test
    void fetchTransactions_anUnknownContentTypeCharsetFallsBackToTheDocument() throws Exception {
        String xml = "<subids><sale><date>2026-10-16</date><status>validé</status><commission>2.00</commission></sale></subids>";
        FakeHttp http = new FakeHttp(request -> bytes(200, xml.getBytes(StandardCharsets.UTF_8), "text/xml; charset=nope"));

        assertThat(client(http, new TestClock()).fetchTransactions(START, END, ZONE)).hasSize(1);
    }

    @Test
    void fetchTransactions_aWrongParameterForThePartnerIsAnApiErrorNotARefusal() {
        assertFailure("<response><error>Incorrect parameter dd for partner 12345</error></response>",
                "TimeOne : erreur renvoyée par l'API (subid)");
        assertFailure("<response><error>Partner 12345: incorrect parameter df</error></response>",
                "TimeOne : erreur renvoyée par l'API (subid)");
        assertFailure("<response><error>Paramètre dd incorrect pour le partenaire 12345</error></response>",
                "TimeOne : erreur renvoyée par l'API (subid)");
        assertFailure("<response><error>invalid key</error></response>", "TimeOne : authentification refusée");
        assertFailure("invalid key", "TimeOne : authentification refusée");
        assertFailure("<response><error>Invalid key for partner 12345</error></response>",
                "TimeOne : authentification refusée");
        assertFailure("<response><error>Unknown partner 12345</error></response>", "TimeOne : authentification refusée");
    }

    private static void assertFailure(String body, String message) {
        assertThatThrownBy(() -> client(new FakeHttp(request -> bytes(200, body)), new TestClock())
                .fetchTransactions(START, END, ZONE)).isInstanceOf(AffiliationReportException.class).hasMessage(message);
    }

    @Test
    void fetchTransactions_allowsThreeCallsPerFifteenMinutes_andNeverAnEmptyListWhenRefused() throws Exception {
        FakeHttp http = new FakeHttp(request -> bytes(200, SAMPLE));
        TestClock clock = new TestClock();
        TimeOneReportClient client = client(http, clock);

        // Four rapid collections over ever wider windows (the cache never covers the next one).
        client.fetchTransactions(START, END, ZONE);
        clock.advance(Duration.ofMinutes(6));
        client.fetchTransactions(START.minusDays(1), END, ZONE);
        clock.advance(Duration.ofMinutes(6));
        client.fetchTransactions(START.minusDays(2), END, ZONE);
        clock.advance(Duration.ofMinutes(1));
        assertThatThrownBy(() -> client.fetchTransactions(START.minusDays(3), END, ZONE))
                .isInstanceOf(AffiliationReportException.class)
                .hasMessage("TimeOne : limite de 3 appels par 15 min atteinte");
        assertThat(http.requests).hasSize(3);

        // A window covered by the last successful response is served again, with no call.
        assertThat(client.fetchTransactions(START, END, ZONE)).hasSize(3);
        assertThat(http.requests).hasSize(3);

        // Once the oldest call leaves the 15 minutes, a call is possible again.
        clock.advance(Duration.ofMinutes(3));
        client.fetchTransactions(START.minusDays(3), END, ZONE);
        assertThat(http.requests).hasSize(4);
    }

    @Test
    void fetchTransactions_reusesAFreshResponseCoveringTheWindow() throws Exception {
        FakeHttp http = new FakeHttp(request -> bytes(200, SAMPLE));
        TestClock clock = new TestClock();
        TimeOneReportClient client = client(http, clock);

        for (int i = 0; i < 4; i++) {
            client.fetchTransactions(START, END, ZONE);
            clock.advance(Duration.ofMinutes(1));
        }

        assertThat(http.requests).hasSize(1);
    }

    @Test
    void fetchTransactions_failedCallsCountAndThrottleWithoutAUsableResponse() throws Exception {
        FakeHttp http = new FakeHttp(request -> bytes(500, "oops"));
        TestClock clock = new TestClock();
        TimeOneReportClient client = client(http, clock);

        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> client.fetchTransactions(START, END, ZONE)).hasMessage("TimeOne : HTTP 500 (subid)");
        }
        assertThatThrownBy(() -> client.fetchTransactions(START, END, ZONE)).hasMessageContaining("limite de 3 appels");
        assertThat(http.requests).hasSize(3);
    }

    @Test
    void missingCredentials_namesTheProperties() {
        TimeOneReportClient client = new TimeOneReportClient("", null, BASE, new FakeHttp(r -> bytes(200, "")).client,
                new TestClock());

        assertThat(client.missingCredentials()).containsExactly("metriks.affiliation.timeone.partner-id",
                "metriks.affiliation.timeone.api-key");
        assertThat(client.secretValues()).isEmpty();
    }
}
