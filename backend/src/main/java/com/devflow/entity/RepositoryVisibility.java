package com.devflow.entity;

/** GitHub repository visibility. */
public enum RepositoryVisibility {

    PUBLIC,
    PRIVATE,
    INTERNAL;

    public static RepositoryVisibility fromGitHub(boolean isPrivate) {
        return isPrivate ? PRIVATE : PUBLIC;
    }
}
