package org.open4goods.services.opendata.service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Duration of one open data pass (GOU-3237): one WARN line, at most, when the pass lasts longer than
 * {@code open-data-config.expected-max-duration}, with the elapsed time and the last progress; and the duration of each
 * step (main pass, impact pass, publication) for the summary line logged at the end. The pass is never stopped.
 */
final class GenerationDurationWatch {

    private static final Logger LOGGER = LoggerFactory.getLogger(GenerationDurationWatch.class);

    private final Duration expectedMaxDuration;
    private final LongSupplier nanoTime;
    private final long startNanos;
    private final AtomicBoolean warned = new AtomicBoolean(false);
    private final Map<String, Duration> steps = new LinkedHashMap<>();
    private volatile String progress = "starting";
    private volatile String outcome = "ended";

    /**
     * @param expectedMaxDuration duration beyond which the WARN line is logged; zero, negative or null disables it
     * @param nanoTime  monotonic clock, in nanoseconds
     */
    GenerationDurationWatch(Duration expectedMaxDuration, LongSupplier nanoTime) {
        this.expectedMaxDuration = expectedMaxDuration;
        this.nanoTime = nanoTime;
        this.startNanos = nanoTime.getAsLong();
    }

    GenerationDurationWatch(Duration expectedMaxDuration) {
        this(expectedMaxDuration, System::nanoTime);
    }

    /**
     * Records the current step or progress line, quoted in the WARN line.
     */
    void progress(String progress) {
        if (progress != null) {
            this.progress = progress;
        }
    }

    /**
     * Records the outcome of the pass, written in {@link #summary()}.
     */
    void outcome(String outcome) {
        this.outcome = outcome;
    }

    /**
     * Records the duration of a finished step, for {@link #summary()}.
     */
    synchronized void step(String name, Duration duration) {
        steps.put(name, duration);
    }

    Duration elapsed() {
        return Duration.ofNanos(nanoTime.getAsLong() - startNanos);
    }

    /**
     * Logs the WARN line the first time the pass is found longer than the bound.
     *
     * @return the logged line, or {@code null} when the bound is not reached or the line was already logged
     */
    String check() {
        if (expectedMaxDuration == null || expectedMaxDuration.isZero() || expectedMaxDuration.isNegative()) {
            return null;
        }
        Duration elapsed = elapsed();
        if (elapsed.compareTo(expectedMaxDuration) <= 0 || warned.getAndSet(true)) {
            return null;
        }
        String line = "Open data generation still running after " + ExportProgress.format(elapsed) + " (bound "
                + ExportProgress.format(expectedMaxDuration) + ", not stopped): " + progress;
        LOGGER.warn(line);
        return line;
    }

    /**
     * @return the summary line: outcome, total duration and the duration of each recorded step
     */
    synchronized String summary() {
        StringJoiner parts = new StringJoiner(", ");
        steps.forEach((name, duration) -> parts.add(name + " " + ExportProgress.format(duration)));
        return "Open data generation " + outcome + " in " + ExportProgress.format(elapsed()) + " ("
                + (steps.isEmpty() ? "no step finished" : parts.toString()) + ")";
    }
}
