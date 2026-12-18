package org.open4goods.nudgerfrontapi.service.css;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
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
     * @return the stored runs, oldest first; empty with a WARN log when the file is missing or unreadable
     */
    public List<Run> load() {
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        try {
            History history = json.readValue(file.toFile(), History.class);
            return history == null || history.runs() == null ? List.of()
                    : history.runs().stream().filter(r -> r != null && r.finishedAt() != null && r.report() != null)
                            .sorted(Comparator.comparing(r -> Instant.parse(r.finishedAt()))).toList();
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("CSS synchronisation history {} unreadable, ignored: {}", file, e.getMessage());
            return List.of();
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
