package com.devflow.entity;

/**
 * Per-repository access level, separate from the organisation-wide {@link Role}.
 *
 * <p>A user can be a DEVELOPER in the organisation but only a VIEWER on one
 * particular repository, which is why this is its own enum rather than a reuse
 * of {@code Role}.
 */
public enum MemberRole {

    OWNER,
    MAINTAINER,
    CONTRIBUTOR,
    VIEWER;

    /** Whether this level may trigger analysis or change repository settings. */
    public boolean canWrite() {
        return this == OWNER || this == MAINTAINER;
    }
}
