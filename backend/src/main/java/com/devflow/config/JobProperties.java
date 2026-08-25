package com.devflow.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Asynchronous analysis settings ({@code devflow.jobs}, blueprint section 17).
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "devflow.jobs")
public class JobProperties {

    /**
     * {@code memory} or {@code redis}. In-memory is the default because it needs
     * nothing installed; Redis is what makes the queue survive a restart and lets
     * more than one instance share the work.
     */
    private String queue = "memory";

    /**
     * Worker threads consuming the queue. Analysis is CPU-bound parsing plus
     * network waits on GitHub, so a small number is right - the point of the queue
     * is to answer GitHub in milliseconds, not to analyse everything at once.
     */
    private int workers = 2;

    /**
     * How many times a delivery is tried before it is left as FAILED. GitHub's own
     * failures - a rate limit, a momentary 502 - are usually gone by the second
     * attempt; a genuinely broken payload will never succeed, so retrying it
     * forever just hides it.
     */
    private int maxAttempts = 3;

    /** Base delay before a retry. Doubled per attempt. */
    private int retryDelaySeconds = 5;

    /** Redis list backing the {@code redis} queue. */
    private String redisKey = "devflow:jobs:analysis";

    public boolean isRedis() {
        return "redis".equalsIgnoreCase(queue);
    }
}
