package com.devflow.jobs;

import com.devflow.config.JobProperties;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The default queue: a {@link LinkedBlockingQueue} and a couple of daemon threads
 * (blueprint section 17).
 *
 * <p>Chosen as the default because it needs nothing installed, which is what lets
 * {@code ./mvnw spring-boot:run} demonstrate the whole asynchronous flow on a laptop.
 * What it gives up is durability: a restart loses whatever had not been picked up yet.
 * That is survivable here only because every delivery is also persisted in
 * {@code webhook_events} before being queued, so a lost job is visible as a row stuck
 * in {@code RECEIVED} and {@code WebhookService} re-queues it on the next start. For
 * anything with real traffic, use the Redis queue.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "devflow.jobs.queue", havingValue = "memory", matchIfMissing = true)
public class InMemoryAnalysisJobQueue implements AnalysisJobQueue {

    /**
     * Bounded on purpose. An unbounded queue turns a runaway webhook loop into an
     * OutOfMemoryError instead of a rejected job, and a rejected job is at least
     * visible.
     */
    private static final int CAPACITY = 10_000;

    private final AnalysisJobProcessor processor;
    private final JobProperties properties;

    private final BlockingQueue<AnalysisJob> queue = new LinkedBlockingQueue<>(CAPACITY);
    private ExecutorService workers;
    private ScheduledExecutorService retryScheduler;
    private volatile boolean running = true;

    @PostConstruct
    void start() {
        int count = Math.max(1, properties.getWorkers());

        // Daemon threads: a stuck analysis must not stop the JVM from exiting.
        workers = Executors.newFixedThreadPool(count, runnable -> {
            Thread thread = new Thread(runnable, "devflow-analysis-worker");
            thread.setDaemon(true);
            return thread;
        });
        retryScheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "devflow-analysis-retry");
            thread.setDaemon(true);
            return thread;
        });

        for (int i = 0; i < count; i++) {
            workers.submit(this::consume);
        }
        log.info("In-memory analysis queue started with {} worker(s)", count);
    }

    @PreDestroy
    void stop() {
        running = false;
        if (workers != null) {
            workers.shutdownNow();
        }
        if (retryScheduler != null) {
            retryScheduler.shutdownNow();
        }
        log.info("In-memory analysis queue stopped with {} job(s) still queued", queue.size());
    }

    @Override
    public void enqueue(AnalysisJob job) {
        // offer, not put: put blocks, and this is called from the thread that owes
        // GitHub a response within ten seconds.
        if (!queue.offer(job)) {
            log.error("Analysis queue is full ({}); dropped {}", CAPACITY, job.describe());
            return;
        }
        log.debug("Queued {} ({} waiting)", job.describe(), queue.size());
    }

    @Override
    public int pending() {
        return queue.size();
    }

    @Override
    public String describe() {
        return "in-memory (" + Math.max(1, properties.getWorkers()) + " workers)";
    }

    /**
     * The worker loop.
     *
     * <p>{@code Throwable} rather than {@code Exception}: an {@code Error} escaping
     * here would kill this thread permanently and silently, and the queue would drain
     * more and more slowly as workers died off one by one.
     */
    private void consume() {
        while (running && !Thread.currentThread().isInterrupted()) {
            AnalysisJob job;
            try {
                job = queue.take();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }

            try {
                if (processor.process(job) == AnalysisJobProcessor.Outcome.RETRY) {
                    scheduleRetry(job);
                }
            } catch (Throwable t) {
                log.error("Worker caught an unexpected error on {}", job.describe(), t);
            }
        }
    }

    /**
     * Re-queues a failed job after a delay, on the scheduler rather than by sleeping.
     *
     * <p>A worker that sleeps for its own backoff is a worker not processing anything
     * else, and with two workers two retrying jobs would stall the queue completely.
     *
     * <p>The delay doubles per attempt. GitHub rate limits reset on a clock, so an
     * immediate retry of a rate-limited call just burns the next attempt.
     */
    private void scheduleRetry(AnalysisJob job) {
        AnalysisJob next = job.nextAttempt();
        long delay = (long) properties.getRetryDelaySeconds() * (1L << (job.attempt() - 1));

        log.info("Retrying {} in {}s", next.describe(), delay);
        retryScheduler.schedule(() -> enqueue(next), delay, TimeUnit.SECONDS);
    }
}
