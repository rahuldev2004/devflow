package com.devflow.entity;

/**
 * Pull request lifecycle state. GitHub only reports {@code open} or
 * {@code closed} plus a {@code merged} flag, so {@link #MERGED} and
 * {@link #DRAFT} are derived when a PR is synced.
 */
public enum PullRequestState {

    OPEN,
    DRAFT,
    MERGED,
    CLOSED;

    public boolean isActive() {
        return this == OPEN || this == DRAFT;
    }
}
