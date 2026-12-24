package org.open4goods.api.model;

/**
 * Why a feed pass ({@link FeedPass}) makes no offer of its group expire (GOU-4953): the first cause seen, a pass being
 * incomplete as soon as one of its feeds has no valid read.
 */
public enum PassIncompleteCause {

	/**
	 * The api stopped during the pass: a feed was still queued or being read, or the fragments of a read ended
	 * {@code OK} were not all aggregated. All of them were lost with the memory of the api.
	 */
	RESTART,

	/** The read of a feed ended {@code FAILED}. */
	READ_FAILED,

	/** The aggregation of a batch holding fragments of a read failed: some of its offers were not refreshed. */
	BATCH_FAILED,

	/** The fragments of a read were not aggregated within {@code api.offer-expiry.settle-timeout}. */
	SETTLE_TIMEOUT,

	/** A read indexed fewer offers than {@code api.offer-expiry.min-volume-ratio} of the median before it. */
	VOLUME_DROP,

	/** A read has no {@code OK} read before it to judge its volume against. */
	NO_REFERENCE,

	/**
	 * A feed does not give the whole catalogue: its read, or an {@code OK} read before it still in the journal, was cut at
	 * a round number of lines ({@link FeedRead#capped()}, GOU-5035).
	 */
	NOT_EXHAUSTIVE,

	/** A feed of the group is configured without URL. */
	NO_URL,

	/**
	 * A newer pass started while a feed had no settled read of this one: already queued by an earlier pass, for
	 * instance. Never written in the journal, it is deduced when the passes are counted.
	 */
	NOT_READ
}
