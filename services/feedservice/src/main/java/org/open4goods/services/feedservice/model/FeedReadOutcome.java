package org.open4goods.services.feedservice.model;

/**
 * Outcome of one read of a feed URL, recorded in the api feed read journal (GOU-4801).
 */
public enum FeedReadOutcome {

	/** The file was downloaded and read to its end, with at least one line. */
	OK,

	/**
	 * The read gave no usable picture of the feed: download failure, missing or empty file (no line read, a header
	 * alone included), or an exception or {@link Error} that stopped the read (decompression, opening, XML stream).
	 * Errors on single lines do not fail the read.
	 */
	FAILED,

	/** The api stopped during the read (download or parsing). */
	INTERRUPTED
}
