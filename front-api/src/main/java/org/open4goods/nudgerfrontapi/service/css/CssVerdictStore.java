package org.open4goods.nudgerfrontapi.service.css;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

import org.open4goods.nudgerfrontapi.config.properties.CssProperties;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Files of the verdict of Google (GOU-4496), in {@code <front.css.output-directory>/verdict}: one
 * {@code AAAA-MM-JJ.ndjson} a day (one line per GTIN, kept {@link #RETENTION_DAYS} days) and {@code summary.json}
 * (totals of the last read). Every file is replaced atomically.
 */
public class CssVerdictStore {

    /** Days of NDJSON files kept. */
    static final int RETENTION_DAYS = 30;

    private static final String SUMMARY = "summary.json";
    private static final String NDJSON = ".ndjson";

    private final Path directory;
    private final ObjectMapper json = new ObjectMapper();

    CssVerdictStore(Path directory) {
        this.directory = directory;
    }

    /**
     * @param properties CSS settings
     * @return the store of {@code front.css.output-directory}
     */
    public static CssVerdictStore of(CssProperties properties) {
        return new CssVerdictStore(Path.of(properties.getOutputDirectory()).resolve("verdict"));
    }

    /** @return a temporary file of the directory, created with it, to fill then {@link #publishDay publish} */
    Path newTemporaryFile() throws IOException {
        Files.createDirectories(directory);
        return Files.createTempFile(directory, "read-", NDJSON + ".tmp");
    }

    /** Replaces the file of {@code day} by {@code tmp}, then drops the files older than the retention. */
    void publishDay(Path tmp, LocalDate day) throws IOException {
        Files.move(tmp, directory.resolve(day + NDJSON), StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE);
        LocalDate oldest = day.minusDays(RETENTION_DAYS - 1);
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*" + NDJSON)) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                try {
                    if (LocalDate.parse(name.substring(0, name.length() - NDJSON.length())).isBefore(oldest)) {
                        Files.deleteIfExists(file);
                    }
                } catch (DateTimeParseException e) {
                    // Not a file of a day: left alone
                }
            }
        }
    }

    void writeSummary(CssVerdictSummary summary) throws IOException {
        Files.createDirectories(directory);
        Path tmp = directory.resolve(SUMMARY + ".tmp");
        json.writeValue(tmp.toFile(), summary);
        Files.move(tmp, directory.resolve(SUMMARY), StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE);
    }

    /**
     * @return the totals of the last read, null when no read has ended yet
     * @throws IOException when the file exists but cannot be read
     */
    public CssVerdictSummary readSummary() throws IOException {
        Path file = directory.resolve(SUMMARY);
        if (Files.notExists(file)) {
            return null;
        }
        CssVerdictSummary summary = json.readValue(file.toFile(), CssVerdictSummary.class);
        if (summary == null || summary.readAt() == null) {
            throw new IOException(SUMMARY + " holds no read");
        }
        return summary;
    }
}
