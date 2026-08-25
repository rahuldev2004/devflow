package com.devflow.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Request throttling ({@code devflow.rate-limit}, blueprint section 21).
 *
 * <p>Two limits rather than one. A dashboard opening five panels at once legitimately
 * makes a burst of API calls, so a limit tight enough to stop password guessing would
 * break the UI; a limit loose enough for the UI lets somebody try two thousand passwords
 * an hour. The endpoints have different threat models, so they get different numbers.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "devflow.rate-limit")
public class RateLimitProperties {

    /**
     * Off switch, for tests and for deployments that throttle at the edge instead.
     *
     * <p>Two limiters in series is not twice the protection - it is one limit nobody can
     * predict, and a support question that takes a day to answer.
     */
    private boolean enabled = true;

    /** Requests per minute per client for everything except {@code /api/auth}. */
    private int requestsPerMinute = 120;

    /** Requests per minute per client for {@code /api/auth} - login, register, refresh. */
    private int authRequestsPerMinute = 10;

    /**
     * How many clients to track before the limiter stops admitting new ones.
     *
     * <p>The bound exists because the window map is keyed by client address and an
     * attacker chooses how many of those there are. Without a cap, the defence against
     * request floods is itself a way to exhaust the heap.
     */
    private int maxTrackedClients = 10_000;

    /**
     * Whether to believe {@code X-Forwarded-For}.
     *
     * <p>Off by default, and it has to stay off unless every request genuinely arrives
     * through a proxy that overwrites the header. A client can send any value it likes,
     * so trusting it on a directly-reachable port turns a per-client limit into a
     * per-request-header limit - which is to say, no limit at all.
     */
    private boolean trustForwardedFor = false;
}
