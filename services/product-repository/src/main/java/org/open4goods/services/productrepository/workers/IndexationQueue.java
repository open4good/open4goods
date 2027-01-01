package org.open4goods.services.productrepository.workers;

import java.time.Duration;
import java.util.AbstractCollection;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

/**
 * Bounded FIFO queue between the producers and the workers of the indexation (GOU-5092). Unlike a
 * {@link java.util.concurrent.BlockingQueue}, it follows its elements until their worker has handled them
 * ({@link #done}): an element taken by a worker is still counted. It can therefore tell when every element queued before
 * a given moment is handled, whatever is queued afterwards ({@link #awaitSettled}), and be emptied without losing a batch
 * a worker holds ({@link #drain}).
 *
 * <p>A queue can be split into partitions (GOU-5665), one per worker: an element goes to the partition of its key, and
 * each worker takes from its own one, so that two elements of the same key are never handled at the same time. The
 * capacity is shared by the partitions, and a position keeps its meaning: every element queued before it is handled.
 *
 * <p>A {@link Tracker} can follow each element from its queueing to its end, written, failed or dropped.
 *
 * <p>As a collection, it is a read-only view of the elements still waiting: its iterator reads a copy.
 *
 * @param <T> the queued elements
 */
public class IndexationQueue<T> extends AbstractCollection<T> {

	/**
	 * Elements taken together by a worker, to end with {@link IndexationQueue#done}.
	 *
	 * @param position elements queued before the first of them
	 * @param items    the elements, in queue order
	 * @param onWritten what to run once each element is written, in the same order, {@code null} for those without
	 */
	public record Batch<T>(long position, List<T> items, List<Runnable> onWritten) {
	}

	/**
	 * Follows the elements of a queue (GOU-5665). Called under the lock of the queue: it must not call the queue.
	 *
	 * @param <T> the queued elements
	 */
	public interface Tracker<T> {

		/** The element is queued: a worker can take it from now on. */
		void queued(T item);

		/** The element is no longer in the queue: written, failed or dropped. */
		void ended(T item);
	}

	/** An element waiting, with its position and what to run once it is written. */
	private record Waiting<T>(long position, T item, Runnable onWritten) {
	}

	/**
	 * What {@link #drain} could not save.
	 *
	 * @param queue   name of the queue
	 * @param pending elements still waiting, or held by a worker, at the end of the time given
	 * @param failed  elements a worker could not handle since {@link #stopping}, or since the queue closed
	 * @param refused elements offered since the queue closed, never queued
	 */
	public record Drained(String queue, long pending, long failed, long refused) {

		/** @return the queued elements lost */
		public long lost() {
			return pending + failed;
		}
	}

	private final String name;

	private final int capacity;

	private final ToLongFunction<? super T> keyOf;

	private final Tracker<? super T> tracker;

	private final ReentrantLock lock = new ReentrantLock();

	private final Condition notFull = lock.newCondition();

	/** One per partition. */
	private final Condition[] notEmpty;

	/** Signalled when a batch ends and when the queue closes. */
	private final Condition progress = lock.newCondition();

	/** Everything below is guarded by {@link #lock}. The elements waiting, by partition. */
	private final ArrayDeque<Waiting<T>>[] waiting;

	/** Elements waiting, in all the partitions. */
	private int waitingCount;

	/** Size of each batch held by a worker, by position. */
	private final TreeMap<Long, Integer> inHand = new TreeMap<>();

	private long queued;

	private long failedSinceStopping;

	private long refused;

	private boolean stopping;

	private boolean closed;

	/** True once {@link #drain} dropped waiting elements: they will never be handled. */
	private boolean dropped;

	/**
	 * @param name     name of the queue in the logs
	 * @param capacity elements waiting at most
	 */
	public IndexationQueue(String name, int capacity) {
		this(name, capacity, 1, item -> 0, null);
	}

	/**
	 * @param name     name of the queue in the logs
	 * @param capacity elements waiting at most
	 * @param tracker  follows each element
	 */
	public IndexationQueue(String name, int capacity, Tracker<? super T> tracker) {
		this(name, capacity, 1, item -> 0, tracker);
	}

	/**
	 * @param name       name of the queue in the logs
	 * @param capacity   elements waiting at most, in all the partitions
	 * @param partitions number of partitions, at least 1
	 * @param keyOf      key of an element: two elements of the same key go to the same partition
	 */
	public IndexationQueue(String name, int capacity, int partitions, ToLongFunction<? super T> keyOf) {
		this(name, capacity, partitions, keyOf, null);
	}

	@SuppressWarnings("unchecked")
	private IndexationQueue(String name, int capacity, int partitions, ToLongFunction<? super T> keyOf,
			Tracker<? super T> tracker) {
		if (partitions < 1) {
			throw new IllegalArgumentException("A queue needs at least one partition: " + partitions);
		}
		this.name = name;
		this.capacity = capacity;
		this.keyOf = keyOf;
		this.tracker = tracker;
		this.waiting = new ArrayDeque[partitions];
		this.notEmpty = new Condition[partitions];
		for (int i = 0; i < partitions; i++) {
			waiting[i] = new ArrayDeque<>();
			notEmpty[i] = lock.newCondition();
		}
	}

	/** @return the number of partitions */
	public int partitions() {
		return waiting.length;
	}

	/**
	 * @return the partition of an element: {@code Long.hashCode} of its key, spread, modulo the partitions
	 */
	public int partitionOf(T item) {
		if (waiting.length == 1) {
			return 0;
		}
		int hash = Long.hashCode(keyOf.applyAsLong(item));
		return Math.floorMod(hash ^ (hash >>> 16), waiting.length);
	}

	/**
	 * Queues an element in the partition of its key, waiting for a free place.
	 *
	 * @return false when the queue is closed, before or during the wait: the element is not queued
	 * @throws InterruptedException if interrupted while waiting: the element is not queued
	 */
	public boolean put(T item) throws InterruptedException {
		return put(item, null);
	}

	/**
	 * Queues an element like {@link #put(Object)}, with what to run once it is written (GOU-5707).
	 *
	 * @param onWritten run by {@link #done(Batch, int, Predicate)} for a written element, never for an element refused,
	 *                  failed or dropped; {@code null} for none
	 * @return false when the queue is closed: the element is not queued
	 * @throws InterruptedException if interrupted while waiting: the element is not queued
	 */
	public boolean put(T item, Runnable onWritten) throws InterruptedException {
		int partition = partitionOf(item);
		lock.lock();
		try {
			while (!closed && waitingCount >= capacity) {
				notFull.await();
			}
			if (closed) {
				refused++;
				return false;
			}
			if (tracker != null) {
				tracker.queued(item);
			}
			waiting[partition].add(new Waiting<>(queued, item, onWritten));
			waitingCount++;
			queued++;
			notEmpty[partition].signal();
			return true;
		} finally {
			lock.unlock();
		}
	}

	/**
	 * Takes the next elements of the first partition. See {@link #take(int, int, long)}.
	 */
	public Batch<T> take(int max, long waitMs) throws InterruptedException {
		return take(0, max, waitMs);
	}

	/**
	 * Takes the next elements of a partition, waiting at most {@code waitMs} for the first one. A closed queue still
	 * gives its elements, without any wait once the partition is empty.
	 *
	 * @param partition the partition, from 0
	 * @param max       elements taken at most
	 * @param waitMs    longest wait, 0 for none
	 * @return the batch, that the caller must end with {@link #done}, or {@code null} without element
	 * @throws InterruptedException if interrupted while waiting
	 */
	public Batch<T> take(int partition, int max, long waitMs) throws InterruptedException {
		lock.lock();
		try {
			ArrayDeque<Waiting<T>> elements = waiting[partition];
			long nanos = TimeUnit.MILLISECONDS.toNanos(waitMs);
			while (elements.isEmpty() && !closed && nanos > 0) {
				nanos = notEmpty[partition].awaitNanos(nanos);
			}
			if (elements.isEmpty()) {
				return null;
			}
			long position = elements.peek().position();
			List<T> items = new ArrayList<>(Math.min(max, elements.size()));
			List<Runnable> onWritten = new ArrayList<>(Math.min(max, elements.size()));
			while (items.size() < max && !elements.isEmpty()) {
				Waiting<T> element = elements.poll();
				items.add(element.item());
				onWritten.add(element.onWritten());
			}
			waitingCount -= items.size();
			Batch<T> batch = new Batch<>(position, items, onWritten);
			inHand.put(batch.position(), items.size());
			notFull.signalAll();
			return batch;
		} finally {
			lock.unlock();
		}
	}

	/**
	 * Ends a batch given by {@link #take} and confirms its written elements (GOU-5707). The confirmations run in the
	 * calling thread, outside the lock and before the position passes the batch: once {@link #settledThrough} passed an
	 * element, its confirmation has been given or never will be.
	 *
	 * @param failed  elements of the batch that could not be handled
	 * @param written tells the elements known to be written; one in doubt is not
	 */
	public void done(Batch<T> batch, int failed, Predicate<? super T> written) {
		try {
			for (int i = 0; i < batch.items().size(); i++) {
				Runnable onWritten = batch.onWritten().get(i);
				if (onWritten != null && written.test(batch.items().get(i))) {
					onWritten.run();
				}
			}
		} finally {
			done(batch, failed);
		}
	}

	/**
	 * Ends a batch given by {@link #take}, whatever its outcome, without confirming any write.
	 *
	 * @param failed elements of the batch that could not be handled
	 */
	public void done(Batch<T> batch, int failed) {
		lock.lock();
		try {
			if (tracker != null) {
				batch.items().forEach(tracker::ended);
			}
			inHand.remove(batch.position());
			if (stopping) {
				failedSinceStopping += failed;
			}
			progress.signalAll();
		} finally {
			lock.unlock();
		}
	}

	/** Waits {@code pauseMs}, or until the queue closes. */
	public void pause(long pauseMs) throws InterruptedException {
		lock.lock();
		try {
			long nanos = TimeUnit.MILLISECONDS.toNanos(pauseMs);
			while (!closed && nanos > 0) {
				nanos = progress.awaitNanos(nanos);
			}
		} finally {
			lock.unlock();
		}
	}

	/** @return elements queued since the start */
	public long queued() {
		lock.lock();
		try {
			return queued;
		} finally {
			lock.unlock();
		}
	}

	/** @return position before which every element has been handled, failures included */
	public long settledThrough() {
		lock.lock();
		try {
			// The first element not handled: held by a worker, or the first waiting in a partition
			long through = inHand.isEmpty() ? queued : inHand.firstKey();
			for (ArrayDeque<Waiting<T>> elements : waiting) {
				if (!elements.isEmpty()) {
					through = Math.min(through, elements.peek().position());
				}
			}
			return through;
		} finally {
			lock.unlock();
		}
	}

	/**
	 * Waits until every element queued before this call is handled, failures included. The elements queued afterwards
	 * are not waited for: a queue fed without a break never gets empty.
	 *
	 * @param timeout longest wait
	 * @return 0 once they are handled, else the elements left at most, when the time is over or {@link #drain} dropped them
	 * @throws InterruptedException if interrupted while waiting
	 */
	public long awaitSettled(Duration timeout) throws InterruptedException {
		lock.lock();
		try {
			long position = queued;
			long nanos = timeout.toNanos();
			while (settledThrough() < position && !dropped && nanos > 0) {
				nanos = progress.awaitNanos(nanos);
			}
			return Math.max(0, position - settledThrough());
		} finally {
			lock.unlock();
		}
	}

	/** Counts the failures from now on as losses of the stop. The queue still accepts elements until {@link #close}. */
	public void stopping() {
		lock.lock();
		try {
			stopping = true;
		} finally {
			lock.unlock();
		}
	}

	/** Refuses any further element, the producers waiting for a place included. The workers finish the queue, then stop. */
	public void close() {
		lock.lock();
		try {
			stopping = true;
			closed = true;
			notFull.signalAll();
			for (Condition partition : notEmpty) {
				partition.signalAll();
			}
			progress.signalAll();
		} finally {
			lock.unlock();
		}
	}

	/** @return true when the queue is closed and empty: its workers have nothing left to take */
	public boolean isFinished() {
		lock.lock();
		try {
			return closed && waitingCount == 0;
		} finally {
			lock.unlock();
		}
	}

	/** @return true when the queue is closed and the partition empty: its worker has nothing left to take */
	public boolean isFinished(int partition) {
		lock.lock();
		try {
			return closed && waiting[partition].isEmpty();
		} finally {
			lock.unlock();
		}
	}

	/**
	 * Closes the queue, then waits for its workers to handle what it holds. After {@code timeout} the elements still
	 * waiting are dropped, and the batches held by the workers get {@code grace} to end. An empty queue returns at once;
	 * an interruption ends the waits.
	 *
	 * @return what was lost
	 */
	public Drained drain(Duration timeout, Duration grace) {
		close();
		lock.lock();
		try {
			try {
				awaitSettled(timeout);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			long pending = waitingCount;
			dropped = pending > 0;
			for (ArrayDeque<Waiting<T>> elements : waiting) {
				if (tracker != null) {
					elements.forEach(element -> tracker.ended(element.item()));
				}
				elements.clear();
			}
			waitingCount = 0;
			progress.signalAll();
			try {
				long nanos = grace.toNanos();
				while (!inHand.isEmpty() && nanos > 0) {
					nanos = progress.awaitNanos(nanos);
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			pending += inHand.values().stream().mapToLong(Integer::longValue).sum();
			return new Drained(name, pending, failedSinceStopping, refused);
		} finally {
			lock.unlock();
		}
	}

	@Override
	public int size() {
		lock.lock();
		try {
			return waitingCount;
		} finally {
			lock.unlock();
		}
	}

	/** Reads a copy of the elements waiting, in queue order. */
	@Override
	public Iterator<T> iterator() {
		lock.lock();
		try {
			if (waiting.length == 1) {
				return waiting[0].stream().map(Waiting::item).toList().iterator();
			}
			List<Waiting<T>> all = new ArrayList<>(waitingCount);
			for (ArrayDeque<Waiting<T>> elements : waiting) {
				all.addAll(elements);
			}
			all.sort(Comparator.comparingLong(Waiting::position));
			return all.stream().map(Waiting::item).toList().iterator();
		} finally {
			lock.unlock();
		}
	}
}
