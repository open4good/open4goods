package org.open4goods.model.impactscore;

import java.util.List;

import org.springframework.data.annotation.Id;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;

/**
 * ImpactScore of one product over time (GOU-5827), one point per week. Derived from the daily files of the history
 * (GOU-5818), from which the whole index can be rebuilt: never the source of truth. Built by
 * {@link ImpactScoreHistoryBuilder}. Kept out of the product document and of its mapping.
 *
 * @param gtin       barcode, without leading zeros: the id of the product, and of this document
 * @param verticalId vertical of the last point
 * @param points     one point per ISO week where the product was rated, oldest first: its last rated day
 * @param noteSince  first day ({@code yyyy-MM-dd}) of the score displayed today, under the same methodology version
 * @param lastChange last change of the displayed score, on {@code noteSince}; {@code null} when none is known
 */
@Document(indexName = ImpactScoreHistory.INDEX_NAME, createIndex = false)
public record ImpactScoreHistory(
		@Id @Field(type = FieldType.Keyword) String gtin,
		@Field(type = FieldType.Keyword) String verticalId,
		@Field(type = FieldType.Object, enabled = false) List<Point> points,
		@Field(type = FieldType.Keyword) String noteSince,
		@Field(type = FieldType.Object, enabled = false) Change lastChange) {

	/** Name of the Elasticsearch index. */
	public static final String INDEX_NAME = "impactscore-history";

	/** Why the displayed score changed. */
	public enum Cause {
		/** Same version, same scale, same model: only the data of the product can have moved the score. */
		PRODUCT_DATA,
		/** The methodology version changed. */
		NEW_VERSION,
		/**
		 * Same version, but the scale moved or is not known, or the product entered or left a model that shares one score
		 * (GOU-5976): the product may not have changed at all.
		 */
		UNKNOWN
	}

	/**
	 * One week of the product.
	 *
	 * @param date               day of the score, {@code yyyy-MM-dd}
	 * @param score              ImpactScore on a 0 to 20 scale
	 * @param placedAfter        ranked products of the vertical placed strictly after it; {@code null} when not ranked
	 * @param ratedCount         ranked products of the vertical, itself included; {@code null} when not ranked
	 * @param methodologyVersion ImpactScore methodology version
	 * @param scaleId            fingerprint of the scale of the day; {@code null} when not known
	 */
	public record Point(String date, double score, Long placedAfter, Long ratedCount, int methodologyVersion,
			String scaleId) {
	}

	/**
	 * A change of the displayed score.
	 *
	 * @param date               first day of the new score, {@code yyyy-MM-dd}
	 * @param previousScore      score before, on a 0 to 20 scale
	 * @param score              score after, on a 0 to 20 scale
	 * @param cause              why
	 * @param methodologyVersion ImpactScore methodology version after the change
	 */
	public record Change(String date, double previousScore, double score, Cause cause, int methodologyVersion) {
	}
}
