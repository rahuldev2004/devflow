package com.devflow.entity;

/**
 * How serious a finding is. Ordered most severe first so
 * {@code Comparable} ordering and {@code Enum.compareTo} both sort the way a
 * reviewer expects.
 *
 * <p>The numeric penalty each severity applies to a score is deliberately not
 * here - it is configurable under {@code devflow.analyzer.severity-weights}.
 */
public enum Severity {

    CRITICAL("Critical"),
    HIGH("High"),
    MEDIUM("Medium"),
    LOW("Low"),
    INFO("Info");

    private final String label;

    Severity(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    /** True for the two severities that should block a merge. */
    public boolean isBlocking() {
        return this == CRITICAL || this == HIGH;
    }
}
