package org.open4goods.api.services.metriks.affiliation;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.stereotype.Service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads the affiliate commissions of the Materiel.net programme, which runs its own Post Affiliate Pro 5 platform
 * ({@code https://affiliation.materiel.net}, GOU-3453).
 * <p>
 * Registered only when {@value #ENABLED_PROPERTY} is {@code true} (default {@code false}): a network without
 * credentials puts every Metriks total in error, so the client joins the report only once its login exists.
 * <p>
 * Flow, per call of {@link #fetchTransactions}, on the JSON-RPC endpoint {@value #SERVER_URL} (form field {@code D}):
 * <ol>
 * <li>{@code Pap_Api_AuthService.authenticate} with the affiliate login and password and {@code roleType=A}
 * (affiliate); the answer carries the session id {@code S};</li>
 * <li>{@code Pap_Affiliates_Reports_TransactionsGrid.getRows}, the grid of the affiliate panel's "Vos commissions"
 * page, filtered on {@code dateinserted} (sale date), read by pages of {@value #PAGE_SIZE}.</li>
 * </ol>
 * The window is requested one day wider on each side, then filtered locally: {@code dateinserted} is a local date-time
 * of the platform ({@code yyyy-MM-dd HH:mm:ss}), read as Europe/Paris (French merchant, assumption) and converted to
 * the report's zone. Columns are read by the names of the header row, whatever their order.
 * <p>
 * Status mapping ({@code rstatus}): {@code A} (approved) &rarr; {@link AffiliationReportStatus#VALIDATED}; {@code P}
 * (pending) &rarr; {@link AffiliationReportStatus#PENDING}; {@code D} (declined) &rarr;
 * {@link AffiliationReportStatus#DECLINED}; any other value &rarr; error. Only sales ({@code rtype} {@code S}) and
 * actions ({@code A}) are read; another type (refund, chargeback, click, bonus) is an error, never a silent sale.
 * <p>
 * The commission is {@code commission}, in EUR: the programme's currency, shown by the affiliate panel
 * (2026-12-05); a non-EUR {@code original_currency_code} only describes the order amount. The advertiser is
 * Materiel.net itself ({@value #ADVERTISER_ID}); the click reference is {@code lastclickdata1}, the {@code data1}
 * written by front-api on the affiliate link ({@code front.affiliation-click-ref.materielnet-enabled}).
 */
@Service
@ConditionalOnBooleanProperty(MaterielNetReportClient.ENABLED_PROPERTY)
public class MaterielNetReportClient extends AbstractAffiliationReportClient {

    static final String ENABLED_PROPERTY = "metriks.affiliation.materielnet.enabled";
    static final String LOGIN_PROPERTY = "metriks.affiliation.materielnet.login";
    static final String PASSWORD_PROPERTY = "metriks.affiliation.materielnet.password";
    static final String SERVER_URL = "https://affiliation.materiel.net/scripts/server.php";
    static final String ADVERTISER_ID = "materielnet";
    static final String ADVERTISER_NAME = "Materiel.net";
    static final String CURRENCY = "EUR";
    static final int PAGE_SIZE = 500;
    /** Safety cap on the number of pages read. */
    static final int MAX_PAGES = 50;
    /** Zone of the platform's local date-times (assumption: French merchant). */
    static final ZoneId PLATFORM_ZONE = ZoneId.of("Europe/Paris");
    private static final DateTimeFormatter PLATFORM_DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final List<String> COLUMNS = List.of("id", "commission", "totalcost", "dateinserted", "rstatus",
            "rtype", "lastclickdata1");

    private final String login;
    private final String password;

    @Autowired
    public MaterielNetReportClient(@Value("${" + LOGIN_PROPERTY + ":}") String login,
            @Value("${" + PASSWORD_PROPERTY + ":}") String password) {
        this(login, password, defaultHttpClient());
    }

    /**
     * Package-private constructor allowing tests to inject a fake {@link HttpClient}.
     */
    MaterielNetReportClient(String login, String password, HttpClient httpClient) {
        super(httpClient);
        this.login = login == null ? "" : login.trim();
        this.password = password == null ? "" : password;
    }

    @Override
    public String network() {
        return "materielnet";
    }

    @Override
    public String displayName() {
        return "Materiel.net";
    }

    @Override
    public List<String> missingCredentials() {
        return missing(LOGIN_PROPERTY, login, PASSWORD_PROPERTY, password);
    }

    @Override
    public List<String> secretValues() {
        return nonBlank(login, password);
    }

    @Override
    public List<AffiliationReportTransaction> fetchTransactions(LocalDate startDate, LocalDate endDate, ZoneId zone)
            throws AffiliationReportException {
        String session = authenticate();

        List<AffiliationReportTransaction> transactions = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int page = 0; ; page++) {
            if (page >= MAX_PAGES) {
                throw failure("trop de pages (plus de " + MAX_PAGES + ")");
            }
            JsonNode root = rpc(gridRequest(session, startDate.minusDays(1), endDate.plusDays(1), page * PAGE_SIZE),
                    "transactions");
            JsonNode rows = root.path("rows");
            if (!rows.isArray() || rows.isEmpty()) {
                throw failure("réponse inattendue (grille de transactions attendue)");
            }
            Map<String, Integer> header = header(rows.get(0));
            int read = rows.size() - 1;
            boolean fresh = false;
            for (int i = 1; i < rows.size(); i++) {
                JsonNode row = rows.get(i);
                if (!seen.add(String.valueOf(cell(row, header, "id")))) {
                    continue;
                }
                fresh = true;
                AffiliationReportTransaction transaction = parse(row, header, zone);
                LocalDate date = transaction.transactionDate();
                if (!date.isBefore(startDate) && !date.isAfter(endDate)) {
                    transactions.add(transaction);
                }
            }
            if (read < PAGE_SIZE || !fresh) {
                return transactions;
            }
        }
    }

    /**
     * Logs in as the affiliate.
     *
     * @return the session id {@code S}
     */
    private String authenticate() throws AffiliationReportException {
        ObjectNode request = objectMapper.createObjectNode();
        request.put("C", "Pap_Api_AuthService");
        request.put("M", "authenticate");
        ArrayNode fields = request.putArray("fields");
        fields.add(field("name", "value", "values", "error"));
        fields.add(field("username", login, null, ""));
        fields.add(field("password", password, null, ""));
        fields.add(field("roleType", "A", null, ""));
        fields.add(field("isFromApi", "Y", null, ""));
        fields.add(field("apiVersion", "", null, ""));

        JsonNode root = rpc(request, "authenticate");
        String session = null;
        for (JsonNode field : root.path("fields")) {
            if ("S".equals(textOrNull(field.path(0)))) {
                session = textOrNull(field.path(1));
            }
        }
        if (!"Y".equals(textOrNull(root.path("success"))) || session == null) {
            // The platform's message is not echoed: it could quote the login.
            throw failure("authentification refusée");
        }
        return session;
    }

    private ArrayNode field(String name, String value, String values, String error) {
        ArrayNode field = objectMapper.createArrayNode();
        field.add(name);
        field.add(value);
        field.add(values);
        field.add(error);
        return field;
    }

    private ObjectNode gridRequest(String session, LocalDate from, LocalDate to, int offset) {
        ObjectNode request = objectMapper.createObjectNode();
        request.put("C", "Pap_Affiliates_Reports_TransactionsGrid");
        request.put("M", "getRows");
        request.put("sort_col", "dateinserted");
        request.put("sort_asc", true);
        request.put("offset", offset);
        request.put("limit", PAGE_SIZE);
        ArrayNode filters = request.putArray("filters");
        filters.add(objectMapper.createArrayNode().add("dateinserted").add("D>=").add(from.toString()));
        filters.add(objectMapper.createArrayNode().add("dateinserted").add("D<=").add(to.toString()));
        ArrayNode columns = request.putArray("columns");
        COLUMNS.forEach(column -> columns.add(objectMapper.createArrayNode().add(column)));
        request.put("S", session);
        return request;
    }

    /**
     * Posts one JSON-RPC request in the form field {@code D} and parses the answer.
     *
     * @throws AffiliationReportException on HTTP error, unreadable answer or an error answer ({@code e})
     */
    private JsonNode rpc(ObjectNode request, String step) throws AffiliationReportException {
        String form = "D=" + URLEncoder.encode(request.toString(), StandardCharsets.UTF_8);
        HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(SERVER_URL))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                .build();
        JsonNode root = readJson(send(httpRequest, step), step);
        if (root.has("e")) {
            // Error answer of the platform (expired session, unknown class...): its text is not echoed.
            throw failure("erreur de l'API (" + step + ")");
        }
        return root;
    }

    private Map<String, Integer> header(JsonNode headerRow) throws AffiliationReportException {
        Map<String, Integer> header = new HashMap<>();
        for (int i = 0; i < headerRow.size(); i++) {
            String name = textOrNull(headerRow.get(i));
            if (name != null) {
                header.putIfAbsent(name, i);
            }
        }
        for (String column : List.of("id", "commission", "dateinserted", "rstatus", "rtype")) {
            if (!header.containsKey(column)) {
                throw failure("colonne absente : " + column);
            }
        }
        return header;
    }

    private static String cell(JsonNode row, Map<String, Integer> header, String column) {
        Integer index = header.get(column);
        return index == null ? null : textOrNull(row.path(index));
    }

    private AffiliationReportTransaction parse(JsonNode row, Map<String, Integer> header, ZoneId zone)
            throws AffiliationReportException {
        String type = cell(row, header, "rtype");
        if (!"S".equals(type) && !"A".equals(type)) {
            throw failure("type de transaction inconnu : " + echo(type));
        }
        AffiliationReportStatus status = mapStatus(cell(row, header, "rstatus"));
        LocalDate date = parseDate(cell(row, header, "dateinserted"), zone);
        Integer commissionIndex = header.get("commission");
        BigDecimal commission = decimalOrNull(row.path(commissionIndex), "commission");
        if (status != AffiliationReportStatus.DECLINED && commission == null) {
            throw failure("commission absente");
        }
        return new AffiliationReportTransaction(date, status, commission, CURRENCY, ADVERTISER_ID, ADVERTISER_NAME,
                cell(row, header, "lastclickdata1"));
    }

    private AffiliationReportStatus mapStatus(String status) throws AffiliationReportException {
        if (status == null) {
            throw failure("rstatus absent");
        }
        return switch (status.toUpperCase(Locale.ROOT)) {
            case "A" -> AffiliationReportStatus.VALIDATED;
            case "P" -> AffiliationReportStatus.PENDING;
            case "D" -> AffiliationReportStatus.DECLINED;
            default -> throw failure("statut inconnu : " + echo(status));
        };
    }

    private LocalDate parseDate(String value, ZoneId zone) throws AffiliationReportException {
        if (value == null) {
            throw failure("dateinserted absent");
        }
        try {
            return LocalDateTime.parse(value, PLATFORM_DATE_TIME).atZone(PLATFORM_ZONE).withZoneSameInstant(zone)
                    .toLocalDate();
        } catch (DateTimeParseException e) {
            throw failure("dateinserted illisible : " + echo(value));
        }
    }
}
