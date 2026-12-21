package org.open4goods.services.feedservice.model;

/**
 * Outcome of one read of a feed URL, recorded in the api feed read journal (GOU-4801).
 */
public enum FeedReadOutcome {

	/** The file was downloaded and read to its end without any reader error, and gave at least one offer. */
	OK,

	/**
	 * The read gave no usable picture of the feed: download failure, missing or empty file, an exception of the reader
	 * itself (an unclosed quote ends the reading of a CSV file before its end), an exception or {@link Error} that
	 * stopped the read (decompression, opening, XML stream), or no offer at all (a header alone, an error page served
	 * with HTTP 200, a refused key). Errors on single lines (validation, mapping) do not fail the read.
	 */
	FAILED,

	/** The api stopped during the read (download or parsing), or the read ended once the api was stopping. */
	INTERRUPTED
}
