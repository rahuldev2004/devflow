package com.devflow.audit;

import com.devflow.exception.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Turns every {@link Audited} call into an {@code audit_logs} row (blueprint section 14).
 *
 * <p>Applied to controller methods rather than services, for two reasons. The status the
 * client actually saw is only knowable here - a service returning a DTO cannot tell 200
 * from 201 - and a controller sits outside any transaction, so
 * {@link AuditWriter}'s new transaction is genuinely independent instead of being nested
 * inside business work that may still roll back.
 *
 * <p>Both outcomes are recorded. An audit trail of successes answers "what changed"; only
 * one that also holds the refusals answers "who has been trying to change things they
 * cannot", which is the question that gets asked after an incident.
 */
@Slf4j
@Aspect
@Component
@Order(AuditAspect.ORDER)
@RequiredArgsConstructor
public class AuditAspect {

    /**
     * Runs outside Spring Security's method-security interceptor.
     *
     * <p>{@code @PreAuthorize} advice sits at order 200
     * ({@code AuthorizationInterceptorsOrder.PRE_AUTHORIZE}), and lower numbers wrap
     * higher ones. At 0 this aspect wraps the authorization check and therefore sees the
     * {@link AccessDeniedException} it throws; left unordered it would sit inside the check
     * and never run for a denied call - losing the entries an audit trail exists for. It
     * must stay below 200.
     */
    static final int ORDER = 0;

    private final AuditWriter auditWriter;

    @Around("@annotation(audited)")
    public Object audit(ProceedingJoinPoint joinPoint, Audited audited) throws Throwable {
        Object result;
        try {
            result = joinPoint.proceed();
        } catch (Throwable failure) {
            persist(event(audited, joinPoint.getArgs(), null, failure));
            throw failure;
        }
        persist(event(audited, joinPoint.getArgs(), result, null));
        return result;
    }

    /**
     * Writes the entry, swallowing anything that goes wrong doing so.
     *
     * <p>The audit trail must never be the reason a request fails. A full disk or a schema
     * mismatch in this table should cost visibility, not the user's work - and on the
     * failure path rethrowing here would replace the real exception with a bookkeeping one,
     * hiding the very problem the caller needs to see. Logged at error because a trail
     * that has silently stopped recording is worth waking up to.
     */
    private void persist(AuditEvent event) {
        try {
            auditWriter.write(event);
        } catch (RuntimeException e) {
            log.error("Failed to write audit entry for action {}: {}", event.action(), e.getMessage(), e);
        }
    }

    private AuditEvent event(Audited audited, Object[] args, Object result, Throwable failure) {
        HttpServletRequest request = currentRequest();
        return new AuditEvent(
                audited.action(),
                blankToNull(audited.entityType()),
                entityId(args, result),
                blankToNull(audited.description()),
                claimedActorEmail(args),
                request == null ? null : request.getMethod(),
                request == null ? null : request.getRequestURI(),
                statusCode(result, failure),
                request == null ? null : clientAddress(request),
                request == null ? null : request.getHeader("User-Agent"),
                failure == null);
    }

    /**
     * The status the client will be sent.
     *
     * <p>On the failure path this repeats the mapping {@code GlobalExceptionHandler} will
     * apply a moment later, because the aspect runs first and the handler's answer is not
     * available yet. The branches below cover everything reachable: a bad request body or a
     * failed {@code @Valid} check is thrown during argument resolution, before the method -
     * and therefore this aspect - is ever entered.
     */
    private Integer statusCode(Object result, Throwable failure) {
        if (failure == null) {
            // Null for a void or plain-object return: unknown, rather than an assumed 200.
            return result instanceof ResponseEntity<?> response ? response.getStatusCode().value() : null;
        }
        if (failure instanceof ApiException apiException) {
            return apiException.getStatus().value();
        }
        if (failure instanceof AccessDeniedException) {
            return HttpStatus.FORBIDDEN.value();
        }
        if (failure instanceof AuthenticationException) {
            return HttpStatus.UNAUTHORIZED.value();
        }
        return HttpStatus.INTERNAL_SERVER_ERROR.value();
    }

    /**
     * The id of whatever was touched: the first {@code UUID} argument, else the id of what
     * came back.
     *
     * <p>A heuristic, and deliberately not an expression language. Every audited endpoint
     * either takes the entity's id as a path variable or creates something and returns it,
     * so SpEL would buy configurability nobody needs and hand a cross-cutting concern a
     * new way to throw. Where the heuristic misses it records nothing rather than something
     * wrong, and the path on the row still says which resource was addressed.
     */
    private String entityId(Object[] args, Object result) {
        for (Object arg : args) {
            if (arg instanceof UUID id) {
                return id.toString();
            }
        }
        Object body = result instanceof ResponseEntity<?> response ? response.getBody() : result;
        return stringProperty(body, "getId");
    }

    /**
     * An email out of the request body, for the case where there is no authenticated user.
     *
     * <p>Only the auth endpoints reach {@link AuditWriter} without a security context, and
     * a failed login with no actor recorded is an entry saying that somebody, somewhere,
     * failed to log in as somebody - true, and useless. The writer decides whether to use
     * this; collecting it unconditionally keeps the decision in one place.
     */
    private String claimedActorEmail(Object[] args) {
        for (Object arg : args) {
            String email = stringProperty(arg, "getEmail");
            if (email != null) {
                return email;
            }
        }
        return null;
    }

    /** Reads a no-argument getter if the object has one, else null. */
    private String stringProperty(Object target, String getterName) {
        if (target == null) {
            return null;
        }
        try {
            Method getter = target.getClass().getMethod(getterName);
            Object value = getter.invoke(target);
            return value == null ? null : value.toString();
        } catch (ReflectiveOperationException | RuntimeException e) {
            // No such accessible getter. Not worth a log line - most arguments and plenty
            // of responses, collections among them, legitimately have neither property.
            return null;
        }
    }

    /**
     * Where the request came from, proxy chain included.
     *
     * <p>Unlike {@code RateLimitFilter}, this records {@code X-Forwarded-For} whether or
     * not it is configured as trustworthy, and keeps {@code getRemoteAddr()} beside it. An
     * audit trail is a record, not a decision: a forged header is itself evidence, and
     * dropping it would throw away the only trace of the attempt.
     */
    private String clientAddress(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        String remote = request.getRemoteAddr();
        return StringUtils.hasText(forwarded) ? forwarded + " (via " + remote + ")" : remote;
    }

    /** The request behind this call, or null when a scheduled job or worker is the actor. */
    private HttpServletRequest currentRequest() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        return attributes instanceof ServletRequestAttributes servletAttributes
                ? servletAttributes.getRequest()
                : null;
    }

    private String blankToNull(String value) {
        return StringUtils.hasText(value) ? value : null;
    }
}
