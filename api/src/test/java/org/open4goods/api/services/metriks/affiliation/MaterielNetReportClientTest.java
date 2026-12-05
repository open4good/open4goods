package org.open4goods.api.services.metriks.affiliation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.open4goods.api.services.metriks.affiliation.AffiliationTestSupport.body;
import static org.open4goods.api.services.metriks.affiliation.AffiliationTestSupport.response;

import java.math.BigDecimal;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.open4goods.api.services.metriks.affiliation.AffiliationTestSupport.FakeHttp;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Tests {@link MaterielNetReportClient} against Post Affiliate Pro answers shaped as the affiliate panel of
 * affiliation.materiel.net returned them on 2026-12-05 (header row first, columns in the server's own order).
 */
class MaterielNetReportClientTest {

    private static final LocalDate START = LocalDate.of(2026, 9, 24);
    private static final LocalDate END = LocalDate.of(2026, 10, 21);
    private static final String LOGIN = "affiliate@example.com";
    private static final String SECRET = "pap-password-value";
    private static final ObjectMapper JSON = new ObjectMapper();

    private static final String AUTH_OK = "{\"fields\":[[\"name\",\"value\",\"values\",\"error\"],"
            + "[\"username\",\"" + LOGIN + "\",null,\"\"],[\"S\",\"session-1\",null,null]],"
            + "\"success\":\"Y\",\"message\":\"User authenticated. Logging in.\"}";
    /** Header in the order the server answered it, which is not the requested one. */
    private static final String HEADER = "[\"id\",\"commission\",\"totalcost\",\"dateinserted\",\"rtype\",\"rstatus\","
            + "\"lastclickdata1\"]";

    private static String row(String id, String commission, String date, String type, String status, String data1) {
        return "[\"" + id + "\",\"" + commission + "\",\"100.00\",\"" + date + "\",\"" + type + "\",\"" + status + "\","
                + (data1 == null ? "null" : "\"" + data1 + "\"") + "]";
    }

    private static String grid(int count, String... rows) {
        List<String> all = new ArrayList<>();
        all.add(HEADER);
        all.addAll(List.of(rows));
        return "{\"rows\":[" + String.join(",", all) + "],\"count\":" + count + "}";
    }

    /** The JSON-RPC request of a form body {@code D=<json>}. */
    private static JsonNode rpc(java.net.http.HttpRequest request) {
        String form = body(request);
        assertThat(form).startsWith("D=");
        return JSON.readTree(URLDecoder.decode(form.substring(2), StandardCharsets.UTF_8));
    }

    /** Answers authenticate with {@code auth}, then every grid request with {@code gridByOffset}. */
    private static FakeHttp http(String auth, Function<Integer, String> gridByOffset) {
        return new FakeHttp(request -> {
            JsonNode rpc = rpc(request);
            if ("authenticate".equals(rpc.path("M").asString())) {
                return response(200, auth);
            }
            return response(200, gridByOffset.apply(rpc.path("offset").asInt()));
        });
    }

    @Test
    void fetchTransactions_logsInAsAffiliateThenReadsTheCommissionsGrid() throws Exception {
        FakeHttp http = http(AUTH_OK, offset -> grid(4,
                row("t1", "6.00", "2026-10-21 10:00:00", "S", "A", "click-1"),
                row("t2", "1.40", "2026-10-16 09:00:00", "S", "P", null),
                row("t3", "5.00", "2026-10-19 09:00:00", "A", "D", ""),
                row("t4", "2,5", "2026-09-24 00:30:00", "S", "A", null)));
        MaterielNetReportClient client = new MaterielNetReportClient(LOGIN, SECRET, http.client);

        List<AffiliationReportTransaction> transactions = client.fetchTransactions(START, END,
                AffiliationMetriksService.ZONE);

        assertThat(transactions).containsExactly(
                new AffiliationReportTransaction(LocalDate.of(2026, 10, 21), AffiliationReportStatus.VALIDATED,
                        new BigDecimal("6.00"), "EUR", "materielnet", "Materiel.net", "click-1"),
                new AffiliationReportTransaction(LocalDate.of(2026, 10, 16), AffiliationReportStatus.PENDING,
                        new BigDecimal("1.40"), "EUR", "materielnet", "Materiel.net", null),
                new AffiliationReportTransaction(LocalDate.of(2026, 10, 19), AffiliationReportStatus.DECLINED,
                        new BigDecimal("5.00"), "EUR", "materielnet", "Materiel.net", null),
                new AffiliationReportTransaction(LocalDate.of(2026, 9, 24), AffiliationReportStatus.VALIDATED,
                        new BigDecimal("2.5"), "EUR", "materielnet", "Materiel.net", null));

        assertThat(http.requests).hasSize(2);
        assertThat(http.requests).allSatisfy(request -> {
            assertThat(request.uri().toString()).isEqualTo("https://affiliation.materiel.net/scripts/server.php");
            assertThat(request.method()).isEqualTo("POST");
            assertThat(request.headers().firstValue("Content-Type").orElse(""))
                    .startsWith("application/x-www-form-urlencoded");
        });
        JsonNode auth = rpc(http.requests.get(0));
        assertThat(auth.path("C").asString()).isEqualTo("Pap_Api_AuthService");
        assertThat(auth.path("fields").toString()).contains("[\"username\",\"" + LOGIN + "\",null,\"\"]",
                "[\"password\",\"" + SECRET + "\",null,\"\"]", "[\"roleType\",\"A\",null,\"\"]");
        JsonNode grid = rpc(http.requests.get(1));
        assertThat(grid.path("C").asString()).isEqualTo("Pap_Affiliates_Reports_TransactionsGrid");
        assertThat(grid.path("M").asString()).isEqualTo("getRows");
        assertThat(grid.path("S").asString()).isEqualTo("session-1");
        // One day wider on each side, filtered locally.
        assertThat(grid.path("filters").toString())
                .isEqualTo("[[\"dateinserted\",\"D>=\",\"2026-09-23\"],[\"dateinserted\",\"D<=\",\"2026-10-22\"]]");
    }

    @Test
    void fetchTransactions_ignoresDatesOutsideTheWindow() throws Exception {
        FakeHttp http = http(AUTH_OK, offset -> grid(3,
                row("t1", "1.00", "2026-09-23 23:59:59", "S", "A", null),
                row("t2", "2.00", "2026-10-22 00:00:00", "S", "A", null),
                row("t3", "3.00", "2026-10-21 23:59:59", "S", "A", null)));

        assertThat(new MaterielNetReportClient(LOGIN, SECRET, http.client)
                .fetchTransactions(START, END, AffiliationMetriksService.ZONE))
                .extracting(AffiliationReportTransaction::commission).containsExactly(new BigDecimal("3.00"));
    }

    @Test
    void fetchTransactions_readsEveryPage() throws Exception {
        List<String> firstPage = new ArrayList<>();
        for (int i = 0; i < MaterielNetReportClient.PAGE_SIZE; i++) {
            firstPage.add(row("p1-" + i, "1.00", "2026-10-01 12:00:00", "S", "A", null));
        }
        FakeHttp http = http(AUTH_OK, offset -> offset == 0
                ? grid(MaterielNetReportClient.PAGE_SIZE + 1, firstPage.toArray(String[]::new))
                : grid(MaterielNetReportClient.PAGE_SIZE + 1, row("p2-0", "1.00", "2026-10-02 12:00:00", "S", "A",
                        null)));

        List<AffiliationReportTransaction> transactions = new MaterielNetReportClient(LOGIN, SECRET, http.client)
                .fetchTransactions(START, END, AffiliationMetriksService.ZONE);

        assertThat(transactions).hasSize(MaterielNetReportClient.PAGE_SIZE + 1);
        assertThat(rpc(http.requests.get(2)).path("offset").asInt()).isEqualTo(MaterielNetReportClient.PAGE_SIZE);
    }

    @Test
    void fetchTransactions_zeroCommissionsIsValid() throws Exception {
        FakeHttp http = http(AUTH_OK, offset -> grid(0));
        assertThat(new MaterielNetReportClient(LOGIN, SECRET, http.client)
                .fetchTransactions(START, END, AffiliationMetriksService.ZONE)).isEmpty();
    }

    @Test
    void fetchTransactions_failsWhenTheLoginIsRefused() {
        FakeHttp http = http("{\"fields\":[[\"name\",\"value\",\"values\",\"error\"]],\"success\":\"N\","
                + "\"message\":\"Invalid username " + LOGIN + "\"}", offset -> grid(0));

        assertThatThrownBy(() -> new MaterielNetReportClient(LOGIN, SECRET, http.client)
                .fetchTransactions(START, END, AffiliationMetriksService.ZONE))
                .isInstanceOf(AffiliationReportException.class)
                .hasMessage("Materiel.net : authentification refusée");
        assertThat(http.requests).hasSize(1);
    }

    @Test
    void fetchTransactions_failsOnAnErrorAnswer() {
        FakeHttp http = http(AUTH_OK, offset -> "{\"e\":\"Session expired\"}");

        assertThatThrownBy(() -> new MaterielNetReportClient(LOGIN, SECRET, http.client)
                .fetchTransactions(START, END, AffiliationMetriksService.ZONE))
                .isInstanceOf(AffiliationReportException.class)
                .hasMessage("Materiel.net : erreur de l'API (transactions)");
    }

    @Test
    void fetchTransactions_failsOnAnUnknownStatus() {
        FakeHttp http = http(AUTH_OK, offset -> grid(1, row("t1", "1.00", "2026-10-01 12:00:00", "S", "X", null)));

        assertThatThrownBy(() -> new MaterielNetReportClient(LOGIN, SECRET, http.client)
                .fetchTransactions(START, END, AffiliationMetriksService.ZONE))
                .isInstanceOf(AffiliationReportException.class).hasMessage("Materiel.net : statut inconnu : X");
    }

    /** A refund or chargeback is not a sale: it is reported as an error until its handling is decided. */
    @Test
    void fetchTransactions_failsOnATypeOtherThanSaleOrAction() {
        FakeHttp http = http(AUTH_OK, offset -> grid(1, row("t1", "-1.00", "2026-10-01 12:00:00", "F", "A", null)));

        assertThatThrownBy(() -> new MaterielNetReportClient(LOGIN, SECRET, http.client)
                .fetchTransactions(START, END, AffiliationMetriksService.ZONE))
                .isInstanceOf(AffiliationReportException.class)
                .hasMessage("Materiel.net : type de transaction inconnu : F");
    }

    @Test
    void fetchTransactions_failsWhenAColumnIsMissing() {
        FakeHttp http = http(AUTH_OK, offset -> "{\"rows\":[[\"id\",\"commission\"]],\"count\":0}");

        assertThatThrownBy(() -> new MaterielNetReportClient(LOGIN, SECRET, http.client)
                .fetchTransactions(START, END, AffiliationMetriksService.ZONE))
                .isInstanceOf(AffiliationReportException.class)
                .hasMessage("Materiel.net : colonne absente : dateinserted");
    }

    @Test
    void fetchTransactions_failsOnAnHttpError() {
        FakeHttp http = new FakeHttp(request -> response(503, "maintenance"));

        assertThatThrownBy(() -> new MaterielNetReportClient(LOGIN, SECRET, http.client)
                .fetchTransactions(START, END, AffiliationMetriksService.ZONE))
                .isInstanceOf(AffiliationReportException.class)
                .hasMessage("Materiel.net : HTTP 503 (authenticate)");
    }

    @Test
    void missingCredentials_namesTheBlankProperties() {
        assertThat(new MaterielNetReportClient("", " ", new FakeHttp(request -> response(200, "")).client)
                .missingCredentials()).containsExactly("metriks.affiliation.materielnet.login",
                        "metriks.affiliation.materielnet.password");
        assertThat(new MaterielNetReportClient(LOGIN, SECRET, new FakeHttp(request -> response(200, "")).client)
                .secretValues()).containsExactly(LOGIN, SECRET);
    }
}
