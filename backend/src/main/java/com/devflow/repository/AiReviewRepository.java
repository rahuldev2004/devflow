package com.devflow.repository;

import com.devflow.entity.AiReview;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface AiReviewRepository extends JpaRepository<AiReview, UUID> {

    Optional<AiReview> findByCodeReviewId(UUID codeReviewId);

    /** Latest AI verdict for a PR, across all its analysis runs. */
    Optional<AiReview> findFirstByPullRequestIdOrderByCreatedAtDesc(UUID pullRequestId);

    long countByProvider(String provider);
}
