package org.open4goods.services.referencedatasets.model;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.atomic.LongAdder;

/**
 * Counters of one import run of a reference source, filled by the provider while it reads the
 * source and by the snapshot service. Thread-safe, so that a provider may read in parallel.
 */
public class ReferenceImportReport {

    /** Rejection reason of a code refused by {@code BarcodeValidationService}. */
    public static final String REJECTED_INVALID_GTIN = "INVALID_GTIN";

    /** Rejection reason of a record whose identifier was already read in the same run. */
    public static final String REJECTED_DUPLICATE_RECORD_ID = "DUPLICATE_RECORD_ID";

    private final String sourceId;
    private final Instant startedAt;
    private final LongAdder linesRead = new LongAdder();
    private final LongAdder validGtins = new LongAdder();
    private final LongAdder restrictedGtins = new LongAdder();
    private final LongAdder duplicatesArbitrated = new LongAdder();
    private final LongAdder removed = new LongAdder();
    private final Map<String, LongAdder> rejected = new ConcurrentHashMap<>();
    private final Set<String> unreadable = new ConcurrentSkipListSet<>();
    private volatile Instant finishedAt;
    private volatile String abortReason;

    /**
     * @param sourceId identifier of the source
     */
    public ReferenceImportReport(String sourceId) {
        this.sourceId = Objects.requireNonNull(sourceId, "sourceId");
        this.startedAt = Instant.now();
    }

    /** Counts one line (or source entry) read, whatever its outcome. */
    public void lineRead() {
        linesRead.increment();
    }

    /**
     * Counts one rejected line or code.
     *
     * @param reason short stable reason, e.g. {@link #REJECTED_INVALID_GTIN}
     */
    public void reject(String reason) {
        rejected.computeIfAbsent(Objects.requireNonNull(reason, "reason"), k -> new LongAdder()).increment();
    }

    /** Counts one code accepted by {@code BarcodeValidationService} (restricted codes included). */
    public void validGtin() {
        validGtins.increment();
    }

    /** Counts one valid code of a restricted GS1 class (in-store, coupon): never creates a product. */
    public void restrictedGtin() {
        restrictedGtins.increment();
    }

    /** Counts one duplicate resolved by the provider's deduplication rule. */
    public void duplicateArbitrated() {
        duplicatesArbitrated.increment();
    }

    /**
     * Counts records of the previous snapshot absent from this run.
     *
     * @param count number of removed records
     */
    public void removed(long count) {
        removed.add(count);
    }

    /**
     * Keeps a record that its source still holds and that this run could not read: its values stay as they are.
     *
     * @param recordId identifier of the record
     */
    public void unreadable(String recordId) {
        unreadable.add(recordId);
    }

    /**
     * Marks the run as stopped before any write.
     *
     * @param reason why the run stopped
     */
    public void abort(String reason) {
        this.abortReason = reason;
        finish();
    }

    /** Marks the end of the run. */
    public void finish() {
        if (finishedAt == null) {
            finishedAt = Instant.now();
        }
    }

    public String getSourceId() {
        return sourceId;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public long getLinesRead() {
        return linesRead.sum();
    }

    /**
     * @return rejected count per reason, sorted by reason
     */
    public Map<String, Long> getRejected() {
        Map<String, Long> counts = new TreeMap<>();
        rejected.forEach((reason, count) -> counts.put(reason, count.sum()));
        return counts;
    }

    public long getRejectedTotal() {
        return rejected.values().stream().mapToLong(LongAdder::sum).sum();
    }

    /** @return the records that could not be read, whose previous state is kept */
    public Set<String> getUnreadable() {
        return Set.copyOf(unreadable);
    }

    public long getValidGtins() {
        return validGtins.sum();
    }

    public long getRestrictedGtins() {
        return restrictedGtins.sum();
    }

    public long getDuplicatesArbitrated() {
        return duplicatesArbitrated.sum();
    }

    public long getRemoved() {
        return removed.sum();
    }

    /**
     * @return why the run stopped before any write, {@code null} when it did not
     */
    public String getAbortReason() {
        return abortReason;
    }

    public boolean isAborted() {
        return abortReason != null;
    }
}
