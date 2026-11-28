package org.open4goods.agentrunner.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.stream.Stream;

import org.open4goods.agentrunner.adapter.AgentAdapter;
import org.open4goods.agentrunner.adapter.AgentAdapter.Invocation;
import org.open4goods.agentrunner.adapter.AgentAdapter.Outcome;
import org.open4goods.agentrunner.adapter.AgentAdapter.RunContext;
import org.open4goods.agentrunner.adapter.AgentRunException;
import org.open4goods.agentrunner.config.RunnerProperties;
import org.open4goods.agentrunner.dto.Provider;
import org.open4goods.agentrunner.dto.RunRequest;
import org.open4goods.agentrunner.dto.RunStatus;
import org.open4goods.agentrunner.dto.RunView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import tools.jackson.databind.JsonNode;

/**
 * Accepts runs, executes them on a bounded pool and keeps their results for
 * {@code runner.result-ttl}. State is in memory: a restart of the runner loses the runs, and the
 * caller sees a 404 for its run id and resubmits.
 *
 * <p>Each run gets a fresh home and working directory, deleted at the end. The prompt and the
 * provider output are never logged.</p>
 */
@Service
public class RunService implements DisposableBean {

    private static final Logger LOGGER = LoggerFactory.getLogger(RunService.class);

    private final RunnerProperties properties;
    private final ProcessExecutor executor;
    private final Map<Provider, AgentAdapter> adapters = new EnumMap<>(Provider.class);
    private final Map<String, Run> runs = new ConcurrentHashMap<>();
    private final ThreadPoolExecutor pool;

    /**
     * @param properties runner configuration
     * @param executor process launcher
     * @param adapters every provider adapter
     */
    public RunService(RunnerProperties properties, ProcessExecutor executor, List<AgentAdapter> adapters) {
        this.properties = properties;
        this.executor = executor;
        adapters.forEach(a -> this.adapters.put(a.provider(), a));
        this.pool = new ThreadPoolExecutor(properties.concurrency(), properties.concurrency(), 0L,
                TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(properties.queueCapacity()));
    }

    /**
     * Queues a run.
     *
     * @param request the validated request
     * @return the run id
     * @throws QueueFullException when no slot and no queue place is left
     */
    public String submit(RunRequest request) {
        Run run = new Run(UUID.randomUUID().toString());
        runs.put(run.id, run);
        try {
            pool.execute(() -> execute(run, request));
        } catch (RejectedExecutionException e) {
            runs.remove(run.id);
            throw new QueueFullException();
        }
        LOGGER.info("run {} accepted ({}, {})", run.id, request.runType(), request.provider());
        return run.id;
    }

    /**
     * @param runId run identifier
     * @return the run view, empty when unknown or expired
     */
    public Optional<RunView> find(String runId) {
        return Optional.ofNullable(runs.get(runId)).map(Run::view);
    }

    /** Drops finished runs older than the result TTL. */
    @Scheduled(fixedDelayString = "${runner.purge-interval:PT1M}")
    public void purge() {
        Instant limit = Instant.now().minus(properties.resultTtl());
        runs.values().removeIf(r -> r.finishedAt != null && r.finishedAt.isBefore(limit));
    }

    private void execute(Run run, RunRequest request) {
        run.status = RunStatus.RUNNING;
        Path root = properties.workRoot().resolve(run.id);
        try {
            AgentAdapter adapter = adapters.get(request.provider());
            RunContext context = new RunContext(Files.createDirectories(root.resolve("home")),
                    Files.createDirectories(root.resolve("work")));
            Invocation invocation = adapter.prepare(request, context);
            Duration timeout = timeout(request);
            ProcessExecutor.Execution execution = executor.execute(invocation.command(), invocation.env(),
                    invocation.stdin(), context.home(), context.workDir(), timeout, properties.maxOutputBytes());
            if (execution.timedOut()) {
                run.finish(RunStatus.TIMED_OUT, null, "timeout after " + timeout.toSeconds() + " s");
            } else {
                run.finish(adapter.parse(execution.output(), context));
            }
        } catch (AgentRunException e) {
            run.finish(RunStatus.FAILED, null, e.getMessage());
        } catch (IOException | UncheckedIOException e) {
            run.finish(RunStatus.FAILED, null, "runner I/O error");
            LOGGER.warn("run {} I/O error: {}", run.id, e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            run.finish(RunStatus.FAILED, null, "interrupted");
        } catch (RuntimeException e) {
            run.finish(RunStatus.FAILED, null, "runner error");
            LOGGER.warn("run {} failed", run.id, e);
        } finally {
            deleteQuietly(root);
            LOGGER.info("run {} finished: {}", run.id, run.status);
        }
    }

    private Duration timeout(RunRequest request) {
        Duration asked = request.timeoutSeconds() == null ? properties.defaultTimeout()
                : Duration.ofSeconds(request.timeoutSeconds());
        return asked.compareTo(properties.maxTimeout()) > 0 ? properties.maxTimeout() : asked;
    }

    private static void deleteQuietly(Path root) {
        try (Stream<Path> files = Files.walk(root)) {
            files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException | UncheckedIOException e) {
            LOGGER.warn("cannot delete {}", root.getFileName());
        }
    }

    @Override
    public void destroy() {
        pool.shutdownNow();
    }

    /** Raised when the pool and its queue are full. */
    public static class QueueFullException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        QueueFullException() {
            super("runner queue is full");
        }
    }

    private static final class Run {
        private final String id;
        private final Instant createdAt = Instant.now();
        private volatile RunStatus status = RunStatus.QUEUED;
        private volatile Outcome outcome;
        private volatile String error;
        private volatile Instant finishedAt;

        Run(String id) {
            this.id = id;
        }

        void finish(Outcome result) {
            this.outcome = result;
            finish(RunStatus.SUCCEEDED, null, null);
        }

        void finish(RunStatus end, Outcome result, String reason) {
            this.error = reason;
            this.finishedAt = Instant.now();
            this.status = end;
        }

        RunView view() {
            Outcome o = outcome;
            JsonNode result = o == null ? null : o.result();
            JsonNode usage = o == null ? null : o.usage();
            BigDecimal cost = o == null ? null : o.costUsd();
            return new RunView(id, status, result, usage, cost, error, createdAt, finishedAt);
        }
    }
}
