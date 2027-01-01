package org.open4goods.api.services;

import java.time.Duration;

/**
 * Third field of a record of the feed line registry (ADR 0030): the date the line was seen and, in mode {@code on} only
 * (GOU-5707), what is known of the write of its offer. In {@code measure} it is the date alone.
 *
 * <pre>
 * bits  0-41  date seen, epoch ms
 * bits 42-56  day (UTC, since 1970) of the read whose write Elasticsearch confirmed, 0 when none is confirmed
 * bit  57     the line carries an offer: a skipped line counts in the activity of its datasource
 * bit  58     observations only: the line was skipped, its write is the one the state knows
 * </pre>
 *
 * An entry without a confirmed day is never skipped: its line is sent again at the next read.
 */
final class FeedLineStamp {

	private static final int DAY_SHIFT = 42;

	private static final long SEEN = (1L << DAY_SHIFT) - 1;

	private static final long DAY = ((1L << 15) - 1) << DAY_SHIFT;

	private static final long OFFER = 1L << 57;

	private static final long SKIPPED = 1L << 58;

	private static final long DAY_MILLIS = Duration.ofDays(1).toMillis();

	private FeedLineStamp() {
	}

	/** A line sent to indexation, its write not confirmed. */
	static long sent(long seenAt) {
		return seenAt;
	}

	/** A line skipped. */
	static long skipped(long seenAt) {
		return seenAt | SKIPPED;
	}

	/** A line whose write is confirmed. */
	static long written(long seenAt, long day, boolean offer) {
		return seenAt | day << DAY_SHIFT & DAY | (offer ? OFFER : 0);
	}

	static long seenAt(long stamp) {
		return stamp & SEEN;
	}

	static boolean isWritten(long stamp) {
		return (stamp & DAY) != 0;
	}

	static long writtenDay(long stamp) {
		return (stamp & DAY) >>> DAY_SHIFT;
	}

	/** @return whether an observation is a line skipped by its run */
	static boolean isSkipped(long stamp) {
		return (stamp & SKIPPED) != 0;
	}

	static boolean isOffer(long stamp) {
		return (stamp & OFFER) != 0;
	}

	/** @return the day of a date, UTC: the day of a run is that of its start, whatever the time its lines are read */
	static long dayOf(long epochMillis) {
		return Math.floorDiv(epochMillis, DAY_MILLIS);
	}

	/** Two observations of the same line in a run: one confirmed write is enough, one line sent makes it not skipped. */
	static long sameRun(long a, long b) {
		return Math.max(seenAt(a), seenAt(b)) | Math.max(a & DAY, b & DAY) | (a | b) & OFFER | a & b & SKIPPED;
	}

	/** New entry of a line observed by a run: a skipped line keeps the write the state knows, a sent one needs its own. */
	static long merged(long observed, long state) {
		long write = (observed & SKIPPED) != 0 ? state : observed;
		return Math.max(seenAt(observed), seenAt(state)) | write & (DAY | OFFER);
	}

	/** The same entry, its write no longer trusted. */
	static long unconfirmed(long stamp) {
		return seenAt(stamp);
	}
}
