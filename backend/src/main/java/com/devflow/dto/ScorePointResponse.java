package com.devflow.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * One point on the quality-over-time chart: the scores of one completed review.
 *
 * <p>Per review rather than per day. Two pushes an hour apart are two data points,
 * which is the honest shape - averaging them into a day would hide the fact that a
 * score moved twenty points and then moved back.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ScorePointResponse {

    private Instant at;
    private Integer overallScore;
    private Integer qualityScore;
    private Integer securityScore;

    /** From a {@code [completedAt, overall, quality, security]} row. */
    public static ScorePointResponse of(Object[] row) {
        return ScorePointResponse.builder()
                .at((Instant) row[0])
                .overallScore((Integer) row[1])
                .qualityScore((Integer) row[2])
                .securityScore((Integer) row[3])
                .build();
    }
}
