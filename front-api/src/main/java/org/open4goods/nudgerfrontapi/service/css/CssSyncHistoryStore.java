package org.open4goods.nudgerfrontapi.service.css;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Bounded history of the completed synchronisation runs (GOU-4497), next to the state file
 * ({@code <state>-history.json}): {@link CssSyncService#lastReport()} is lost at restart, this file is not. Kept: the
 * runs of the last {@link #RETENTION}, at most {@link #MAX_RUNS}. Written atomically by the sync run only, which
 * holds the state lock; readers see the previous file or the new one.
 */
public class CssSyncHistoryStore {

    /** Runs older than this are dropped at each append. */
    static final Duration RETENTION = Duration.ofDays(30);

    /** Maximum number of runs kept (4 a day with the default 6 h interval). */
    static final int MAX_RUNS = 500;

    private static final Logger LOGGER = LoggerFactory.getLogger(CssSyncHistoryStore.class);

    /**
     * @param finishedAt ISO instant of the end of the run
     * @param report     counters of the run (no GTIN)
     */
    public record Run(String finishedAt, CssSyncReport report) {
    }

    /** @param runs runs, oldest first */
    record History(List<Run> runs) {
    }

    private final Path file;
    private final Duration retention;
    private final int maxRuns;
    private final ObjectMapper json = new ObjectMapper();

    CssSyncHistoryStore(Path file, Duration retention, int maxRuns) {
        this.file = file;
        this.retention = retention;
        this.maxRuns = maxRuns;
    }

    /**
     * @param stateFile state file of the synchronisation ({@code front.css.sync.state-file})
     * @return the history stored next to it
     */
    public static CssSyncHistoryStore nextTo(Path stateFile) {
        String name = stateFile.getFileName().toString();
        String stem = name.endsWith(".json") ? name.substring(0, name.length() - 5) : name;
        return new CssSyncHistoryStore(stateFile.resolveSibling(stem + "-history.json"), RETENTION, MAX_RUNS);
    }

    /**
     * Lenient read, for {@link #append}: an unreadable history is replaced by the next run (GOU-4497).
     *
     * @return the stored runs, oldest first; empty with a WARN log when the file is missing or unreadable
     */
    public List<Run> load() {
        try {
            return parse(false);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("CSS synchronisation history {} unreadable, ignored: {}", file, e.getMessage());
            return List.of();
        }
    }

    /**
     * Strict read, for the figures ({@link CssSyncStatsService#lastRuns}, GOU-4498): a missing file is no run, a file
     * that cannot be read is a failure, not an empty history. Same parsing as {@link #load()} (an unknown field fails
     * both), but nothing is skipped: a {@code null} document or run list, a run without end or report, an invalid end
     * instant or a path that is not a regular file fail too. A history this reads is the one the next run keeps.
     *
     * @return the stored runs, oldest first; empty when the file does not exist
     * @throws IOException when the file exists but is not a regular file, cannot be read or holds an invalid run
     */
    public List<Run> read() throws IOException {
        try {
            return parse(true);
        } catch (RuntimeException e) {
            throw new IOException("invalid run in " + file.getFileName() + ": " + e.getMessage(), e);
        }
    }

    /**
     * @param strict false for {@link #load()} (unchanged GOU-4497 behaviour: skips what it cannot use), true for
     *               {@link #read()}
     */
    private List<Run> parse(boolean strict) throws IOException {
        if (!Files.isRegularFile(file)) {
            if (strict && !Files.notExists(file)) {
                throw new IOException(file.getFileName() + " is not a regular file");
            }
            return List.of();
        }
        History history = json.readValue(file.toFile(), History.class);
        if (history == null || history.runs() == null) {
            if (strict) {
                throw new IOException(file.getFileName() + " holds no run list");
            }
            return List.of();
        }
        if (strict) {
            for (Run run : history.runs()) {
                if (run == null || run.finishedAt() == null || run.report() == null) {
                    throw new IOException(file.getFileName() + " holds a run without end or report");
                }
                // The sort below parses only when it compares: a single run would not be checked
                Instant.parse(run.finishedAt());
            }
        }
        List<Run> runs = history.runs().stream()
                .filter(r -> r != null && r.finishedAt() != null && r.report() != null && hasValidEnd(r)).toList();
        return runs.stream().sorted(Comparator.comparing(r -> Instant.parse(r.finishedAt()))).toList();
    }

    /**
     * The sort parses only when it compares: a single run with an invalid end would reach {@link #append} and fail
     * the synchronisation run (GOU-4509). Skipped with a WARN instead; {@link #read()} has already failed on it.
     */
    private boolean hasValidEnd(Run run) {
        try {
            Instant.parse(run.finishedAt());
            return true;
        } catch (DateTimeParseException e) {
            LOGGER.warn("CSS synchronisation history {}: run with invalid end {} ignored", file, run.finishedAt());
            return false;
        }
    }

    /**
     * Adds a run, drops the runs older than the retention and the oldest beyond the maximum, then replaces the file.
     *
     * @param finishedAt end of the run
     * @param report     counters of the run
     * @throws IOException when the file cannot be written
     */
    public synchronized void append(Instant finishedAt, CssSyncReport report) throws IOException {
        Instant from = finishedAt.minus(retention);
        List<Run> runs = new ArrayList<>(
                load().stream().filter(r -> !Instant.parse(r.finishedAt()).isBefore(from)).toList());
        runs.add(new Run(finishedAt.toString(), report));
        if (runs.size() > maxRuns) {
            runs = new ArrayList<>(runs.subList(runs.size() - maxRuns, runs.size()));
        }
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        json.writeValue(tmp.toFile(), new History(runs));
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
