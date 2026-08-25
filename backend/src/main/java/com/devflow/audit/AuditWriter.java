package com.devflow.audit;

import com.devflow.entity.AuditLog;
import com.devflow.entity.User;
import com.devflow.repository.AuditLogRepository;
import com.devflow.service.CurrentUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Persists audit entries in a transaction of their own.
 *
 * <p>{@code REQUIRES_NEW} rather than the default. As things stand {@link AuditAspect}
 * advises controllers, which are not transactional, so the default would already give each
 * entry a fresh transaction - the explicit propagation is what stops that from being a
 * coincidence. The entries most worth having are the ones for actions that failed, and
 * inside a caller's transaction a failed action has already marked it rollback-only: the
 * entry would be discarded along with the work it was describing, leaving a trail complete
 * except for exactly the rows somebody would go looking for. Declaring the propagation
 * means that stays true if {@code @Audited} is ever put on a service method instead.
 *
 * <p>A separate bean because {@code @Transactional} is applied by a proxy: the aspect
 * calling a method on {@code this} would get no transaction at all, new or otherwise.
 */
@Service
@RequiredArgsConstructor
public class AuditWriter {

    private final AuditLogRepository auditLogRepository;
    private final CurrentUserService currentUserService;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void write(AuditEvent event) {
        // Resolved here rather than in the aspect so the User is managed by the same
        // transaction that saves the row. The security context is a thread-local and is
        // still populated on the failure path, which is what makes "who tried this"
        // answerable at all.
        User actor = currentUserService.find().orElse(null);

        AuditLog entry = AuditLog.builder()
                .user(actor)
                .actorEmail(fit(actorEmail(actor, event), 255))
                .action(fit(event.action(), 100))
                .entityType(fit(event.entityType(), 50))
                .entityId(fit(event.entityId(), 100))
                .description(event.description())   // TEXT, no length to fit
                .httpMethod(fit(event.httpMethod(), 10))
                .path(fit(event.path(), 500))
                .statusCode(event.statusCode())
                .ipAddress(fit(event.ipAddress(), 100))
                .userAgent(fit(event.userAgent(), 500))
                .success(event.success())
                .build();

        auditLogRepository.save(entry);
    }

    /**
     * Who to name in the entry, in descending order of how much it can be trusted.
     *
     * <p>The authenticated user first. Failing that, the email the request claimed - which
     * only ever happens on the public auth endpoints, because everything else is behind
     * {@code anyRequest().authenticated()} and so has a context by the time it runs. That
     * bound matters: on those endpoints the email in the body <em>is</em> the subject,
     * whereas elsewhere a body's email could easily be somebody else's.
     *
     * <p>"system" last rather than null, because the column is what the log viewer displays
     * and a blank actor reads as missing data instead of as a scheduled job.
     *
     * <p>The {@code user} foreign key is deliberately left null in the claimed case. An
     * unverified email in a text column is a claim; the same email resolved to a row would
     * look like proof of who was there.
     */
    private String actorEmail(User actor, AuditEvent event) {
        if (actor != null) {
            return actor.getEmail();
        }
        return StringUtils.hasText(event.claimedActorEmail()) ? event.claimedActorEmail() : "system";
    }

    /**
     * Trims a value to its column width.
     *
     * <p>Not defensive for its own sake: {@code User-Agent} and {@code X-Forwarded-For}
     * are attacker-controlled and routinely longer than the columns holding them. Without
     * this, one oversized header turns every audited call from that client into a failed
     * insert - silently, because the writer's exception is swallowed by design - and the
     * trail goes quiet precisely while somebody is poking at it.
     */
    private String fit(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
