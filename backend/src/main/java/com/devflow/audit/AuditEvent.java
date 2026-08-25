package com.devflow.audit;

/**
 * What {@link AuditAspect} observed about one call, before it becomes a row.
 *
 * <p>A value type rather than a half-built {@code AuditLog}, so nothing detached and
 * JPA-managed crosses the transaction boundary between the aspect and
 * {@link AuditWriter} - the writer runs in its own transaction, and handing it an entity
 * built outside that transaction is how an unexpected merge gets introduced.
 *
 * <p>Every field is nullable except {@code action} and {@code success}. A scheduled job
 * has no HTTP request behind it, and an endpoint returning {@code void} has no status to
 * read; the entry records what is known and leaves the rest empty rather than inventing it.
 *
 * @param claimedActorEmail an email taken from the request body, used only when nobody is
 *                          authenticated. Unverified by definition - which is the point on
 *                          a failed login, where the whole value of the entry is knowing
 *                          which account somebody was trying to get into.
 */
public record AuditEvent(
        String action,
        String entityType,
        String entityId,
        String description,
        String claimedActorEmail,
        String httpMethod,
        String path,
        Integer statusCode,
        String ipAddress,
        String userAgent,
        boolean success) {
}
