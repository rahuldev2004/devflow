package com.devflow.entity;

/**
 * Processing state of a stored webhook delivery.
 *
 * <p>Every delivery is persisted before any work happens, so a failure is
 * always visible and replayable rather than silently lost.
 */
public enum WebhookEventStatus {

    /** Stored, signature checked, job queued. */
    RECEIVED,
    PROCESSING,
    PROCESSED,
    FAILED,
    /** Valid delivery for an event type DevFlow does not act on, e.g. ping. */
    IGNORED,
    /** Signature did not verify - kept on purpose, as evidence. */
    REJECTED
}
