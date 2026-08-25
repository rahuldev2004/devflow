package com.devflow.jobs;

import com.devflow.config.JobProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The durable queue: a Redis list, drained with a blocking pop (blueprint section 17).
 *
 * <p>Two things this buys over the in-memory queue. A restart no longer loses the
 * backlog, because the jobs are in Redis rather than on the heap. And several
 * instances can run at once: {@code BRPOP} hands each job to exactly one waiting
 * consumer, so horizontal scaling needs no coordination beyond pointing them at the
 * same Redis.
 *
 * <p>Jobs are stored as JSON rather than as serialised Java. It survives a change of
 * class name, it can be inspected with {@code redis-cli LRANGE}, and it does not
 * require deserialisation of arbitrary types from a shared data store - which is a
 * remote-code-execution primitive if anything else can write to that key.
 *
 * <p>Delivery is at-most-once for a job already in a worker's hands: if the process
 * dies mid-analysis, that one job is gone from the list. The durable record is the
 * {@code webhook_events} row, which stays in {@code PROCESSING} and is re-queued at
 * startup - so the guarantee that actually matters is provided a layer up, not here.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "devflow.jobs.queue", havingValue = "redis")
public class RedisAnalysisJobQueue implements AnalysisJobQueue {

    /**
     * How long a consumer blocks before looping. Not a poll interval - the pop returns
     * the instant a job arrives. It only bounds how long shutdown has to wait for a
     * worker to notice it should stop.
     */
    private static final Duration POP_TIMEOUT = Duration.ofSeconds(2);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final AnalysisJobProcessor processor;
    private final JobProperties properties;

    private ExecutorService workers;
    private ScheduledExecutorService retryScheduler;
    private volatile boolean running = true;

    @PostConstruct
    void start() {
        int count = Math.max(1, properties.getWorkers());
        workers = Executors.newFixedThreadPool(count, runnable -> {
            Thread thread = new Thread(runnable, "devflow-redis-worker");
            thread.setDaemon(true);
            return thread;
        });
        retryScheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "devflow-redis-retry");
            thread.setDaemon(true);
            return thread;
        });
        for (int i = 0; i < count; i++) {
            workers.submit(this::consume);
        }
        log.info("Redis analysis queue started with {} worker(s) on key {}", count, properties.getRedisKey());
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
        log.info("Redis analysis queue stopped");
    }

    /**
     * Pushes to the head; consumers pop from the tail, so the list behaves as FIFO.
     *
     * <p>A Redis outage must not fail the webhook response - GitHub would retry the
     * delivery, and the retry would hit the same outage. The delivery is already
     * persisted at this point, so the recovery sweep will find it.
     */
    @Override
    public void enqueue(AnalysisJob job) {
        try {
            redis.opsForList().leftPush(properties.getRedisKey(), objectMapper.writeValueAsString(job));
            log.debug("Queued {} to Redis", job.describe());
        } catch (Exception e) {
            log.error("Could not queue {} to Redis: {}", job.describe(), e.getMessage());
        }
    }

    @Override
    public int pending() {
        try {
            Long size = redis.opsForList().size(properties.getRedisKey());
            return size == null ? 0 : size.intValue();
        } catch (Exception e) {
            log.warn("Could not read the Redis queue depth: {}", e.getMessage());
            return -1;
        }
    }

    @Override
    public String describe() {
        return "redis (" + properties.getRedisKey() + ", " + Math.max(1, properties.getWorkers()) + " workers)";
    }

    private void consume() {
        while (running && !Thread.currentThread().isInterrupted()) {
            String payload;
            try {
                payload = redis.opsForList().rightPop(properties.getRedisKey(), POP_TIMEOUT);
            } catch (Exception e) {
                // Redis is down or restarting. Back off rather than spinning on the
                // failure at full speed.
                log.warn("Redis pop failed: {}", e.getMessage());
                sleep(POP_TIMEOUT);
                continue;
            }
            if (payload == null) {
                continue;   // timed out, nothing waiting
            }

            AnalysisJob job = null;
            try {
                job = objectMapper.readValue(payload, AnalysisJob.class);
                if (processor.process(job) == AnalysisJobProcessor.Outcome.RETRY) {
                    scheduleRetry(job);
                }
            } catch (Throwable t) {
                if (job == null) {
                    // Unparseable entry. Dropped rather than re-queued: putting it
                    // back would make this worker loop on it forever.
                    log.error("Discarded an unreadable queue entry: {}", abbreviate(payload), t);
                } else {
                    log.error("Worker caught an unexpected error on {}", job.describe(), t);
                }
            }
        }
    }

    /**
     * Re-queues a failed job after a delay, on a scheduler rather than by sleeping.
     *
     * <p>The delay doubles per attempt. GitHub rate limits reset on a clock, so an
     * immediate retry of a rate-limited call just burns the next attempt.
     *
     * <p>A job waiting out its backoff lives on the heap, not in Redis, so a restart
     * during the delay drops it. That is the same exposure as a job already in a
     * worker's hands, and it is covered the same way: the {@code webhook_events} row
     * is still there for the startup sweep to find.
     */
    private void scheduleRetry(AnalysisJob job) {
        AnalysisJob next = job.nextAttempt();
        long delay = (long) properties.getRetryDelaySeconds() * (1L << (job.attempt() - 1));

        log.info("Retrying {} in {}s", next.describe(), delay);
        retryScheduler.schedule(() -> enqueue(next), delay, TimeUnit.SECONDS);
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String abbreviate(String payload) {
        return payload.length() <= 200 ? payload : payload.substring(0, 200) + "...";
    }
}
