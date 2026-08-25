package com.devflow.entity;

/**
 * Progress of an analysis run. Used by both {@code pull_requests} (the latest
 * run) and {@code code_reviews} (each individual run).
 */
public enum AnalysisStatus {

    /** Queued, no worker has picked it up yet. */
    PENDING,
    IN_PROGRESS,
    COMPLETED,
    FAILED,
    /** Nothing analysable in the diff, e.g. only images or lock files changed. */
    SKIPPED;

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED || this == SKIPPED;
    }
}
