package com.devflow.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Acknowledges that an analysis was queued, not that it finished.
 *
 * <p>The distinction matters to the UI: the endpoint answers 202, so the review
 * scores on screen are still the previous ones. {@code pending} is what lets the
 * PR page say "3 ahead of you in the queue" rather than spinning silently, and
 * {@code analysisEngineInstalled} lets it admit when nothing will actually happen
 * - a queue that accepts jobs no one consumes is the most confusing possible
 * failure.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AnalysisQueuedResponse {

    private UUID pullRequestId;
    private String repositoryFullName;
    private int pullRequestNumber;

    /** Jobs waiting, this one included. -1 when the queue cannot be measured. */
    private int pending;

    /**
     * False until an {@code AnalysisPipeline} implementation is on the classpath.
     * The job is still queued and still retried; it just gets logged and dropped
     * by the worker.
     */
    private boolean analysisEngineInstalled;

    private Instant queuedAt;
}
