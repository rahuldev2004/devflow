package com.devflow.entity;

/**
 * The AI reviewer's overall call on a pull request, mirroring the three
 * outcomes a human reviewer has on GitHub.
 */
public enum AiVerdict {

    APPROVE("Looks good to merge"),
    COMMENT("Merge-able, but worth a look"),
    REQUEST_CHANGES("Should not merge as-is");

    private final String label;

    AiVerdict(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
