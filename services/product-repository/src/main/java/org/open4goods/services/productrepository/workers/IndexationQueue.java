package org.open4goods.services.productrepository.workers;

import java.time.Duration;
import java.util.AbstractCollection;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Bounded FIFO queue between the producers and the workers of the indexation (GOU-5092). Unlike a
 * {@link java.util.concurrent.BlockingQueue}, it follows its elements until their worker has handled them
 * ({@link #done}): an element taken by a worker is still counted. It can therefore tell when every element queued before
 * a given moment is handled, whatever is queued afterwards ({@link #awaitSettled}), and be emptied without losing a batch
 * a worker holds ({@link #drain}).
 *
 * <p>As a collection, it is a read-only view of the elements still waiting: its iterator reads a copy.
 *
 * @param <T> the queued elements
 */
public class IndexationQueue<T> extends AbstractCollection<T> {

	/**
	 * Elements taken together by a worker, to end with {@link IndexationQueue#done}.
	 *
	 * @param position elements taken from the queue before them
	 * @param items    the elements, in queue order
	 */
	public record Batch<T>(long position, List<T> items) {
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

	private final ReentrantLock lock = new ReentrantLock();

	private final Condition notFull = lock.newCondition();

	private final Condition notEmpty = lock.newCondition();

	/** Signalled when a batch ends and when the queue closes. */
	private final Condition progress = lock.newCondition();

	/** Everything below is guarded by {@link #lock}. */
	private final ArrayDeque<T> waiting = new ArrayDeque<>();

	/** Size of each batch held by a worker, by position. */
	private final TreeMap<Long, Integer> inHand = new TreeMap<>();

	private long queued;

	private long taken;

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
		this.name = name;
		this.capacity = capacity;
	}

	/**
	 * Queues an element, waiting for a free place.
	 *
	 * @return false when the queue is closed, before or during the wait: the element is not queued
	 * @throws InterruptedException if interrupted while waiting: the element is not queued
	 */
	public boolean put(T item) throws InterruptedException {
		lock.lock();
		try {
			while (!closed && waiting.size() >= capacity) {
				notFull.await();
			}
			if (closed) {
				refused++;
				return false;
			}
			waiting.add(item);
			queued++;
			notEmpty.signal();
			return true;
		} finally {
			lock.unlock();
		}
	}

	/**
	 * Takes the next elements, waiting at most {@code waitMs} for the first one. A closed queue still gives its
	 * elements, without any wait once it is empty.
	 *
	 * @param max    elements taken at most
	 * @param waitMs longest wait, 0 for none
	 * @return the batch, that the caller must end with {@link #done}, or {@code null} without element
	 * @throws InterruptedException if interrupted while waiting
	 */
	public Batch<T> take(int max, long waitMs) throws InterruptedException {
		lock.lock();
		try {
			long nanos = TimeUnit.MILLISECONDS.toNanos(waitMs);
			while (waiting.isEmpty() && !closed && nanos > 0) {
				nanos = notEmpty.awaitNanos(nanos);
			}
			if (waiting.isEmpty()) {
				return null;
			}
			List<T> items = new ArrayList<>(Math.min(max, waiting.size()));
			while (items.size() < max && !waiting.isEmpty()) {
				items.add(waiting.poll());
			}
			Batch<T> batch = new Batch<>(taken, items);
			taken += items.size();
			inHand.put(batch.position(), items.size());
			notFull.signalAll();
			return batch;
		} finally {
			lock.unlock();
		}
	}

	/**
	 * Ends a batch given by {@link #take}, whatever its outcome.
	 *
	 * @param failed elements of the batch that could not be handled
	 */
	public void done(Batch<T> batch, int failed) {
		lock.lock();
		try {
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
			return inHand.isEmpty() ? taken : inHand.firstKey();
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
			notEmpty.signalAll();
			progress.signalAll();
		} finally {
			lock.unlock();
		}
	}

	/** @return true when the queue is closed and empty: its workers have nothing left to take */
	public boolean isFinished() {
		lock.lock();
		try {
			return closed && waiting.isEmpty();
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
			long pending = waiting.size();
			dropped = pending > 0;
			waiting.clear();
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
			return waiting.size();
		} finally {
			lock.unlock();
		}
	}

	@Override
	public Iterator<T> iterator() {
		lock.lock();
		try {
			return List.copyOf(waiting).iterator();
		} finally {
			lock.unlock();
		}
	}
}
