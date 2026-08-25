package com.devflow.security;

import com.devflow.config.RateLimitProperties;
import com.devflow.exception.ErrorResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A per-client sliding-window request limiter (blueprint section 21).
 *
 * <p>In-process and dependency-free on purpose. The blueprint's Redis profile is optional,
 * and a limiter that only works when Redis is running is a limiter that is off in the
 * configuration most people will run. The trade-off is real and worth stating: with two
 * application instances behind a load balancer, each enforces its own limit, so the
 * effective ceiling is the configured one times the instance count. That is a reason to
 * throttle at the edge in production, not a reason to ship nothing here.
 *
 * <p>Keyed by client address rather than by authenticated user. Two reasons, and the first
 * is the important one: the attack this stops is password guessing, which happens before
 * there is a user to key by. The second is that it keeps the filter independent of where
 * it sits relative to authentication. The known cost is that a whole office behind one NAT
 * shares a bucket, which is why the general limit is generous.
 *
 * <p>A sliding window log - a timestamp per request - rather than a fixed counter, because
 * a fixed window lets a client spend its whole allowance in the last second of one window
 * and again in the first second of the next. The memory is bounded by the limit itself: a
 * client can never hold more timestamps than it is allowed requests.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RateLimitFilter extends OncePerRequestFilter {

    private static final long WINDOW_MILLIS = 60_000L;

    /** How often idle clients are swept out of the map. */
    private static final long SWEEP_INTERVAL_MILLIS = 60_000L;

    /**
     * Paths that are never limited: infrastructure and documentation.
     *
     * <p>Throttling {@code /actuator/health} means a load balancer's health check can be
     * the thing that takes the instance out of service.
     */
    private static final String[] UNLIMITED_PREFIXES = {
            "/actuator/", "/swagger-ui", "/v3/api-docs", "/h2-console"
    };

    private final RateLimitProperties properties;
    private final ObjectMapper objectMapper;

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final AtomicLong lastSweepAt = new AtomicLong(0L);

    /** Rate-limits the "map is full" warning itself, which would otherwise flood the log. */
    private final AtomicLong lastCapacityWarningAt = new AtomicLong(0L);

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!properties.isEnabled()) {
            return true;
        }
        // A CORS preflight carries no credentials and no body, and the browser sends one
        // before the request it actually cares about. Rejecting it turns a 429 the
        // frontend could explain into an opaque CORS failure it cannot.
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }
        String path = request.getRequestURI();
        for (String prefix : UNLIMITED_PREFIXES) {
            if (path.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {

        long now = System.currentTimeMillis();
        sweepIfDue(now);

        boolean authEndpoint = request.getRequestURI().startsWith("/api/auth/");
        int limit = Math.max(1, authEndpoint
                ? properties.getAuthRequestsPerMinute()
                : properties.getRequestsPerMinute());

        // Separate buckets, so a burst of dashboard traffic cannot use up the allowance
        // that is meant to be protecting the login endpoint.
        String key = (authEndpoint ? "auth:" : "api:") + clientAddress(request);

        Window window = windows.get(key);
        if (window == null) {
            if (windows.size() >= Math.max(1, properties.getMaxTrackedClients())) {
                // Full: admit the request unlimited rather than reject it. Failing closed
                // here would mean anyone able to fill the map could lock out every client
                // the limiter has not seen yet - turning a memory bound into a denial of
                // service with fewer steps than the flood it is guarding against.
                warnAtMostOncePerMinute(now, key);
                chain.doFilter(request, response);
                return;
            }
            window = windows.computeIfAbsent(key, ignored -> new Window());
        }

        long retryAfterMillis = window.acquire(limit, now);
        response.setHeader("X-RateLimit-Limit", String.valueOf(limit));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(window.remaining(limit)));

        if (retryAfterMillis > 0) {
            reject(request, response, limit, retryAfterMillis);
            return;
        }
        chain.doFilter(request, response);
    }

    /**
     * Rejects with 429 and the same JSON body shape as every other error.
     *
     * <p>Written here rather than thrown, because a servlet filter runs outside the
     * dispatcher and {@code @ControllerAdvice} never sees it - the same reason
     * {@link RestAuthenticationEntryPoint} writes its own body.
     */
    private void reject(HttpServletRequest request,
                        HttpServletResponse response,
                        int limit,
                        long retryAfterMillis) throws IOException {

        long retryAfterSeconds = Math.max(1L, (retryAfterMillis + 999L) / 1000L);

        ErrorResponse body = ErrorResponse.builder()
                .timestamp(Instant.now())
                .status(HttpStatus.TOO_MANY_REQUESTS.value())
                .error("Too Many Requests")
                .message("Rate limit of " + limit + " requests per minute exceeded. Retry in "
                        + retryAfterSeconds + "s.")
                .path(request.getRequestURI())
                .build();

        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        // The standard header, so a client library can back off correctly without parsing
        // the message. Seconds, and always at least 1 - Retry-After: 0 means "immediately",
        // which is the one thing that is not true here.
        response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
        objectMapper.writeValue(response.getOutputStream(), body);
    }

    /**
     * The client's address, from {@code X-Forwarded-For} only when configured to trust it.
     *
     * <p>The first hop, not the last: proxies append, so the leftmost entry is the original
     * client and everything after it is infrastructure. It is also the one entry a client
     * can forge, which is why this is behind a flag.
     */
    private String clientAddress(HttpServletRequest request) {
        if (properties.isTrustForwardedFor()) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (StringUtils.hasText(forwarded)) {
                String first = forwarded.split(",", 2)[0].trim();
                if (!first.isEmpty()) {
                    return first;
                }
            }
        }
        String remote = request.getRemoteAddr();
        return remote == null ? "unknown" : remote;
    }

    /**
     * Drops clients with nothing left in their window.
     *
     * <p>Swept from a request thread rather than a scheduled task, so the cost lands only
     * on traffic that exists. The CAS means exactly one thread sweeps per interval even
     * under load; the losers skip it and carry on.
     */
    private void sweepIfDue(long now) {
        long previous = lastSweepAt.get();
        if (now - previous < SWEEP_INTERVAL_MILLIS || !lastSweepAt.compareAndSet(previous, now)) {
            return;
        }

        List<String> idle = new ArrayList<>();
        windows.forEach((key, window) -> {
            if (window.isIdle(now)) {
                idle.add(key);
            }
        });
        // Removed by key rather than through the iterator: a concurrent request may have
        // just recorded a hit against a window this sweep decided was idle, and
        // remove(key, value) is not available for that check on a plain reference. The
        // worst case is one client's history being dropped early, which costs it nothing
        // but a fresh allowance.
        idle.forEach(windows::remove);

        if (!idle.isEmpty()) {
            log.debug("Rate limiter swept {} idle client(s), {} still tracked", idle.size(), windows.size());
        }
    }

    private void warnAtMostOncePerMinute(long now, String key) {
        long previous = lastCapacityWarningAt.get();
        if (now - previous >= 60_000L && lastCapacityWarningAt.compareAndSet(previous, now)) {
            log.warn("Rate limiter is tracking its maximum of {} clients; new clients "
                            + "(such as {}) are passing through unlimited. Raise "
                            + "devflow.rate-limit.max-tracked-clients or throttle at the edge.",
                    properties.getMaxTrackedClients(), key);
        }
    }

    /**
     * One client's request timestamps inside the current window.
     *
     * <p>Synchronised rather than lock-free. The whole method body is "expire, count,
     * maybe record", which has to be atomic to be a limit at all, and it holds the lock
     * for a few array operations on a deque that never exceeds the configured limit.
     */
    private static final class Window {

        private final Deque<Long> hits = new ArrayDeque<>();

        /**
         * Records a hit if there is room.
         *
         * @return 0 when the request is allowed, otherwise how many milliseconds until
         *         the oldest hit falls out of the window and a slot frees up
         */
        synchronized long acquire(int limit, long now) {
            expire(now);
            if (hits.size() < limit) {
                hits.addLast(now);
                return 0L;
            }
            // Rejected requests are deliberately not recorded. Recording them would extend
            // the penalty every time a client retried, so a client polling once a second
            // could never get back in - a limiter, not a ban.
            Long oldest = hits.peekFirst();
            return oldest == null ? 0L : Math.max(1L, oldest + WINDOW_MILLIS - now);
        }

        synchronized int remaining(int limit) {
            return Math.max(0, limit - hits.size());
        }

        synchronized boolean isIdle(long now) {
            expire(now);
            return hits.isEmpty();
        }

        private void expire(long now) {
            long cutoff = now - WINDOW_MILLIS;
            while (!hits.isEmpty() && hits.peekFirst() <= cutoff) {
                hits.removeFirst();
            }
        }
    }
}
