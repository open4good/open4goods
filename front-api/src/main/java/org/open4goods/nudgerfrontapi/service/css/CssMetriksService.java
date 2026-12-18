package org.open4goods.nudgerfrontapi.service.css;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.regex.Pattern;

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

/**
 * Metriks schema 2.0 events of the Google CSS work (GOU-4498), served by {@code GET /api/metriks/css}: the
 * eligibility of the last persisted dry run report and the synchronisation figures of its files (GOU-4497).
 * <ul>
 * <li>Reads files only: never starts a dry run, never scans the index, never calls Google.</li>
 * <li>Aggregates only: counts per vertical and per reason, never a GTIN.</li>
 * <li>Every event id is emitted whatever the state, so the series stay continuous; {@code params.state} says what the
 * value means ({@code ok}, {@code no_report}, {@code sync_disabled}, {@code css_disabled}, {@code unreadable}), and
 * the name carries the same marker because the {@code /metriks} card does not show {@code params}.</li>
 * <li>A missing report, a disabled synchronisation or a disabled CSS module are {@code ok} events (no red on the
 * page); only a file that exists and cannot be read gives {@code error}, with a fixed message (the details, file
 * path included, go to the WARN log, never to the response).</li>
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
        List<MetriksEvent> events = new ArrayList<>(eligibilityEvents());
        events.addAll(syncEvents());
        return MetriksResponse.of(new MetriksPeriod(today, today), events);
    }

    // ------------------------------------------------------------------
    // Eligibility (persisted dry run report)
    // ------------------------------------------------------------------

    private List<MetriksEvent> eligibilityEvents() {
        CssDryRunService service = properties.isEnabled() ? dryRunService.get() : null;
        if (service == null) {
            return eligibilityWithoutReport(STATE_CSS_DISABLED, " (CSS désactivé)",
                    "Module CSS désactivé dans cet environnement (front.css.enabled=false) : aucun mode à blanc.");
        }
        PersistedReport read;
        try {
            read = service.readPersistedReport();
        } catch (RuntimeException e) {
            LOGGER.warn("CSS Metriks: dry run report read failed: {}", e.toString());
            read = new PersistedReport(PersistedReport.State.UNREADABLE, null);
        }
        return switch (read.state()) {
            case PRESENT -> safeEligibilityFromReport(read.report());
            case ABSENT -> eligibilityWithoutReport(STATE_NO_REPORT, " (aucun rapport)",
                    "Aucun rapport de mode à blanc persisté : aucun passage n'est encore terminé.");
            case UNREADABLE -> eligibilityErrors();
        };
    }

    /** A report that parses but holds a null vertical or count is a failure too, never a 500. */
    private List<MetriksEvent> safeEligibilityFromReport(CssDryRunReport report) {
        try {
            return eligibilityFromReport(report);
        } catch (RuntimeException e) {
            LOGGER.warn("CSS Metriks: dry run report inconsistent: {}", e.toString());
            return eligibilityErrors();
        }
    }

    private List<MetriksEvent> eligibilityFromReport(CssDryRunReport report) {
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
        verticals.forEach((vertical, v) -> {
            if (!ID_SEGMENT.matcher(vertical).matches()) {
                return;
            }
            Map<String, Object> params = new LinkedHashMap<>(base);
            params.put("vertical", vertical);
            events.add(ok(VERTICAL_PREFIX + vertical + ".eligible", "CSS : fiches éligibles, " + vertical,
                    "Fiches éligibles de la verticale au dernier mode à blanc (generatedAt dans params).",
                    v.eligible(), params, ELIGIBILITY_TAGS));
            events.add(ok(VERTICAL_PREFIX + vertical + ".examined", "CSS : fiches examinées, " + vertical,
                    "Fiches examinées de la verticale au dernier mode à blanc (generatedAt dans params).",
                    v.examined(), params, ELIGIBILITY_TAGS));
        });
        return events;
    }

    private List<MetriksEvent> eligibilityWithoutReport(String state, String marker, String why) {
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
        return events;
    }

    private List<MetriksEvent> eligibilityErrors() {
        Map<String, Object> params = Map.of("state", STATE_UNREADABLE);
        List<MetriksEvent> events = new ArrayList<>();
        events.add(error(ELIGIBLE, eligibleName(""), eligibleDescription(), REPORT_UNREADABLE, params,
                ELIGIBILITY_TAGS));
        events.add(error(EXAMINED, examinedName(""), examinedDescription(), REPORT_UNREADABLE, params,
                ELIGIBILITY_TAGS));
        for (CssExclusionReason reason : CssExclusionReason.values()) {
            events.add(error(excludedId(reason), excludedName(reason, ""), excludedDescription(reason),
                    REPORT_UNREADABLE, withReason(params, reason), ELIGIBILITY_TAGS));
        }
        return events;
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
        };
    }

    // ------------------------------------------------------------------
    // Synchronisation (state file and run history)
    // ------------------------------------------------------------------

    private List<MetriksEvent> syncEvents() {
        CssSyncStatsService stats = properties.isEnabled() ? syncStatsService.get() : null;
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

        List<MetriksEvent> events = new ArrayList<>(heldEvents(stats, base, marker, why));
        events.addAll(windowEvents(stats, base, marker, why));
        return events;
    }

    private List<MetriksEvent> heldEvents(CssSyncStatsService stats, Map<String, Object> base, String marker,
            String why) {
        try {
            return heldEvents(stats.heldProducts(WINDOW), base, marker, why);
        } catch (IOException | RuntimeException e) {
            // Unreadable file, or figures that cannot be built (a null count): a failure, never a 500.
            LOGGER.warn("CSS Metriks: synchronisation state unreadable: {}", e.toString());
            Map<String, Object> params = errorParams(base);
            return List.of(
                    error(HELD, heldName(""), heldDescription(), STATE_FILE_UNREADABLE, params, SYNC_TAGS),
                    error(EXPIRING, expiringName(""), expiringDescription(), STATE_FILE_UNREADABLE, params,
                            SYNC_TAGS));
        }
    }

    private List<MetriksEvent> heldEvents(CssSyncStatsService.HeldProducts held, Map<String, Object> base,
            String marker, String why) {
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
        byVertical.forEach((vertical, count) -> {
            if (!ID_SEGMENT.matcher(vertical).matches()) {
                return;
            }
            Map<String, Object> params = new LinkedHashMap<>(base);
            params.put("vertical", vertical);
            events.add(ok(HELD_VERTICAL_PREFIX + vertical + ".held", "CSS : fiches détenues par Google, " + vertical
                    + marker, "Fiches de la verticale détenues par Google (expiration non passée)." + why, count,
                    params, SYNC_TAGS));
        });
        return events;
    }

    private List<MetriksEvent> windowEvents(CssSyncStatsService stats, Map<String, Object> base, String marker,
            String why) {
        try {
            return windowEvents(stats.lastRuns(WINDOW), base, marker, why);
        } catch (RuntimeException e) {
            // Figures that cannot be built (a null reason or count): a failure, never a 500.
            LOGGER.warn("CSS Metriks: synchronisation history unreadable: {}", e.toString());
            Map<String, Object> params = errorParams(base);
            return List.of(
                    error(INSERTED, insertedName(""), insertedDescription(), HISTORY_UNREADABLE, params, SYNC_TAGS),
                    error(RENEWED, renewedName(""), renewedDescription(), HISTORY_UNREADABLE, params, SYNC_TAGS),
                    error(DELETED, deletedName(""), deletedDescription(), HISTORY_UNREADABLE, params, SYNC_TAGS),
                    error(REJECTED, rejectedName(""), rejectedDescription(), HISTORY_UNREADABLE, params, SYNC_TAGS),
                    error(RUNS, runsName(""), runsDescription(), HISTORY_UNREADABLE, params, SYNC_TAGS));
        }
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

        return List.of(
                ok(INSERTED, insertedName(marker), insertedDescription() + why, window.inserted(), params, SYNC_TAGS),
                ok(RENEWED, renewedName(marker), renewedDescription() + why, window.renewed(), params, SYNC_TAGS),
                ok(DELETED, deletedName(marker), deletedDescription() + why, window.deleted(), params, SYNC_TAGS),
                ok(REJECTED, rejectedName(marker), rejectedDescription() + why, rejectedTotal, rejectedParams,
                        SYNC_TAGS),
                ok(RUNS, runsName(marker), runsDescription() + why, window.runs(), params, SYNC_TAGS));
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
                ok(RUNS, runsName(marker), runsDescription() + why, null, params, SYNC_TAGS));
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
        return "Suppressions envoyées par les passages terminés dans les 24 h.";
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
