package org.open4goods.model.impactscore;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.open4goods.model.impactscore.ImpactScoreHistory.Cause;
import org.open4goods.model.impactscore.ImpactScoreHistory.Change;
import org.open4goods.model.impactscore.ImpactScoreHistory.Point;

/**
 * Builds the {@link ImpactScoreHistory} of one product from its rated days, given oldest first.
 *
 * <p>Two scores are compared as the site shows them, with one decimal. Two versions are never compared to say that a
 * score did not move: a new version always restarts {@link ImpactScoreHistory#noteSince()}.
 */
public class ImpactScoreHistoryBuilder {

	private final String gtin;
	private final List<Point> points = new ArrayList<>();

	private Point last;
	private String lastRevision;
	private String noteSince;
	private Change lastChange;

	/**
	 * @param gtin barcode, without leading zeros
	 */
	public ImpactScoreHistoryBuilder(String gtin) {
		this.gtin = Objects.requireNonNull(gtin, "gtin");
	}

	/**
	 * Adds a rated day, later than the ones already added.
	 *
	 * @param day                 the day
	 * @param methodologyRevision fingerprint of the matrix, may be {@code null}
	 * @return this builder
	 */
	public ImpactScoreHistoryBuilder add(Point day, String methodologyRevision) {
		if (last != null && day.date().compareTo(last.date()) <= 0) {
			throw new IllegalArgumentException("Day " + day.date() + " of " + gtin + " is not after " + last.date());
		}
		boolean sameNote = last != null && displayed(last.score()).compareTo(displayed(day.score())) == 0;
		if (last == null) {
			noteSince = day.date();
		} else if (!sameNote || last.methodologyVersion() != day.methodologyVersion()) {
			noteSince = day.date();
			lastChange = sameNote ? null
					: new Change(day.date(), last.score(), day.score(), cause(day, methodologyRevision),
							day.methodologyVersion());
		}
		if (last != null && week(last.date()).equals(week(day.date()))) {
			points.removeLast();
		}
		points.add(day);
		last = day;
		lastRevision = methodologyRevision;
		return this;
	}

	/**
	 * @param verticalId vertical of the product
	 * @return the history of the days added so far, at least one
	 */
	public ImpactScoreHistory build(String verticalId) {
		if (last == null) {
			throw new IllegalStateException("No rated day for " + gtin);
		}
		return new ImpactScoreHistory(gtin, verticalId, List.copyOf(points), noteSince, lastChange);
	}

	private Cause cause(Point day, String methodologyRevision) {
		if (last.methodologyVersion() != day.methodologyVersion()) {
			return Cause.NEW_VERSION;
		}
		boolean sameScale = day.scaleId() != null && day.scaleId().equals(last.scaleId())
				&& Objects.equals(lastRevision, methodologyRevision);
		return sameScale ? Cause.PRODUCT_DATA : Cause.UNKNOWN;
	}

	private static BigDecimal displayed(double score) {
		return BigDecimal.valueOf(score).setScale(1, RoundingMode.HALF_UP);
	}

	private static String week(String date) {
		LocalDate day = LocalDate.parse(date);
		return day.get(IsoFields.WEEK_BASED_YEAR) + "-" + day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
	}
}
