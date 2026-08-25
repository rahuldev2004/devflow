package com.devflow.dto;

import com.devflow.entity.AiReview;
import com.devflow.entity.AiVerdict;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The AI reviewer's summary of a pull request.
 *
 * <p>{@code provider} is exposed so the UI can be honest about where the text
 * came from: {@code heuristic} means DevFlow generated it from its own rules
 * rather than calling a model.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiReviewResponse {

    private UUID id;
    private String provider;
    private String model;

    private String summary;
    private AiVerdict verdict;
    private Integer confidence;

    private List<String> strengths;
    private List<String> concerns;
    private List<String> recommendations;

    private Long latencyMs;
    private Instant createdAt;

    public static AiReviewResponse fromEntity(AiReview review) {
        return AiReviewResponse.builder()
                .id(review.getId())
                .provider(review.getProvider())
                .model(review.getModel())
                .summary(review.getSummary())
                .verdict(review.getVerdict())
                .confidence(review.getConfidence())
                .strengths(review.getStrengths())
                .concerns(review.getConcerns())
                .recommendations(review.getRecommendations())
                .latencyMs(review.getLatencyMs())
                .createdAt(review.getCreatedAt())
                .build();
    }
}
