package org.open4goods.services.referencedatasets.service;

import java.util.Locale;

/**
 * Thrown when a run reads fewer rows than {@code min-rows-ratio} allows against the previous
 * snapshot: the run stops before any write.
 */
public class ReferenceRowCountException extends Exception {

    private static final long serialVersionUID = 1L;

    private final String sourceId;
    private final long previousRowCount;
    private final long rowCount;
    private final double minRowsRatio;

    /**
     * @param sourceId         identifier of the source
     * @param previousRowCount row count of the previous snapshot
     * @param rowCount         row count of this run
     * @param minRowsRatio     configured ratio
     */
    public ReferenceRowCountException(String sourceId, long previousRowCount, long rowCount, double minRowsRatio) {
        super(String.format(Locale.ROOT,
                "Reference source %s read %d rows, fewer than %.2f x %d of the previous snapshot: run stopped before any write",
                sourceId, rowCount, minRowsRatio, previousRowCount));
        this.sourceId = sourceId;
        this.previousRowCount = previousRowCount;
        this.rowCount = rowCount;
        this.minRowsRatio = minRowsRatio;
    }

    public String getSourceId() {
        return sourceId;
    }

    public long getPreviousRowCount() {
        return previousRowCount;
    }

    public long getRowCount() {
        return rowCount;
    }

    public double getMinRowsRatio() {
        return minRowsRatio;
    }
}
