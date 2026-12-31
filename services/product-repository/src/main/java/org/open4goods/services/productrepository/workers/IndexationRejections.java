package org.open4goods.services.productrepository.workers;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Function;
import java.util.function.Predicate;

import org.springframework.core.NestedExceptionUtils;
import org.springframework.data.elasticsearch.BulkFailureException;

/**
 * Counts the documents not written by the bulks of the full indexation (GOU-4535), by cause: for a refused item, its
 * status and the start of its error reason (for instance
 * {@code 400 Limit of total fields [1500] has been exceeded}). The counts only grow; a reader compares two
 * {@link #snapshot() snapshots} to get the rejections of a period. Thread-safe: every indexation worker records here.
 */
public class IndexationRejections {

	/** Length kept from the error reason in a cause: long enough to tell the error, short enough to group it. */
	static final int REASON_LENGTH = 80;

	private final AtomicLong total = new AtomicLong();

	private final Map<String, LongAdder> byCause = new ConcurrentHashMap<>();

	/**
	 * Records the documents of a bulk refused by Elasticsearch.
	 *
	 * @param failure the failure of the bulk, holding its refused documents
	 * @return the number of documents recorded
	 */
	public int record(BulkFailureException failure) {
		return record(failure.getFailedDocuments());
	}

	/**
	 * Records documents refused by Elasticsearch.
	 *
	 * @param failed the refused documents, by id
	 * @return the number of documents recorded
	 */
	public int record(Map<String, BulkFailureException.FailureDetails> failed) {
		if (failed == null || failed.isEmpty()) {
			return 0;
		}
		failed.values().forEach(details -> byCause.computeIfAbsent(cause(details), k -> new LongAdder()).increment());
		total.addAndGet(failed.size());
		return failed.size();
	}

	/**
	 * Tells the elements of a bulk that were written although others were refused (GOU-5707). A failure that does not name
	 * its documents leaves all of them in doubt, and two writes of a product in the bulk share its refusal.
	 *
	 * @param failure the failure of the bulk
	 * @param idOf    product id of an element
	 * @return true for the elements known to be written
	 */
	static <T> Predicate<T> writtenDespite(BulkFailureException failure, Function<? super T, Long> idOf) {
		Map<String, BulkFailureException.FailureDetails> failed = failure.getFailedDocuments();
		return failed == null || failed.isEmpty() ? item -> false
				: item -> !failed.containsKey(String.valueOf(idOf.apply(item)));
	}

	/**
	 * Records the products of a bulk that failed as a whole (GOU-4852), such as an unreachable Elasticsearch: the
	 * cause is the class and the start of the message of its first error.
	 *
	 * @param products the products of the bulk
	 * @param error why it failed
	 */
	public void record(int products, Throwable error) {
		Throwable first = NestedExceptionUtils.getMostSpecificCause(error);
		byCause.computeIfAbsent(first.getClass().getSimpleName() + " " + start(first.getMessage()), k -> new LongAdder())
				.add(products);
		total.addAndGet(products);
	}

	/**
	 * @return the rejections counted since the start, sorted by cause
	 */
	public Snapshot snapshot() {
		Map<String, Long> causes = new TreeMap<>();
		byCause.forEach((cause, count) -> causes.put(cause, count.sum()));
		return new Snapshot(total.get(), causes);
	}

	/** The status and the start of the error reason of a refused document. */
	static String cause(BulkFailureException.FailureDetails details) {
		return details.status() + " " + start(details.errorMessage());
	}

	private static String start(String message) {
		String reason = message == null ? "unknown" : message.strip();
		return reason.length() > REASON_LENGTH ? reason.substring(0, REASON_LENGTH) + "…" : reason;
	}

	/**
	 * Rejections counted at a given time.
	 *
	 * @param total the refused documents
	 * @param byCause the refused documents by cause
	 */
	public record Snapshot(long total, Map<String, Long> byCause) {

		/** No rejection. */
		public static final Snapshot NONE = new Snapshot(0, Map.of());

		/**
		 * @param earlier a snapshot taken before this one
		 * @return the rejections counted between {@code earlier} and this snapshot, without the causes left at zero
		 */
		public Snapshot since(Snapshot earlier) {
			Map<String, Long> causes = new TreeMap<>();
			byCause.forEach((cause, count) -> {
				long delta = count - earlier.byCause().getOrDefault(cause, 0L);
				if (delta > 0) {
					causes.put(cause, delta);
				}
			});
			return new Snapshot(total - earlier.total(), causes);
		}
	}
}
