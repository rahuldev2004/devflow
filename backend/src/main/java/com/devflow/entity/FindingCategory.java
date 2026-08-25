package com.devflow.entity;

/**
 * The four analysis dimensions from blueprint section 8. Every finding belongs
 * to exactly one, and each dimension gets its own 0-100 score.
 */
public enum FindingCategory {

    QUALITY("Code Quality"),
    SECURITY("Security"),
    PERFORMANCE("Performance"),
    MAINTAINABILITY("Maintainability");

    private final String label;

    FindingCategory(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
