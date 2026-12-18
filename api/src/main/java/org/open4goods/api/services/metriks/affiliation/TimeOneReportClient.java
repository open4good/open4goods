package org.open4goods.api.services.metriks.affiliation;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Reads the affiliate sales of the TimeOne network through its "API SubID" ({@code GET <base>/subid.php?p=<partnerId>
 * &k=<apiKey>&dd=<from>&df=<to>}, XML by default, GOU-4387).
 * <p>
 * Registered only when {@value #ENABLED_PROPERTY} is {@code true} (default {@code false}).
 * <p>
 * <b>The response schema is an assumption.</b> TimeOne publishes no public description of it (checked 2026-12-17).
 * Third-party integrations (AnyTrack, Strackr) only suggest a <i>numeric</i> status ({@code status 1}), an action
 * <i>type</i> ({@code type 3} = sale, {@code type 4} = form / lead) and the SubID in the {@code cb} parameter. This
 * client reads the SubID from {@code cb} and guesses no numeric status: an unknown status is a readable error listing
 * the distinct (status, {@code type}) pairs and their number of lines, e.g. "statuts inconnus : 1/type 3 (12),
 * 2/type 3 (4)", without amount, SubID nor key, so that the first real call is enough to write the mapping (GOU-4399).
 * {@code type} ({@value #TYPE_FIELDS}) is read for this diagnostic only (a lead would be counted as a sale): all
 * three are to validate at the beta activation. The parser is defensive and case-insensitive. Records are the elements having a direct child among the
 * date aliases ({@value #DATE_FIELDS}); per record, the first present alias is read for the status
 * ({@value #STATUS_FIELDS}), the commission ({@value #COMMISSION_FIELDS}), the currency ({@value #CURRENCY_FIELDS},
 * {@code EUR} when absent), the programme id ({@value #PROGRAM_ID_FIELDS}), the programme name
 * ({@value #PROGRAM_NAME_FIELDS}) and the click reference, i.e. the SubID of the tracking link
 * ({@value #SUBID_FIELDS}). A missing date, status or commission, an unknown status or an unrecognised document is a
 * readable error, never a zero. An error element saying there is no data ("Aucune donnée", "no data", case and accents
 * ignored) is an empty list.
 * <p>
 * Encoding: the one declared in the XML prolog applies; without one (and without byte order mark), the
 * {@code charset} of the {@code Content-Type} header does (ISO-8859-1 notably), then UTF-8.
 * <p>
 * Status mapping (case-insensitive, textual only): {@code valid}, {@code validated}, {@code approved},
 * {@code accepted}, {@code valide}, {@code validé} &rarr; {@link AffiliationReportStatus#VALIDATED}; {@code pending},
 * {@code waiting}, {@code en attente} &rarr; {@link AffiliationReportStatus#PENDING}; {@code refused},
 * {@code rejected}, {@code declined}, {@code cancelled}, {@code canceled}, {@code refusé}, {@code annulé} &rarr;
 * {@link AffiliationReportStatus#DECLINED}; any other value, numeric codes included &rarr; error.
 * <p>
 * Rate limit: 3 calls per 15 minutes. {@link #fetchTransactions} makes exactly one HTTP call, over the whole window
 * (the service splits per day, month and merchant locally), and a fresh successful response covering the requested
 * window is reused for {@value #CACHE_MINUTES} minutes. When 3 calls were already made in the last 15 minutes, the
 * last successful response is served again if it covers the window and is less than 1 hour old; otherwise the client
 * fails with "limite de 3 appels par 15 min atteinte". It never returns an empty list in place of a read it could not
 * make, which Metriks would record as 0 EUR.
 * <p>
 * Authentication: HTTP 401/403, or a body signalling an authentication error, is a single "authentification
 * refusée" failure, without retry, which also empties the cache: no earlier response is served after a refusal. An
 * error on another parameter ("Incorrect parameter dd for partner 12345") is a readable API error, not a refusal. The
 * key travels in the query string: the request URL, the response body and the
 * message of lower-level exceptions are never logged nor quoted.
 */
@Service
@ConditionalOnBooleanProperty(TimeOneReportClient.ENABLED_PROPERTY)
public class TimeOneReportClient extends AbstractAffiliationReportClient {

    static final String ENABLED_PROPERTY = "metriks.affiliation.timeone.enabled";
    static final String PARTNER_ID_PROPERTY = "metriks.affiliation.timeone.partner-id";
    static final String API_KEY_PROPERTY = "metriks.affiliation.timeone.api-key";
    static final String BASE_URL_PROPERTY = "metriks.affiliation.timeone.base-url";
    static final String DEFAULT_BASE_URL = "https://api.performance.timeone.io";
    static final String CURRENCY = "EUR";
    /** Calls allowed per {@link #RATE_WINDOW}. */
    static final int MAX_CALLS = 3;
    static final Duration RATE_WINDOW = Duration.ofMinutes(15);
    static final int CACHE_MINUTES = 5;
    static final Duration CACHE_TTL = Duration.ofMinutes(CACHE_MINUTES);
    /** Oldest response served again when the rate limit is reached. */
    static final Duration MAX_STALE = Duration.ofHours(1);
    /** Zone of the local date-times of the response (assumption: French network). */
    static final ZoneId PLATFORM_ZONE = ZoneId.of("Europe/Paris");

    static final String DATE_FIELDS = "date, dateaction, action_date, datetime, date_action";
    static final String STATUS_FIELDS = "status, statut, etat, state";
    static final String TYPE_FIELDS = "type, typeaction, type_action, action_type, actiontype";
    static final String COMMISSION_FIELDS = "commission, remuneration, gain, commission_amount";
    static final String CURRENCY_FIELDS = "currency, devise";
    static final String PROGRAM_ID_FIELDS = "programid, program_id, idprogram, id_program, campaignid, campaign_id";
    static final String PROGRAM_NAME_FIELDS = "program, programname, program_name, campaign, campaignname";
    static final String SUBID_FIELDS = "subid, sub_id, cb";

    private static final List<String> DATE = fields(DATE_FIELDS);
    private static final List<String> STATUS = fields(STATUS_FIELDS);
    private static final List<String> TYPE = fields(TYPE_FIELDS);
    private static final List<String> COMMISSION = fields(COMMISSION_FIELDS);
    private static final List<String> CURRENCIES = fields(CURRENCY_FIELDS);
    private static final List<String> PROGRAM_ID = fields(PROGRAM_ID_FIELDS);
    private static final List<String> PROGRAM_NAME = fields(PROGRAM_NAME_FIELDS);
    private static final List<String> SUBID = fields(SUBID_FIELDS);
    private static final List<String> ERROR_ELEMENTS = List.of("error", "erreur", "errors", "message");
    /**
     * Precise forms of an authentication error: a bare {@code auth} (an HTML {@code author} meta) or {@code refus}
     * (a request refused over the rate limit) is not one, nor a bare {@code api} ("Unknown error from API"). The
     * credential noun is delimited by non-letters, not by {@code \b}, which is ASCII-only since JDK 19 (it never
     * matches after "clé") and treats {@code _} as a letter ({@code INVALID_API_KEY}); {@code apiKey}, {@code partnerId}
     * and plurals are listed explicitly. Between the two, {@link #GAP} stops at a digit, the end of a sentence or a
     * context word ({@code for}, {@code pour}, {@code param…}): in "Incorrect parameter dd for partner 12345", the
     * partner is the context of the error, not its object.
     */
    private static final String GAP = "(?:(?!(?<!\\p{L})(?:for|pour|param))[^\\d.;!?\\n]){0,30}";
    private static final String CREDENTIAL = "(?<!\\p{L})(api_?key|partner_?id|key|partner|cl[eé]|partenaire)s?(?!\\p{L})";
    private static final String WRONG = "(invalid|incorrect|unknown|wrong|inconnu|erron)";
    private static final Pattern AUTH_ERROR = Pattern.compile("(?iu)(authenti[fc]|unauthori[sz]ed|forbidden|access denied|"
            + "acc[eè]s refus|" + WRONG + "\\w*" + GAP + CREDENTIAL + "|" + CREDENTIAL + GAP + WRONG + ")");
    /** "No data" messages, matched on a lower-case text without accents. */
    private static final Pattern NO_DATA = Pattern.compile("(?<![a-z])(aucunes? donnees?|pas de donnees?|no data)(?![a-z])");
    private static final Pattern PROLOG_ENCODING = Pattern.compile("^\\s*<\\?xml[^>]*?\\sencoding\\s*=");
    private static final Pattern CHARSET = Pattern.compile("(?i);\\s*charset\\s*=\\s*\"?([^\";\\s]+)");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ISO_LOCAL_DATE;

    private final String partnerId;
    private final String apiKey;
    private final String baseUrl;
    private final Clock clock;
    /** Instants of the calls made in the last {@link #RATE_WINDOW}, oldest first. */
    private final Deque<Instant> calls = new ArrayDeque<>();
    private Cached cached;

    @Autowired
    public TimeOneReportClient(@Value("${" + PARTNER_ID_PROPERTY + ":}") String partnerId,
            @Value("${" + API_KEY_PROPERTY + ":}") String apiKey,
            @Value("${" + BASE_URL_PROPERTY + ":" + DEFAULT_BASE_URL + "}") String baseUrl) {
        this(partnerId, apiKey, baseUrl, defaultHttpClient(), Clock.systemUTC());
    }

    /**
     * Package-private constructor allowing tests to inject a fake {@link HttpClient} and a clock.
     */
    TimeOneReportClient(String partnerId, String apiKey, String baseUrl, HttpClient httpClient, Clock clock) {
        super(httpClient);
        this.partnerId = partnerId == null ? "" : partnerId.trim();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.baseUrl = StringUtils.hasText(baseUrl) ? baseUrl.trim() : DEFAULT_BASE_URL;
        this.clock = clock;
    }

    @Override
    public String network() {
        return "timeone";
    }

    @Override
    public String displayName() {
        return "TimeOne";
    }

    @Override
    public List<String> missingCredentials() {
        return missing(PARTNER_ID_PROPERTY, partnerId, API_KEY_PROPERTY, apiKey);
    }

    @Override
    public List<String> secretValues() {
        return nonBlank(partnerId, apiKey);
    }

    @Override
    public synchronized List<AffiliationReportTransaction> fetchTransactions(LocalDate startDate, LocalDate endDate,
            ZoneId zone) throws AffiliationReportException {
        Instant now = clock.instant();
        if (cached != null && cached.covers(startDate, endDate) && Duration.between(cached.at, now).compareTo(CACHE_TTL) < 0) {
            return cached.within(startDate, endDate);
        }
        while (!calls.isEmpty() && calls.peekFirst().plus(RATE_WINDOW).isBefore(now)) {
            calls.removeFirst();
        }
        if (calls.size() >= MAX_CALLS) {
            if (cached != null && cached.covers(startDate, endDate) && Duration.between(cached.at, now).compareTo(MAX_STALE) < 0) {
                return cached.within(startDate, endDate);
            }
            throw failure("limite de " + MAX_CALLS + " appels par " + RATE_WINDOW.toMinutes() + " min atteinte");
        }
        calls.addLast(now);

        HttpResponse<byte[]> response = exchangeBytes(request(startDate, endDate), "subid");
        int status = response.statusCode();
        if (status == 401 || status == 403) {
            throw authRefused();
        }
        if (status < 200 || status >= 300) {
            throw failure("HTTP " + status + " (subid)");
        }
        List<AffiliationReportTransaction> transactions = parse(response.body(), charset(response), zone);
        cached = new Cached(startDate, endDate, now, transactions);
        return cached.within(startDate, endDate);
    }

    private HttpRequest request(LocalDate startDate, LocalDate endDate) throws AffiliationReportException {
        String url = baseUrl.replaceAll("/+$", "") + "/subid.php?p=" + encode(partnerId) + "&k=" + encode(apiKey)
                + "&dd=" + DAY.format(startDate) + "&df=" + DAY.format(endDate);
        try {
            return HttpRequest.newBuilder(URI.create(url)).timeout(REQUEST_TIMEOUT).GET().build();
        } catch (IllegalArgumentException e) {
            // The message of the exception quotes the URL, key included: it is dropped.
            throw failure("URL de l'API invalide (" + BASE_URL_PROPERTY + ")");
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /** Empties the cache: a response read before a refusal is never served again. */
    private AffiliationReportException authRefused() {
        cached = null;
        return failure("authentification refusée");
    }

    /**
     * @return charset of the {@code Content-Type} header, or {@code null} when absent or unknown
     */
    private static Charset charset(HttpResponse<?> response) {
        if (response.headers() == null) {
            return null;
        }
        Matcher matcher = CHARSET.matcher(response.headers().firstValue("Content-Type").orElse(""));
        if (!matcher.find()) {
            return null;
        }
        try {
            return Charset.forName(matcher.group(1));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * @return the body as a parser input: bytes when the document declares its encoding (prolog or byte order mark)
     *         or the header gives none, so that the parser applies it; text decoded with the header charset otherwise
     */
    private static InputSource input(byte[] body, Charset headerCharset) {
        boolean bom = body.length >= 2 && ((body[0] & 0xFF) == 0xEF || (body[0] & 0xFF) == 0xFE || (body[0] & 0xFF) == 0xFF);
        String head = new String(body, 0, Math.min(body.length, 200), StandardCharsets.ISO_8859_1);
        if (headerCharset == null || bom || PROLOG_ENCODING.matcher(head).find()) {
            return new InputSource(new ByteArrayInputStream(body));
        }
        return new InputSource(new StringReader(new String(body, headerCharset)));
    }

    private List<AffiliationReportTransaction> parse(byte[] body, Charset headerCharset, ZoneId zone)
            throws AffiliationReportException {
        Document document;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler());
            document = builder.parse(input(body == null ? new byte[0] : body, headerCharset));
        } catch (Exception e) {
            // Searched as UTF-8 and as Latin-1 (which decodes any byte), for precise authentication-error forms only.
            if (body != null && (AUTH_ERROR.matcher(new String(body, StandardCharsets.UTF_8)).find()
                    || AUTH_ERROR.matcher(new String(body, StandardCharsets.ISO_8859_1)).find())) {
                throw authRefused();
            }
            throw failure("réponse XML illisible (subid)");
        }
        List<Element> records = new ArrayList<>();
        List<Element> errors = new ArrayList<>();
        collect(document.getDocumentElement(), records, errors);
        if (records.isEmpty()) {
            for (Element error : errors) {
                if (AUTH_ERROR.matcher(error.getTextContent()).find()) {
                    throw authRefused();
                }
            }
            if (!errors.isEmpty() && errors.stream().allMatch(TimeOneReportClient::saysNoData)) {
                return List.of();
            }
            if (!errors.isEmpty()) {
                throw failure("erreur renvoyée par l'API (subid)");
            }
            if (document.getDocumentElement().getElementsByTagName("*").getLength() > 0) {
                throw failure("structure de réponse inattendue (aucune vente reconnue)");
            }
            return List.of();
        }
        unknownStatuses(records);
        List<AffiliationReportTransaction> transactions = new ArrayList<>();
        for (Element record : records) {
            transactions.add(transaction(record, zone));
        }
        return transactions;
    }

    private static boolean saysNoData(Element error) {
        String text = Normalizer.normalize(error.getTextContent(), Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        return NO_DATA.matcher(text).find();
    }

    /**
     * Fails when a status is unknown, listing the distinct (status, type) pairs and their number of lines: what is
     * needed to write the mapping, without amount nor SubID.
     */
    private void unknownStatuses(List<Element> records) throws AffiliationReportException {
        Map<String, Integer> unknown = new LinkedHashMap<>();
        for (Element record : records) {
            String state = text(record, STATUS);
            if (state != null && status(state) == null) {
                unknown.merge(echo(state) + "/type " + echo(text(record, TYPE)), 1, Integer::sum);
            }
        }
        if (!unknown.isEmpty()) {
            List<String> pairs = new ArrayList<>();
            unknown.forEach((pair, lines) -> pairs.add(pair + " (" + lines + ")"));
            throw failure("statuts inconnus : " + String.join(", ", pairs));
        }
    }

    private static void collect(Element element, List<Element> records, List<Element> errors) {
        if (firstChild(element, DATE) != null) {
            records.add(element);
            return;
        }
        if (ERROR_ELEMENTS.contains(name(element))) {
            errors.add(element);
        }
        for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element child) {
                collect(child, records, errors);
            }
        }
    }

    private AffiliationReportTransaction transaction(Element record, ZoneId zone) throws AffiliationReportException {
        LocalDate date = parseDate(text(record, DATE), zone);
        AffiliationReportStatus status = mapStatus(text(record, STATUS));
        String commission = text(record, COMMISSION);
        BigDecimal amount = null;
        if (commission != null) {
            try {
                amount = new BigDecimal(commission.replace(',', '.'));
            } catch (NumberFormatException e) {
                throw failure("montant illisible dans le champ commission");
            }
        }
        if (status != AffiliationReportStatus.DECLINED && amount == null) {
            throw failure("commission absente");
        }
        String currency = text(record, CURRENCIES);
        return new AffiliationReportTransaction(date, status, amount, currency == null ? CURRENCY : currency,
                text(record, PROGRAM_ID), text(record, PROGRAM_NAME), text(record, SUBID));
    }

    private AffiliationReportStatus mapStatus(String state) throws AffiliationReportException {
        if (state == null) {
            throw failure("statut absent");
        }
        AffiliationReportStatus status = status(state);
        if (status == null) {
            throw failure("statut inconnu : " + echo(state));
        }
        return status;
    }

    /**
     * @return the status of a textual value, {@code null} when unknown (numeric codes included)
     */
    private static AffiliationReportStatus status(String state) {
        return switch (state.toLowerCase(Locale.ROOT)) {
            case "valid", "validated", "approved", "accepted", "valide", "validé", "validée" ->
                AffiliationReportStatus.VALIDATED;
            case "pending", "waiting", "en attente" -> AffiliationReportStatus.PENDING;
            case "refused", "rejected", "declined", "cancelled", "canceled", "refusé", "refusée", "annulé", "annulée" ->
                AffiliationReportStatus.DECLINED;
            default -> null;
        };
    }

    private LocalDate parseDate(String value, ZoneId zone) throws AffiliationReportException {
        if (value == null) {
            throw failure("date absente");
        }
        String text = value.trim().replace(' ', 'T');
        try {
            return OffsetDateTime.parse(text).atZoneSameInstant(zone).toLocalDate();
        } catch (DateTimeParseException e) {
            // no offset: local date-time or plain day
        }
        try {
            return LocalDateTime.parse(text).atZone(PLATFORM_ZONE).withZoneSameInstant(zone).toLocalDate();
        } catch (DateTimeParseException e) {
            // fall through
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            // fall through
        }
        try {
            return LocalDate.parse(text.substring(0, Math.min(10, text.length())), DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        } catch (DateTimeParseException e) {
            throw failure("date illisible : " + echo(value));
        }
    }

    private static List<String> fields(String csv) {
        return List.of(csv.split(",\\s*"));
    }

    private static String name(Element element) {
        String name = element.getLocalName() != null ? element.getLocalName() : element.getTagName();
        return name.substring(name.indexOf(':') + 1).toLowerCase(Locale.ROOT);
    }

    private static Element firstChild(Element parent, List<String> aliases) {
        for (String alias : aliases) {
            for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (node instanceof Element element && alias.equals(name(element))) {
                    return element;
                }
            }
        }
        return null;
    }

    private static String text(Element parent, List<String> aliases) {
        for (String alias : aliases) {
            Element element = firstChild(parent, List.of(alias));
            if (element != null && StringUtils.hasText(element.getTextContent())) {
                return element.getTextContent().trim();
            }
        }
        return null;
    }

    /** Last successful response, with the window it was read on. */
    private record Cached(LocalDate start, LocalDate end, Instant at, List<AffiliationReportTransaction> transactions) {

        boolean covers(LocalDate from, LocalDate to) {
            return !start.isAfter(from) && !end.isBefore(to);
        }

        List<AffiliationReportTransaction> within(LocalDate from, LocalDate to) {
            return transactions.stream()
                    .filter(t -> !t.transactionDate().isBefore(from) && !t.transactionDate().isAfter(to)).toList();
        }
    }
}
