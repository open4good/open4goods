package org.open4goods.services.productrepository.workers;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

/**
 * GOU-5665: the partitions of an {@link IndexationQueue} and the writes {@link PendingWrites} follows through its
 * {@link IndexationQueue.Tracker}.
 */
class IndexationQueueTest {

	@Test
	void aKeyAlwaysGoesToTheSamePartitionAndThePositionsStayGlobal() throws Exception {
		IndexationQueue<Long> queue = new IndexationQueue<>("test", 10, 2, Long::longValue);
		int partition = queue.partitionOf(7L);
		Long other = 8L;
		while (queue.partitionOf(other) == partition) {
			other++;
		}
		queue.put(7L);
		queue.put(other);
		queue.put(7L);

		IndexationQueue.Batch<Long> mine = queue.take(partition, 10, 0);
		assertThat(mine.items()).containsExactly(7L, 7L);
		assertThat(queue.isFinished(partition)).isFalse();

		queue.done(mine, 0);
		// The product of the other partition, queued second, still waits: nothing is settled after it
		assertThat(queue.settledThrough()).isEqualTo(1);
		assertThat(queue.size()).isEqualTo(1);

		IndexationQueue.Batch<Long> theirs = queue.take(1 - partition, 10, 0);
		assertThat(theirs.items()).containsExactly(other);
		queue.done(theirs, 0);
		assertThat(queue.settledThrough()).isEqualTo(3);
	}

	@Test
	void theCapacityIsSharedByThePartitions() throws Exception {
		IndexationQueue<Long> queue = new IndexationQueue<>("test", 2, 4, Long::longValue);
		queue.put(1L);
		queue.put(2L);

		CompletableFuture<Boolean> third = CompletableFuture.supplyAsync(() -> {
			try {
				return queue.put(3L);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return false;
			}
		});
		Thread.sleep(200);
		assertThat(third).isNotDone();

		queue.take(queue.partitionOf(1L), 1, 0);
		assertThat(third.get(5, TimeUnit.SECONDS)).isTrue();
	}

	@Test
	void aWriteIsPendingFromItsQueueingUntilItsBatchHasEnded() throws Exception {
		PendingWrites pending = new PendingWrites();
		IndexationQueue<Long> queue = new IndexationQueue<>("test", 10, pending.<Long>tracker(id -> id));
		queue.put(1L);
		queue.put(2L);
		queue.put(1L);
		assertThat(pending.among(List.of(1L, 2L, 3L))).containsExactlyInAnyOrder(1L, 2L);

		IndexationQueue.Batch<Long> first = queue.take(2, 0);
		// Failed writes end too: the next offer of the product must not wait for them
		queue.done(first, first.items().size());
		// The second write of product 1 still waits
		assertThat(pending.among(List.of(1L, 2L))).containsExactly(1L);
		assertThat(pending.awaitEnded(List.of(1L), Duration.ofMillis(50))).isFalse();

		IndexationQueue.Batch<Long> second = queue.take(10, 0);
		CompletableFuture.runAsync(() -> queue.done(second, 0));
		assertThat(pending.awaitEnded(List.of(1L, 2L), Duration.ofSeconds(5))).isTrue();
		assertThat(pending.size()).isZero();
	}

	@Test
	void aDrainedOrRefusedWriteIsNoLongerPending() throws Exception {
		PendingWrites pending = new PendingWrites();
		IndexationQueue<Long> queue = new IndexationQueue<>("test", 10, pending.<Long>tracker(id -> id));
		queue.put(1L);
		IndexationQueue.Batch<Long> inHand = queue.take(1, 0);
		queue.put(2L);

		CompletableFuture.runAsync(() -> {
			try {
				Thread.sleep(100);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			queue.done(inHand, 0);
		});
		IndexationQueue.Drained drained = queue.drain(Duration.ofMillis(500), Duration.ZERO);

		assertThat(drained.pending()).isEqualTo(1);
		assertThat(queue.put(3L)).isFalse();
		assertThat(pending.among(Set.of(1L, 2L, 3L))).isEmpty();
	}
}
