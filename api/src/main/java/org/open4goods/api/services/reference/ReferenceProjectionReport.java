package org.open4goods.api.services.reference;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.TreeMap;

import org.open4goods.services.referencedatasets.model.ReferenceImportReport;

/**
 * Report of one projection pass of a reference source (GOU-3308): the import counters of the source, then what the
 * projection did with each record it had to read again (new, changed, or pending from the previous pass). Filled by
 * the single projection thread, published once finished.
 */
public class ReferenceProjectionReport {

	/** What a record read again by the projection led to. */
	public enum Outcome {
		/** Attached by GTIN and projected. */
		MATCHED_GTIN,
		/** Attached by brand and model within its vertical, and projected. */
		MATCHED_BRAND_MODEL,
		/** Several products remain, or the product already carries another record of the source: rejected. */
		AMBIGUOUS,
		/** The GTIN matches, but the vertical of the source contradicts the vertical of the product: rejected. */
		CATEGORY_CONFLICT,
		/** No product yet: kept pending and tried again at the next pass. */
		PENDING,
		/** Attached by family key (P0-12) and projected onto the products of its family it takes. */
		MATCHED_FAMILY,
		/**
		 * Attached by family key, but every product of its family goes to a record of the source it yields to, or stays
		 * without value for a tie: kept pending.
		 */
		OUTRANKED,
		/** Named exactly by the EPREL model of a product of its vertical (GOU-5621), and projected. */
		MATCHED_EPREL_MODEL
	}

	/** Key of {@link #getByVertical()} for the records without vertical. */
	public static final String NO_VERTICAL = "none";

	private final String sourceId;
	private final boolean dryRun;
	private final ReferenceImportReport importReport;
	private final Map<Outcome, Long> outcomes = new EnumMap<>(Outcome.class);
	private final Map<String, Map<Outcome, Long>> byVertical = new TreeMap<>();
	private long unchanged;
	private long ended;
	private long inconsistentVertical;
	private long retractedProducts;
	private long modifiedProducts;
	private long familyConflicts;
	private long notCertified;
	private long nearModels;
	private String error;

	/**
	 * @param sourceId     identifier of the source
	 * @param dryRun       {@code true} when nothing is written
	 * @param importReport counters of the read of the source
	 */
	public ReferenceProjectionReport(String sourceId, boolean dryRun, ReferenceImportReport importReport) {
		this.sourceId = sourceId;
		this.dryRun = dryRun;
		this.importReport = importReport;
	}

	/**
	 * Counts the outcome of one record.
	 *
	 * @param vertical vertical of the record, {@code null} when none
	 * @param outcome  what the record led to
	 */
	void count(String vertical, Outcome outcome) {
		outcomes.merge(outcome, 1L, Long::sum);
		byVertical.computeIfAbsent(vertical == null ? NO_VERTICAL : vertical, k -> new EnumMap<>(Outcome.class))
				.merge(outcome, 1L, Long::sum);
	}

	void unchanged(long count) {
		unchanged = count;
	}

	void ended() {
		ended++;
	}

	void inconsistentVertical() {
		inconsistentVertical++;
	}

	void retracted() {
		retractedProducts++;
	}

	void modified() {
		modifiedProducts++;
	}

	void familyConflict() {
		familyConflicts++;
	}

	void notCertified() {
		notCertified++;
	}

	void nearModel() {
		nearModels++;
	}

	void fail(String message) {
		error = message;
	}

	public String getSourceId() {
		return sourceId;
	}

	public boolean isDryRun() {
		return dryRun;
	}

	/** @return lines read, rejections by reason, valid GTINs, removed records, abort reason */
	public ReferenceImportReport getImport() {
		return importReport;
	}

	/** @return records read again, by outcome */
	public Map<Outcome, Long> getOutcomes() {
		return outcomes;
	}

	/** @return records read again, by vertical of the source ({@value #NO_VERTICAL} without vertical) and outcome */
	public Map<String, Map<Outcome, Long>> getByVertical() {
		return byVertical;
	}

	/** @return records skipped because their content hash is unchanged and already projected */
	public long getUnchanged() {
		return unchanged;
	}

	/** @return records the source marks as ended in this pass */
	public long getEnded() {
		return ended;
	}

	/**
	 * @return records attached by GTIN while only one side has a vertical (the source or the product): projected,
	 *         since the GTIN prevails, and counted for review
	 */
	public long getInconsistentVertical() {
		return inconsistentVertical;
	}

	/** @return products whose data of the source was removed (record disappeared or ended) */
	public long getRetractedProducts() {
		return retractedProducts;
	}

	/** @return products written (or that would be written, in dry run), retracted ones included */
	public long getModifiedProducts() {
		return modifiedProducts;
	}

	/** @return products linked by family records that tie with different attributes: left without value */
	public long getFamilyConflicts() {
		return familyConflicts;
	}

	/** @return products of an EPREL model rule that no record names: they take the absence record (GOU-5621) */
	public long getNotCertified() {
		return notCertified;
	}

	/** @return products of an EPREL model rule that a record names near, not equal: left without value */
	public long getNearModels() {
		return nearModels;
	}

	public Instant getStartedAt() {
		return importReport.getStartedAt();
	}

	public Instant getFinishedAt() {
		return importReport.getFinishedAt();
	}

	/** @return duration of the pass in milliseconds, {@code null} while it runs */
	public Long getDurationMs() {
		Instant finishedAt = importReport.getFinishedAt();
		return finishedAt == null ? null : Duration.between(importReport.getStartedAt(), finishedAt).toMillis();
	}

	/** @return why the pass failed, {@code null} when it did not */
	public String getError() {
		return error;
	}

	@Override
	public String toString() {
		return "Reference projection of " + sourceId + (dryRun ? " (dry run)" : "") + ": "
				+ importReport.getLinesRead() + " lines read, " + unchanged + " unchanged, " + outcomes + ", "
				+ inconsistentVertical + " inconsistent verticals, " + ended + " ended, " + importReport.getRemoved()
				+ " removed, " + retractedProducts + " products retracted, " + modifiedProducts + " products modified, "
				+ familyConflicts + " family conflicts, " + notCertified + " not certified, " + nearModels
				+ " near models"
				+ (importReport.isAborted() ? ", aborted: " + importReport.getAbortReason() : "")
				+ (error == null ? "" : ", failed: " + error) + ", in " + getDurationMs() + " ms";
	}
}
