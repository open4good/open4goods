package org.open4goods.nudgerfrontapi.service.css;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.open4goods.nudgerfrontapi.dto.metriks.MetriksEvent;
import org.open4goods.nudgerfrontapi.dto.metriks.MetriksPeriod;
import org.open4goods.nudgerfrontapi.dto.metriks.MetriksResponse;
import org.open4goods.nudgerfrontapi.service.css.CssDryRunService.PersistedReport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;

/**
 * Metriks schema 2.0 events of the Google CSS work (GOU-4498), served by {@code GET /api/metriks/css}: the
 * eligibility of the last persisted dry run report, the synchronisation figures of its files (GOU-4497) and the
 * totals of the last read of the verdict of Google ({@code verdict/summary.json}, GOU-4496).
 * <ul>
 * <li>Reads files only: never starts a dry run, never scans the index, never calls Google.</li>
 * <li>Aggregates only: counts per vertical and per reason, never a GTIN.</li>
 * <li>Every fixed event id is emitted whatever the state, so the series stay continuous, and the per-vertical events
 * cover every vertical known by the report or the state (0 when it has no product there, instead of disappearing);
 * {@code params.state} says what the value means ({@code ok}, {@code no_report}, {@code sync_disabled},
 * {@code css_disabled}, {@code unreadable}), and the name carries the same marker because the {@code /metriks} card
 * does not show {@code params}.</li>
 * <li>A missing report, a disabled synchronisation or a disabled CSS module are {@code ok} events (no red on the
 * page). A report, state or history file that exists and cannot be read (an unknown field included), or whose
 * figures cannot be built, gives {@code error} on the events that depend on it, with a fixed message (the details,
 * file path included, go to the WARN log, never to the response).</li>
 * </ul>
 * Exists whatever {@code front.css.enabled}: the CSS services are optional here.
 */
@Service
public class CssMetriksService {

    /** Group of every event, for the {@code /metriks} page. */
    public static final String GROUP = "css";

    /** Window of the synchronisation counters and of the expiration count. */
    static final Duration WINDOW = Duration.ofHours(24);

    static final String STATE_OK = "ok";
    static final String STATE_NO_REPORT = "no_report";
    static final String STATE_SYNC_DISABLED = "sync_disabled";
    static final String STATE_CSS_DISABLED = "css_disabled";
    static final String STATE_UNREADABLE = "unreadable";

    static final String REPORT_UNREADABLE = "Rapport d'éligibilité CSS illisible (détail dans les logs de front-api)";
    static final String STATE_FILE_UNREADABLE = "État de la synchro CSS illisible (détail dans les logs de front-api)";
    static final String HISTORY_UNREADABLE =
            "Historique de la synchro CSS illisible (détail dans les logs de front-api)";
    static final String DRY_RUN_FAILED =
            "Dernier mode à blanc CSS en échec : rapport précédent conservé (détail dans les logs de front-api)";
    static final String VERDICT_UNREADABLE =
            "Verdict Google CSS illisible (détail dans les logs de front-api)";
    static final String VERDICT_FAILED = "Dernière lecture du verdict Google CSS en échec (cause dans params.failure)";
    static final String VERDICT_STALE = "Verdict Google CSS périmé : aucune lecture depuis plus de deux intervalles";
    static final String STATE_FAILED = "failed";
    static final String STATE_VERDICT_DISABLED = "verdict_disabled";
    static final String STATE_NO_VERDICT = "no_verdict";
    static final String STATE_STALE = "stale";

    private static final Logger LOGGER = LoggerFactory.getLogger(CssMetriksService.class);
    private static final String UNIT = "count";
    private static final List<String> GROUPS = List.of(GROUP);
    private static final List<String> ELIGIBILITY_TAGS = List.of("google-css", "eligibility");
    private static final List<String> SYNC_TAGS = List.of("google-css", "sync");
    /** A vertical id used in an event id: anything else stays in {@code params.rows} only. */
    private static final Pattern ID_SEGMENT = Pattern.compile("[A-Za-z0-9_-]+");

    private static final String ELIGIBLE = "css.eligibility.eligible";
    private static final String EXAMINED = "css.eligibility.examined";
    private static final String EXCLUDED_PREFIX = "css.eligibility.excluded.";
    private static final String VERTICAL_PREFIX = "css.eligibility.vertical.";
    private static final String HELD = "css.sync.held";
    private static final String HELD_VERTICAL_PREFIX = "css.sync.vertical.";
    private static final String EXPIRING = "css.sync.expiring_24h";
    private static final String INSERTED = "css.sync.inserted_24h";
    private static final String RENEWED = "css.sync.renewed_24h";
    private static final String DELETED = "css.sync.deleted_24h";
    private static final String REJECTED = "css.sync.rejected_24h";
    private static final String RUNS = "css.sync.runs_24h";
    private static final String ABORTED = "css.sync.aborted_24h";
    private static final String CAPPED = "css.sync.capped_24h";
    private static final String ERRORS = "css.sync.errors_24h";
    private static final String WITHHELD = "css.sync.deletes_withheld_24h";
    private static final String OFFER_DELETES = "css.sync.offer_deletes_alert_24h";
    private static final List<String> VERDICT_TAGS = List.of("google-css", "verdict");
    private static final String PERCENT = "percent";
    private static final String V_PRODUCTS = "css.verdict.products";
    private static final String V_APPROVED = "css.verdict.approved";
    private static final String V_PENDING = "css.verdict.pending";
    private static final String V_DISAPPROVED = "css.verdict.disapproved";
    private static final String V_NO_STATUS = "css.verdict.no_status";
    private static final String V_APPROVED_PER_100 = "css.verdict.approved_per_100";
    private static final String V_ISSUES = "css.verdict.with_issues";
    private static final String V_QUOTA = "css.verdict.quota_usage_max";

    private final CssProperties properties;
    private final Supplier<CssDryRunService> dryRunService;
    private final Supplier<CssSyncStatsService> syncStatsService;
    private final Clock clock;

    /**
     * @param properties       CSS settings, always bound
     * @param dryRunService    present with {@code front.css.enabled=true}
     * @param syncStatsService present with {@code front.css.enabled=true}
     */
    @Autowired
    public CssMetriksService(CssProperties properties, ObjectProvider<CssDryRunService> dryRunService,
            ObjectProvider<CssSyncStatsService> syncStatsService) {
        this(properties, dryRunService::getIfAvailable, syncStatsService::getIfAvailable, Clock.systemDefaultZone());
    }

    CssMetriksService(CssProperties properties, Supplier<CssDryRunService> dryRunService,
            Supplier<CssSyncStatsService> syncStatsService, Clock clock) {
        this.properties = properties;
        this.dryRunService = dryRunService;
        this.syncStatsService = syncStatsService;
        this.clock = clock;
    }

    /**
     * Collects the events. Never throws: a source that cannot be read gives {@code error} events.
     *
     * @return the schema 2.0 response of the day
     */
    public MetriksResponse collect() {
        String today = LocalDate.now(clock).toString();
        CssDryRunService dryRun = properties.isEnabled() ? dryRunService.get() : null;
        CssSyncStatsService stats = properties.isEnabled() ? syncStatsService.get() : null;
        PersistedReport report = dryRun == null ? null : readReport(dryRun);
        CssSyncStatsService.HeldProducts held = stats == null ? null : readHeld(stats);
        CssSyncStatsService.SyncWindow window = stats == null ? null : readWindow(stats);

        // Verticals known by the report or the state: their events go to 0 instead of disappearing from /metriks
        Set<String> reportVerticals = report != null && report.report() != null
                && report.report().verticals() != null ? report.report().verticals().keySet() : Set.of();
        Set<String> stateVerticals = held == null ? Set.of() : held.byVertical().keySet();
        Set<String> eligibilityVerticals = idSegments(reportVerticals, stateVerticals.stream()
                .filter(v -> !CssSyncStatsService.UNKNOWN_VERTICAL.equals(v)).toList());
        Set<String> syncVerticals = idSegments(reportVerticals, stateVerticals);

        List<MetriksEvent> events = new ArrayList<>(eligibilityEvents(report, eligibilityVerticals));
        events.addAll(syncEvents(stats, held, window, syncVerticals));
        events.addAll(safeVerdictEvents());
        return MetriksResponse.of(new MetriksPeriod(today, today), events);
    }

    /** Vertical ids usable in an event id, sorted; anything else stays in {@code params.rows} only. */
    private static Set<String> idSegments(Collection<String> first, Collection<String> second) {
        Set<String> ids = new TreeSet<>();
        Stream.concat(first.stream(), second.stream()).filter(v -> v != null && ID_SEGMENT.matcher(v).matches())
                .forEach(ids::add);
        return ids;
    }

    // ------------------------------------------------------------------
    // Eligibility (persisted dry run report)
    // ------------------------------------------------------------------

    private static PersistedReport readReport(CssDryRunService service) {
        try {
            return service.readPersistedReport();
        } catch (RuntimeException e) {
            LOGGER.warn("CSS Metriks: dry run report read failed: {}", e.toString());
            return new PersistedReport(PersistedReport.State.UNREADABLE, null);
        }
    }

    /**
     * @param report     the read report, null when the CSS module is disabled
     * @param verticals  verticals of the per-vertical events
     */
    private List<MetriksEvent> eligibilityEvents(PersistedReport report, Set<String> verticals) {
        if (report == null) {
            return eligibilityWithoutReport(STATE_CSS_DISABLED, " (CSS désactivé)",
                    "Module CSS désactivé dans cet environnement (front.css.enabled=false) : aucun mode à blanc.",
                    verticals);
        }
        return switch (report.state()) {
            case PRESENT -> safeEligibilityFromReport(report.report(), verticals);
            case ABSENT -> eligibilityWithoutReport(STATE_NO_REPORT, " (aucun rapport)",
                    "Aucun rapport de mode à blanc persisté : aucun passage n'est encore terminé.", verticals);
            case UNREADABLE -> eligibilityErrors(verticals, REPORT_UNREADABLE, Map.of("state", STATE_UNREADABLE));
            case FAILED -> eligibilityErrors(verticals, DRY_RUN_FAILED, failedParams(report.report()));
        };
    }

    /** A report that parses but holds a null vertical or count is a failure too, never a 500. */
    private List<MetriksEvent> safeEligibilityFromReport(CssDryRunReport report, Set<String> verticals) {
        try {
            return eligibilityFromReport(report, verticals);
        } catch (RuntimeException e) {
            LOGGER.warn("CSS Metriks: dry run report inconsistent: {}", e.toString());
            return eligibilityErrors(verticals, REPORT_UNREADABLE, Map.of("state", STATE_UNREADABLE));
        }
    }

    private List<MetriksEvent> eligibilityFromReport(CssDryRunReport report, Set<String> knownVerticals) {
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("state", STATE_OK);
        base.put("generatedAt", toSecond(report.generatedAt()));
        Map<String, CssDryRunReport.VerticalReport> verticals = new TreeMap<>(report.verticals());

        List<Map<String, Object>> rows = new ArrayList<>();
        Map<CssExclusionReason, Long> excluded = new LinkedHashMap<>();
        for (CssExclusionReason reason : CssExclusionReason.values()) {
            excluded.put(reason, 0L);
        }
        verticals.forEach((vertical, v) -> {
            Map<String, Long> exclusions = new LinkedHashMap<>();
            for (CssExclusionReason reason : CssExclusionReason.values()) {
                long count = v.exclusions() == null ? 0 : v.exclusions().getOrDefault(reason, 0L);
                exclusions.put(reason.name(), count);
                excluded.merge(reason, count, Long::sum);
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("vertical", vertical);
            row.put("examined", v.examined());
            row.put("eligible", v.eligible());
            row.put("exclusions", exclusions);
            rows.add(row);
        });

        List<MetriksEvent> events = new ArrayList<>();
        Map<String, Object> eligibleParams = new LinkedHashMap<>(base);
        eligibleParams.put("rows", rows);
        events.add(ok(ELIGIBLE, eligibleName(""), eligibleDescription(), report.eligible(), eligibleParams,
                ELIGIBILITY_TAGS));
        events.add(ok(EXAMINED, examinedName(""), examinedDescription(), report.examined(), base, ELIGIBILITY_TAGS));
        excluded.forEach((reason, count) -> events.add(ok(excludedId(reason), excludedName(reason, ""),
                excludedDescription(reason), count, withReason(base, reason), ELIGIBILITY_TAGS)));
        for (String vertical : knownVerticals) {
            CssDryRunReport.VerticalReport v = verticals.get(vertical);
            Map<String, Object> params = withVertical(base, vertical);
            events.add(ok(VERTICAL_PREFIX + vertical + ".eligible", verticalEligibleName(vertical, ""),
                    verticalEligibleDescription(), v == null ? 0L : v.eligible(), params, ELIGIBILITY_TAGS));
            events.add(ok(VERTICAL_PREFIX + vertical + ".examined", verticalExaminedName(vertical, ""),
                    verticalExaminedDescription(), v == null ? 0L : v.examined(), params, ELIGIBILITY_TAGS));
        }
        return events;
    }

    private List<MetriksEvent> eligibilityWithoutReport(String state, String marker, String why,
            Set<String> verticals) {
        Map<String, Object> params = Map.of("state", state);
        List<MetriksEvent> events = new ArrayList<>();
        events.add(ok(ELIGIBLE, eligibleName(marker), eligibleDescription() + " " + why, null, params,
                ELIGIBILITY_TAGS));
        events.add(ok(EXAMINED, examinedName(marker), examinedDescription() + " " + why, null, params,
                ELIGIBILITY_TAGS));
        for (CssExclusionReason reason : CssExclusionReason.values()) {
            events.add(ok(excludedId(reason), excludedName(reason, marker), excludedDescription(reason) + " " + why,
                    null, withReason(params, reason), ELIGIBILITY_TAGS));
        }
        for (String vertical : verticals) {
            events.add(ok(VERTICAL_PREFIX + vertical + ".eligible", verticalEligibleName(vertical, marker),
                    verticalEligibleDescription() + " " + why, null, withVertical(params, vertical),
                    ELIGIBILITY_TAGS));
            events.add(ok(VERTICAL_PREFIX + vertical + ".examined", verticalExaminedName(vertical, marker),
                    verticalExaminedDescription() + " " + why, null, withVertical(params, vertical),
                    ELIGIBILITY_TAGS));
        }
        return events;
    }

    /** A failed run keeps the date of the report it left in place. */
    private static Map<String, Object> failedParams(CssDryRunReport report) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("state", STATE_FAILED);
        params.put("generatedAt", toSecond(report.generatedAt()));
        return params;
    }

    private List<MetriksEvent> eligibilityErrors(Set<String> verticals, String message, Map<String, Object> params) {
        List<MetriksEvent> events = new ArrayList<>();
        events.add(error(ELIGIBLE, eligibleName(""), eligibleDescription(), message, params,
                ELIGIBILITY_TAGS));
        events.add(error(EXAMINED, examinedName(""), examinedDescription(), message, params,
                ELIGIBILITY_TAGS));
        for (CssExclusionReason reason : CssExclusionReason.values()) {
            events.add(error(excludedId(reason), excludedName(reason, ""), excludedDescription(reason),
                    message, withReason(params, reason), ELIGIBILITY_TAGS));
        }
        for (String vertical : verticals) {
            events.add(error(VERTICAL_PREFIX + vertical + ".eligible", verticalEligibleName(vertical, ""),
                    verticalEligibleDescription(), message, withVertical(params, vertical),
                    ELIGIBILITY_TAGS));
            events.add(error(VERTICAL_PREFIX + vertical + ".examined", verticalExaminedName(vertical, ""),
                    verticalExaminedDescription(), message, withVertical(params, vertical),
                    ELIGIBILITY_TAGS));
        }
        return events;
    }

    private static String verticalEligibleName(String vertical, String marker) {
        return "CSS : fiches éligibles, " + vertical + marker;
    }

    private static String verticalEligibleDescription() {
        return "Fiches éligibles de la verticale au dernier mode à blanc (generatedAt dans params) ; 0 pour une "
                + "verticale connue de l'état de la synchro mais absente du rapport.";
    }

    private static String verticalExaminedName(String vertical, String marker) {
        return "CSS : fiches examinées, " + vertical + marker;
    }

    private static String verticalExaminedDescription() {
        return "Fiches examinées de la verticale au dernier mode à blanc (generatedAt dans params).";
    }

    private static Map<String, Object> withVertical(Map<String, Object> base, String vertical) {
        Map<String, Object> params = new LinkedHashMap<>(base);
        params.put("vertical", vertical);
        return params;
    }

    private static String eligibleName(String marker) {
        return "CSS : fiches éligibles" + marker;
    }

    private static String eligibleDescription() {
        return "Fiches éligibles à l'API Google CSS au dernier mode à blanc persisté, toutes verticales ; une ligne "
                + "par verticale dans params.rows, date du rapport dans params.generatedAt.";
    }

    private static String examinedName(String marker) {
        return "CSS : fiches examinées" + marker;
    }

    private static String examinedDescription() {
        return "Fiches examinées par le dernier mode à blanc CSS persisté, toutes verticales.";
    }

    private static String excludedId(CssExclusionReason reason) {
        return EXCLUDED_PREFIX + reason.name().toLowerCase(Locale.ROOT);
    }

    private static String excludedName(CssExclusionReason reason, String marker) {
        return "CSS : fiches exclues, " + label(reason) + marker;
    }

    private static String excludedDescription(CssExclusionReason reason) {
        return "Fiches exclues pour le motif " + reason.name() + " au dernier mode à blanc CSS, toutes verticales "
                + "(une fiche qui échoue à plusieurs règles compte pour chacune).";
    }

    private static Map<String, Object> withReason(Map<String, Object> base, CssExclusionReason reason) {
        Map<String, Object> params = new LinkedHashMap<>(base);
        params.put("reason", reason.name());
        return params;
    }

    /** French label of a reason; a new reason fails the build here until it gets one. */
    static String label(CssExclusionReason reason) {
        return switch (reason) {
            case NO_FRESH_OFFER -> "aucune offre fraîche";
            case AFFILIATION_NETWORK_ONLY -> "offres de réseaux d'affiliation seulement";
            case UNRESOLVED_MERCHANT_DOMAIN -> "domaine marchand inconnu";
            case NOT_ENOUGH_MERCHANT_DOMAINS -> "pas assez de domaines marchands";
            case NO_IMAGE -> "sans image";
            case NO_REAL_TITLE -> "sans vrai titre";
            case INVALID_GTIN -> "GTIN invalide";
            case NO_CANONICAL_URL -> "sans URL canonique";
            case CATALOGUE_EXCLUDED -> "produit exclu du catalogue";
            case UNUSABLE_HEADLINE_OFFER -> "offre principale sans prix, sans lien ou en rupture";
            case STALE_HEADLINE_OFFER -> "offre principale trop ancienne";
            case UNCONFIRMED_HEADLINE_STOCK -> "offre principale non annoncée en stock";
            case UNRELIABLE_HEADLINE_MERCHANT -> "marchand de l'offre principale écarté ou non autorisé par réglage";
            case SLOW_HEADLINE_DELIVERY -> "délai de livraison de l'offre principale trop long";
            case SINGLE_OFFER_IN_HEADLINE_CONDITION -> "une seule offre dans l'état de l'offre principale";
            case PLACEHOLDER_IMAGE -> "icône « pas d'image »";
            case COVER_SIZE_UNKNOWN -> "couverture de dimensions inconnues";
            case COVER_TOO_SMALL -> "couverture sous 500 × 500 px";
            case NON_MASTER_DUPLICATE -> "doublon non maître";
            case NOT_VARIANT_HEAD -> "doublon exact d'une autre fiche de la ligne";
        };
    }

    // ------------------------------------------------------------------
    // Synchronisation (state file and run history)
    // ------------------------------------------------------------------

    /** @return the products of the state, null when the file cannot be read or holds a null count */
    private static CssSyncStatsService.HeldProducts readHeld(CssSyncStatsService stats) {
        try {
            CssSyncStatsService.HeldProducts held = stats.heldProducts(WINDOW);
            requireCounts(held.byVertical());
            return held;
        } catch (IOException | RuntimeException e) {
            // Never the exception text: a Jackson path through the state names the GTIN of the entry
            LOGGER.warn("CSS Metriks: synchronisation state unreadable ({}{})", e.getClass().getSimpleName(),
                    location(e));
            return null;
        }
    }

    /** @return the runs of the window, null when the history exists but cannot be read or holds a null count */
    private static CssSyncStatsService.SyncWindow readWindow(CssSyncStatsService stats) {
        try {
            CssSyncStatsService.SyncWindow window = stats.lastRuns(WINDOW);
            requireCounts(window.rejected());
            return window;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("CSS Metriks: synchronisation history unreadable: {}", e.toString());
            return null;
        }
    }

    /** @return the line and column of a JSON error, which carry no product data; empty otherwise */
    private static String location(Exception e) {
        if (e instanceof JsonProcessingException json && json.getLocation() != null) {
            return " at line " + json.getLocation().getLineNr() + ", column " + json.getLocation().getColumnNr();
        }
        return "";
    }

    /** Throws when a key or a count is null: figures that cannot be built are a failure of the source, not a 500. */
    private static void requireCounts(Map<String, Long> counts) {
        Objects.requireNonNull(counts, "counts");
        counts.forEach((key, count) -> {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(count, "count");
        });
    }

    /**
     * @param stats     null when the CSS module is disabled
     * @param held      null when the state cannot be read
     * @param window    null when the history cannot be read
     * @param verticals verticals of the per-vertical events
     */
    private List<MetriksEvent> syncEvents(CssSyncStatsService stats, CssSyncStatsService.HeldProducts held,
            CssSyncStatsService.SyncWindow window, Set<String> verticals) {
        if (stats == null) {
            return syncWithoutStats();
        }
        boolean syncEnabled = properties.getSync().isEnabled();
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("state", syncEnabled ? STATE_OK : STATE_SYNC_DISABLED);
        base.put("syncEnabled", syncEnabled);
        String marker = syncEnabled ? "" : " (synchro désactivée)";
        String why = syncEnabled ? ""
                : " Synchro désactivée (front.css.sync.enabled=false) : derniers chiffres connus des fichiers.";

        List<MetriksEvent> events = new ArrayList<>(
                held == null ? heldErrors(base, verticals) : heldEvents(held, base, marker, why, verticals));
        events.addAll(window == null ? windowErrors(base) : windowEvents(window, base, marker, why));
        return events;
    }

    private List<MetriksEvent> heldEvents(CssSyncStatsService.HeldProducts held, Map<String, Object> base,
            String marker, String why, Set<String> verticals) {
        Map<String, Long> byVertical = new TreeMap<>(held.byVertical());
        List<Map<String, Object>> rows = new ArrayList<>();
        byVertical.forEach((vertical, count) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("vertical", vertical);
            row.put("held", count);
            rows.add(row);
        });
        Map<String, Object> heldParams = new LinkedHashMap<>(base);
        heldParams.put("expired", held.expired());
        heldParams.put("rows", rows);

        List<MetriksEvent> events = new ArrayList<>();
        events.add(ok(HELD, heldName(marker), heldDescription() + why,
                byVertical.values().stream().mapToLong(Long::longValue).sum(), heldParams, SYNC_TAGS));
        events.add(ok(EXPIRING, expiringName(marker), expiringDescription() + why, held.expiringSoon(), base,
                SYNC_TAGS));
        for (String vertical : verticals) {
            events.add(ok(HELD_VERTICAL_PREFIX + vertical + ".held", verticalHeldName(vertical, marker),
                    verticalHeldDescription() + why, byVertical.getOrDefault(vertical, 0L),
                    withVertical(base, vertical), SYNC_TAGS));
        }
        return events;
    }

    private List<MetriksEvent> heldErrors(Map<String, Object> base, Set<String> verticals) {
        Map<String, Object> params = errorParams(base);
        List<MetriksEvent> events = new ArrayList<>();
        events.add(error(HELD, heldName(""), heldDescription(), STATE_FILE_UNREADABLE, params, SYNC_TAGS));
        events.add(error(EXPIRING, expiringName(""), expiringDescription(), STATE_FILE_UNREADABLE, params,
                SYNC_TAGS));
        for (String vertical : verticals) {
            events.add(error(HELD_VERTICAL_PREFIX + vertical + ".held", verticalHeldName(vertical, ""),
                    verticalHeldDescription(), STATE_FILE_UNREADABLE, withVertical(params, vertical), SYNC_TAGS));
        }
        return events;
    }

    private List<MetriksEvent> windowEvents(CssSyncStatsService.SyncWindow window, Map<String, Object> base,
            String marker, String why) {
        Map<String, Object> params = new LinkedHashMap<>(base);
        params.put("from", toSecond(window.from()));
        params.put("to", clock.instant().truncatedTo(ChronoUnit.SECONDS).toString());
        params.put("lastRunAt", toSecond(window.lastRunAt()));

        List<Map<String, Object>> rejectedRows = new ArrayList<>();
        long rejectedTotal = 0;
        for (Map.Entry<String, Long> entry : new TreeMap<>(window.rejected()).entrySet()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("reason", entry.getKey());
            row.put("count", entry.getValue());
            rejectedRows.add(row);
            rejectedTotal += entry.getValue();
        }
        Map<String, Object> rejectedParams = new LinkedHashMap<>(params);
        rejectedParams.put("rows", rejectedRows);
        Map<String, Object> abortedParams = new LinkedHashMap<>(params);
        abortedParams.put("rows", reasonRows(window.failures() == null ? Map.of() : window.failures()));
        Map<String, Object> errorsParams = new LinkedHashMap<>(params);
        errorsParams.put("products", window.productErrors());
        errorsParams.put("verticals", window.verticalErrors());
        Map<String, Object> deletedParams = new LinkedHashMap<>(params);
        deletedParams.put("offerDeleted", window.offerDeleted());
        Map<String, Object> withheldParams = new LinkedHashMap<>(params);
        withheldParams.put("deletesWithheld", window.deletesWithheld());
        withheldParams.put("rows", reasonRows(window.withheld() == null ? Map.of() : window.withheld()));
        long withheldRuns = window.withheld() == null ? 0
                : window.withheld().values().stream().mapToLong(Long::longValue).sum();

        return List.of(
                ok(INSERTED, insertedName(marker), insertedDescription() + why, window.inserted(), params, SYNC_TAGS),
                ok(RENEWED, renewedName(marker), renewedDescription() + why, window.renewed(), params, SYNC_TAGS),
                ok(DELETED, deletedName(marker), deletedDescription() + why, window.deleted(), deletedParams,
                        SYNC_TAGS),
                ok(REJECTED, rejectedName(marker), rejectedDescription() + why, rejectedTotal, rejectedParams,
                        SYNC_TAGS),
                ok(RUNS, runsName(marker), runsDescription() + why, window.runs(), params, SYNC_TAGS),
                ok(ABORTED, abortedName(marker), abortedDescription() + why, window.aborted(), abortedParams,
                        SYNC_TAGS),
                ok(CAPPED, cappedName(marker), cappedDescription() + why, window.capped(), params, SYNC_TAGS),
                ok(ERRORS, errorsName(marker), errorsDescription() + why,
                        window.productErrors() + window.verticalErrors(), errorsParams, SYNC_TAGS),
                ok(WITHHELD, withheldName(marker), withheldDescription() + why, withheldRuns, withheldParams,
                        SYNC_TAGS),
                ok(OFFER_DELETES, offerDeletesName(marker), offerDeletesDescription() + why,
                        window.offerDeleteAlerts(), deletedParams, SYNC_TAGS));
    }

    private static List<Map<String, Object>> reasonRows(Map<String, Long> counts) {
        List<Map<String, Object>> rows = new ArrayList<>();
        new TreeMap<>(counts).forEach((reason, count) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("reason", reason);
            row.put("count", count);
            rows.add(row);
        });
        return rows;
    }

    /** The history exists but cannot be read: the 24 h events are failures (the next run replaces it). */
    private static List<MetriksEvent> windowErrors(Map<String, Object> base) {
        Map<String, Object> params = errorParams(base);
        return List.of(
                error(INSERTED, insertedName(""), insertedDescription(), HISTORY_UNREADABLE, params, SYNC_TAGS),
                error(RENEWED, renewedName(""), renewedDescription(), HISTORY_UNREADABLE, params, SYNC_TAGS),
                error(DELETED, deletedName(""), deletedDescription(), HISTORY_UNREADABLE, params, SYNC_TAGS),
                error(REJECTED, rejectedName(""), rejectedDescription(), HISTORY_UNREADABLE, params, SYNC_TAGS),
                error(RUNS, runsName(""), runsDescription(), HISTORY_UNREADABLE, params, SYNC_TAGS),
                error(ABORTED, abortedName(""), abortedDescription(), HISTORY_UNREADABLE, params, SYNC_TAGS),
                error(CAPPED, cappedName(""), cappedDescription(), HISTORY_UNREADABLE, params, SYNC_TAGS),
                error(ERRORS, errorsName(""), errorsDescription(), HISTORY_UNREADABLE, params, SYNC_TAGS),
                error(WITHHELD, withheldName(""), withheldDescription(), HISTORY_UNREADABLE, params, SYNC_TAGS),
                error(OFFER_DELETES, offerDeletesName(""), offerDeletesDescription(), HISTORY_UNREADABLE, params,
                        SYNC_TAGS));
    }

    private static String verticalHeldName(String vertical, String marker) {
        return "CSS : fiches détenues par Google, " + vertical + marker;
    }

    private static String verticalHeldDescription() {
        return "Fiches de la verticale détenues par Google (expiration non passée) ; 0 pour une verticale connue du "
                + "rapport ou de l'état dont aucune fiche n'est détenue ; « unknown » regroupe les entrées de l'état "
                + "sans verticale.";
    }

    private List<MetriksEvent> syncWithoutStats() {
        String marker = " (CSS désactivé)";
        String why = " Module CSS désactivé dans cet environnement (front.css.enabled=false).";
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("state", STATE_CSS_DISABLED);
        params.put("syncEnabled", false);
        return List.of(
                ok(HELD, heldName(marker), heldDescription() + why, null, params, SYNC_TAGS),
                ok(EXPIRING, expiringName(marker), expiringDescription() + why, null, params, SYNC_TAGS),
                ok(INSERTED, insertedName(marker), insertedDescription() + why, null, params, SYNC_TAGS),
                ok(RENEWED, renewedName(marker), renewedDescription() + why, null, params, SYNC_TAGS),
                ok(DELETED, deletedName(marker), deletedDescription() + why, null, params, SYNC_TAGS),
                ok(REJECTED, rejectedName(marker), rejectedDescription() + why, null, params, SYNC_TAGS),
                ok(RUNS, runsName(marker), runsDescription() + why, null, params, SYNC_TAGS),
                ok(ABORTED, abortedName(marker), abortedDescription() + why, null, params, SYNC_TAGS),
                ok(CAPPED, cappedName(marker), cappedDescription() + why, null, params, SYNC_TAGS),
                ok(ERRORS, errorsName(marker), errorsDescription() + why, null, params, SYNC_TAGS),
                ok(WITHHELD, withheldName(marker), withheldDescription() + why, null, params, SYNC_TAGS),
                ok(OFFER_DELETES, offerDeletesName(marker), offerDeletesDescription() + why, null, params,
                        SYNC_TAGS));
    }

    private static Map<String, Object> errorParams(Map<String, Object> base) {
        Map<String, Object> params = new LinkedHashMap<>(base);
        params.put("state", STATE_UNREADABLE);
        return params;
    }

    private static String heldName(String marker) {
        return "CSS : fiches détenues par Google" + marker;
    }

    private static String heldDescription() {
        return "Fiches envoyées dont l'expiration n'est pas passée, d'après le fichier d'état de la synchro ; une "
                + "ligne par verticale dans params.rows, fiches expirées dans params.expired.";
    }

    private static String expiringName(String marker) {
        return "CSS : fiches qui expirent sous 24 h" + marker;
    }

    private static String expiringDescription() {
        return "Fiches détenues par Google dont l'expiration tombe dans les 24 h.";
    }

    private static String insertedName(String marker) {
        return "CSS : envois de fiches nouvelles ou modifiées (24 h)" + marker;
    }

    private static String insertedDescription() {
        return "Envois (insert) de fiches nouvelles ou modifiées par les passages terminés dans les 24 h.";
    }

    private static String renewedName(String marker) {
        return "CSS : renouvellements (24 h)" + marker;
    }

    private static String renewedDescription() {
        return "Fiches inchangées renvoyées avant leur expiration par les passages terminés dans les 24 h.";
    }

    private static String deletedName(String marker) {
        return "CSS : suppressions (24 h)" + marker;
    }

    private static String deletedDescription() {
        return "Suppressions envoyées par les passages terminés dans les 24 h ; celles des fiches écartées pour leur "
                + "offre principale, jamais retenues, dans params.offerDeleted.";
    }

    private static String rejectedName(String marker) {
        return "CSS : refus (24 h)" + marker;
    }

    private static String rejectedDescription() {
        return "Appels refusés par l'API CSS dans les passages terminés dans les 24 h ; un motif par ligne dans "
                + "params.rows.";
    }

    private static String runsName(String marker) {
        return "CSS : passages de synchro (24 h)" + marker;
    }

    private static String runsDescription() {
        return "Passages de synchro terminés dans les 24 h ; date du dernier passage dans params.lastRunAt.";
    }

    private static String abortedName(String marker) {
        return "CSS : passages interrompus ou en échec (24 h)" + marker;
    }

    private static String abortedDescription() {
        return "Passages de synchro arrêtés avant leur fin dans les 24 h : refus d'accès, trop d'échecs de suite, "
                + "arrêt de front-api ou exception ; une cause d'échec par ligne dans params.rows.";
    }

    private static String cappedName(String marker) {
        return "CSS : passages plafonnés (24 h)" + marker;
    }

    private static String cappedDescription() {
        return "Passages de synchro arrêtés sur front.css.sync.max-products-per-run dans les 24 h.";
    }

    private static String errorsName(String marker) {
        return "CSS : produits et verticales sautés sur une erreur (24 h)" + marker;
    }

    private static String errorsDescription() {
        return "Produits (params.products) et verticales (params.verticals) sautés sur une erreur par les passages "
                + "des 24 h ; le passage continue sans eux (GOU-4569).";
    }

    private static String withheldName(String marker) {
        return "CSS : passages aux suppressions retenues (24 h)" + marker;
    }

    private static String withheldDescription() {
        return "Passages des 24 h qui ont retenu des suppressions : partenaires d'affiliation non chargés "
                + "(NO_PARTNERS) ou plus de front.css.sync.max-delete-ratio des fiches détenues (TOO_MANY_DELETES) ; "
                + "une cause par ligne dans params.rows, suppressions retenues dans params.deletesWithheld. Les "
                + "fiches retenues expirent seules chez Google ; une fiche écartée pour son offre principale n'est "
                + "jamais retenue.";
    }

    private static String offerDeletesName(String marker) {
        return "CSS : passages aux nombreuses suppressions pour l'offre principale (24 h)" + marker;
    }

    private static String offerDeletesDescription() {
        return "Passages des 24 h qui ont supprimé, pour leur offre principale, plus de "
                + "front.css.sync.max-delete-ratio des fiches détenues au début du passage ; total des 24 h dans "
                + "params.offerDeleted. Simple alerte : aucune de ces suppressions n'est retenue.";
    }

    // ------------------------------------------------------------------
    // Verdict of Google (GOU-4496)
    // ------------------------------------------------------------------

    /** Every verdict event, in this order: ids, names and descriptions. */
    private static final List<String[]> VERDICT_EVENTS = List.of(
            new String[] { V_PRODUCTS, "CSS : fiches détenues selon Google",
                    "Fiches que Google renvoie à la dernière lecture de cssProducts.list (date dans params.readAt)." },
            new String[] { V_APPROVED, "CSS : fiches approuvées par Google",
                    "Fiches approuvées pour le pays de params.country par chaque destination qui le cite." },
            new String[] { V_PENDING, "CSS : fiches en attente chez Google",
                    "Fiches en attente pour le pays de params.country dans une destination, refusées par aucune." },
            new String[] { V_DISAPPROVED, "CSS : fiches refusées par Google",
                    "Fiches refusées pour le pays de params.country par au moins une destination." },
            new String[] { V_NO_STATUS, "CSS : fiches sans statut pour le pays",
                    "Fiches dont aucune destination ne cite le pays de params.country." },
            new String[] { V_APPROVED_PER_100, "CSS : fiches approuvées pour 100 détenues",
                    "Repère : fiches approuvées pour 100 fiches que Google détient." },
            new String[] { V_ISSUES, "CSS : fiches avec anomalies",
                    "Fiches avec au moins une anomalie (itemLevelIssues) pour le pays ; les 20 anomalies les plus "
                            + "fréquentes dans params.rows (code, attribute, servability, fiches)." },
            new String[] { V_QUOTA, "CSS : consommation du quota Google",
                    "Plus forte consommation journalière d'un groupe de quota de l'API CSS, en % ; un groupe par "
                            + "ligne dans params.rows." });

    /** A summary whose figures cannot be built (bad date, missing list) gives errors, never a 500. */
    private List<MetriksEvent> safeVerdictEvents() {
        try {
            return verdictEvents();
        } catch (RuntimeException e) {
            LOGGER.warn("CSS Metriks: verdict summary inconsistent: {}", e.toString());
            return verdictErrors(VERDICT_UNREADABLE, Map.of("state", STATE_UNREADABLE));
        }
    }

    /** Events of {@code verdict/summary.json}; ids are emitted whatever the state. */
    private List<MetriksEvent> verdictEvents() {
        if (!properties.isEnabled() || !properties.getVerdict().isEnabled()) {
            String why = properties.isEnabled()
                    ? " Lecture du verdict désactivée (front.css.verdict.enabled=false)."
                    : " Module CSS désactivé dans cet environnement (front.css.enabled=false).";
            return verdictWithoutFigures(properties.isEnabled() ? STATE_VERDICT_DISABLED : STATE_CSS_DISABLED,
                    properties.isEnabled() ? " (lecture désactivée)" : " (CSS désactivé)", why);
        }
        CssVerdictSummary summary;
        try {
            summary = CssVerdictStore.of(properties).readSummary();
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("CSS Metriks: verdict summary unreadable ({}{})", e.getClass().getSimpleName(), location(e));
            return verdictErrors(VERDICT_UNREADABLE, Map.of("state", STATE_UNREADABLE));
        }
        if (summary == null) {
            return verdictWithoutFigures(STATE_NO_VERDICT, " (aucune lecture)",
                    " Aucune lecture du verdict n'est encore terminée.");
        }
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("readAt", toSecond(summary.readAt()));
        base.put("country", summary.country());
        if (summary.failure() != null) {
            base.put("state", STATE_FAILED);
            base.put("failure", summary.failure());
            return verdictErrors(VERDICT_FAILED, base);
        }
        Instant readAt = Instant.parse(summary.readAt());
        if (readAt.isBefore(clock.instant().minus(properties.getVerdict().getInterval().multipliedBy(2)))) {
            base.put("state", STATE_STALE);
            return verdictErrors(VERDICT_STALE, base);
        }
        base.put("state", STATE_OK);
        base.put("destinations", summary.destinations());
        List<Map<String, Object>> issueRows = new ArrayList<>();
        summary.issues().forEach(i -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("code", i.code());
            row.put("attribute", i.attribute());
            row.put("servability", i.servability());
            row.put("count", i.products());
            issueRows.add(row);
        });
        List<Map<String, Object>> quotaRows = new ArrayList<>();
        double quotaMax = 0;
        for (CssVerdictSummary.Quota q : summary.quotas()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", q.name());
            row.put("usage", q.usage());
            row.put("limit", q.limit());
            row.put("minuteLimit", q.minuteLimit());
            quotaRows.add(row);
            if (q.limit() > 0) {
                quotaMax = Math.max(quotaMax, percent(q.usage(), q.limit()));
            }
        }
        List<Number> values = List.of(summary.products(), summary.approved(), summary.pending(),
                summary.disapproved(), summary.noStatus(), percent(summary.approved(), summary.products()),
                summary.withIssues(), quotaMax);
        List<MetriksEvent> events = new ArrayList<>();
        for (int i = 0; i < VERDICT_EVENTS.size(); i++) {
            String[] e = VERDICT_EVENTS.get(i);
            Map<String, Object> params = new LinkedHashMap<>(base);
            if (V_ISSUES.equals(e[0])) {
                params.put("rows", issueRows);
            } else if (V_QUOTA.equals(e[0])) {
                params.put("rows", quotaRows);
            }
            events.add(new MetriksEvent(e[0], e[1], e[2], summary.products() == 0
                    && V_APPROVED_PER_100.equals(e[0]) ? null : values.get(i), verdictUnit(e[0]),
                    MetriksEvent.STATUS_OK, null, null, params, GROUPS, VERDICT_TAGS));
        }
        return events;
    }

    private static List<MetriksEvent> verdictWithoutFigures(String state, String marker, String why) {
        return VERDICT_EVENTS.stream().map(e -> new MetriksEvent(e[0], e[1] + marker, e[2] + why, null,
                verdictUnit(e[0]), MetriksEvent.STATUS_OK, null, null, new LinkedHashMap<>(Map.of("state", state)),
                GROUPS, VERDICT_TAGS)).toList();
    }

    private static List<MetriksEvent> verdictErrors(String message, Map<String, Object> params) {
        return VERDICT_EVENTS.stream().map(e -> new MetriksEvent(e[0], e[1], e[2], null, verdictUnit(e[0]),
                MetriksEvent.STATUS_ERROR, message, null, new LinkedHashMap<>(params), GROUPS, VERDICT_TAGS)).toList();
    }

    private static String verdictUnit(String id) {
        return V_APPROVED_PER_100.equals(id) || V_QUOTA.equals(id) ? PERCENT : UNIT;
    }

    /** @return {@code part / total} in %, one decimal; 0 when {@code total} is 0 */
    private static double percent(long part, long total) {
        return total == 0 ? 0 : Math.round(part * 1000.0 / total) / 10.0;
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static MetriksEvent ok(String id, String name, String description, Number value,
            Map<String, Object> params, List<String> tags) {
        return new MetriksEvent(id, name, description, value, UNIT, MetriksEvent.STATUS_OK, null, null,
                new LinkedHashMap<>(params), GROUPS, tags);
    }

    private static MetriksEvent error(String id, String name, String description, String message,
            Map<String, Object> params, List<String> tags) {
        return new MetriksEvent(id, name, description, null, UNIT, MetriksEvent.STATUS_ERROR, message, null,
                new LinkedHashMap<>(params), GROUPS, tags);
    }

    /**
     * @param iso an ISO-8601 instant, may be null
     * @return the instant truncated to the second, or null when absent or not an instant
     */
    static String toSecond(String iso) {
        if (iso == null) {
            return null;
        }
        try {
            return Instant.parse(iso).truncatedTo(ChronoUnit.SECONDS).toString();
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
