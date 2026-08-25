package com.devflow.entity;

/** What caused an analysis run to start. Useful when debugging the queue. */
public enum ReviewTrigger {

    /** A GitHub webhook delivery. */
    WEBHOOK,
    /** Someone pressed "Analyze" in the UI. */
    MANUAL,
    /** The nightly re-analysis job. */
    SCHEDULED,
    /** Produced by the demo data seeder. */
    DEMO
}
