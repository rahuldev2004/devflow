package com.devflow.entity;

/**
 * What happened to a file in a pull request. Mirrors GitHub's
 * {@code files[].status} values.
 */
public enum FileChangeType {

    ADDED,
    MODIFIED,
    REMOVED,
    RENAMED,
    COPIED,
    CHANGED,
    UNCHANGED;

    public static FileChangeType fromGitHub(String status) {
        if (status == null) {
            return MODIFIED;
        }
        return switch (status.toLowerCase()) {
            case "added" -> ADDED;
            case "removed" -> REMOVED;
            case "renamed" -> RENAMED;
            case "copied" -> COPIED;
            case "changed" -> CHANGED;
            case "unchanged" -> UNCHANGED;
            default -> MODIFIED;
        };
    }

    /** A removed file has no content left to analyse. */
    public boolean isAnalysable() {
        return this != REMOVED && this != UNCHANGED;
    }
}
