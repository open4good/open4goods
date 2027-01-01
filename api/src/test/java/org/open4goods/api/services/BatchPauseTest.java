package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/** GOU-5871: a long work waits for the end of the batch, and for nothing else. */
class BatchPauseTest {

	private final Logger logger = (Logger) LoggerFactory.getLogger(BatchPause.class);
	private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
	private final AtomicInteger checks = new AtomicInteger();

	@BeforeEach
	void listen() {
		logs.start();
		logger.addAppender(logs);
		logger.setLevel(Level.INFO);
	}

	@AfterEach
	void stopListening() {
		logger.detachAppender(logs);
		logger.setLevel(null);
	}

	@Test
	void returnsAtOnceWithoutLogWhenNoBatchRuns() {
		assertThat(pause(() -> null).awaitNoBatch("Sweep", () -> false, checks::incrementAndGet)).isZero();

		assertThat(checks).hasValue(0);
		assertThat(logs.list).isEmpty();
	}

	/** The batch waiting for the place follows the first one: a single pause. A failing task is logged once. */
	@Test
	void waitsForTheEndOfTheBatchesWhateverHappensMeanwhile() {
		Supplier<String> batches = () -> checks.get() < 2 ? "batch of vertical tv" : checks.get() < 4 ? "full batch" : null;

		Duration waited = pause(batches).awaitNoBatch("Sweep", () -> false, () -> {
			checks.incrementAndGet();
			throw new IllegalStateException("disk full");
		});

		assertThat(checks).hasValue(4);
		assertThat(waited).isGreaterThanOrEqualTo(Duration.ofMillis(4 * 5));
		assertThat(logs.list).extracting(ILoggingEvent::getLevel).containsExactly(Level.INFO, Level.ERROR, Level.INFO);
		assertThat(messages().getFirst()).isEqualTo("Sweep paused: batch of vertical tv in progress");
		assertThat(messages().getLast()).isEqualTo("Sweep resumed after a pause of 0 s");
	}

	@Test
	void theStopOfTheApiEndsTheWait() {
		assertThatThrownBy(() -> pause(() -> "full batch").awaitNoBatch("Sweep", () -> checks.get() == 3,
				checks::incrementAndGet)).isInstanceOf(CancellationException.class);

		assertThat(checks).hasValue(3);
	}

	@Test
	void anInterruptionEndsTheWaitAndStaysVisible() {
		assertThatThrownBy(() -> pause(() -> "full batch").awaitNoBatch("Sweep", () -> false,
				Thread.currentThread()::interrupt)).isInstanceOf(CancellationException.class);

		assertThat(Thread.interrupted()).isTrue();
	}

	private List<String> messages() {
		return logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
	}

	private static BatchPause pause(Supplier<String> runningBatch) {
		return new BatchPause(runningBatch, Duration.ofMillis(5));
	}
}
