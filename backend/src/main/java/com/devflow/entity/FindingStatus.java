package com.devflow.entity;

/**
 * What a human has decided about a finding. Analysis creates findings as
 * {@link #OPEN}; everything else is a user action.
 */
public enum FindingStatus {

    OPEN,
    ACKNOWLEDGED,
    RESOLVED,
    FALSE_POSITIVE,
    IGNORED
}
