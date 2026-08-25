package com.devflow.jobs;

/**
 * Where analysis work waits between "GitHub told us something changed" and "a worker
 * has capacity to look at it" (blueprint section 17).
 *
 * <p>The webhook endpoint must answer in milliseconds - GitHub times a delivery out
 * after ten seconds and a full analysis takes considerably longer than that - so the
 * only thing the HTTP thread does is put a job here.
 *
 * <p>Two implementations, chosen by {@code devflow.jobs.queue}:
 * {@link InMemoryAnalysisJobQueue} needs nothing installed and loses its backlog on
 * restart; {@link RedisAnalysisJobQueue} survives restarts and lets several instances
 * share one backlog.
 */
public interface AnalysisJobQueue {

    /**
     * Accepts a job. Must not block on the work itself - it is called from the
     * request thread handling a webhook delivery.
     */
    void enqueue(AnalysisJob job);

    /** Jobs waiting to be picked up. Reported by the queue health/stats endpoint. */
    int pending();

    /** Which implementation is live, for logs and the settings screen. */
    String describe();
}
