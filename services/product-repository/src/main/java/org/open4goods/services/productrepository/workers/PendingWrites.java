package org.open4goods.services.productrepository.workers;

import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;

/**
 * Products whose write waits in an indexation queue (GOU-5665): queued for a full or a partial write and not yet
 * written, refused, failed or dropped. A product read from the index while it is here would be read in its former
 * version.
 *
 * <p>Thread-safe. It takes no other lock while it holds its own: the queues call it under theirs.
 */
public final class PendingWrites {

	private final ReentrantLock lock = new ReentrantLock();

	private final Condition ended = lock.newCondition();

	/** Writes waiting, by product id. Guarded by {@link #lock}. */
	private final Map<Long, Integer> pending = new HashMap<>();

	/**
	 * @param idOf product id of an element, {@code null} when it has none
	 * @return a tracker that counts the elements of a queue here
	 */
	public <T> IndexationQueue.Tracker<T> tracker(Function<? super T, Long> idOf) {
		return new IndexationQueue.Tracker<>() {

			@Override
			public void queued(T item) {
				Long id = idOf.apply(item);
				if (id != null) {
					add(id);
				}
			}

			@Override
			public void ended(T item) {
				Long id = idOf.apply(item);
				if (id != null) {
					remove(id);
				}
			}
		};
	}

	private void add(Long id) {
		lock.lock();
		try {
			pending.merge(id, 1, Integer::sum);
		} finally {
			lock.unlock();
		}
	}

	private void remove(Long id) {
		lock.lock();
		try {
			if (pending.computeIfPresent(id, (key, writes) -> writes > 1 ? writes - 1 : null) == null) {
				ended.signalAll();
			}
		} finally {
			lock.unlock();
		}
	}

	/**
	 * @param ids product ids
	 * @return those whose write waits
	 */
	public Set<Long> among(Collection<Long> ids) {
		lock.lock();
		try {
			Set<Long> found = new HashSet<>();
			for (Long id : ids) {
				if (pending.containsKey(id)) {
					found.add(id);
				}
			}
			return found;
		} finally {
			lock.unlock();
		}
	}

	/**
	 * Waits until no write of these products waits any more.
	 *
	 * @param ids     product ids
	 * @param timeout longest wait
	 * @return true once none waits, false when the time is over
	 * @throws InterruptedException if interrupted while waiting
	 */
	public boolean awaitEnded(Collection<Long> ids, Duration timeout) throws InterruptedException {
		lock.lock();
		try {
			long nanos = timeout.toNanos();
			while (ids.stream().anyMatch(pending::containsKey)) {
				if (nanos <= 0) {
					return false;
				}
				nanos = ended.awaitNanos(nanos);
			}
			return true;
		} finally {
			lock.unlock();
		}
	}

	/** @return products whose write waits */
	public int size() {
		lock.lock();
		try {
			return pending.size();
		} finally {
			lock.unlock();
		}
	}
}
