package com.devflow.repository;

import com.devflow.entity.AnalysisStatus;
import com.devflow.entity.CodeReview;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CodeReviewRepository extends JpaRepository<CodeReview, UUID> {

    /** The review the UI shows: the most recent one that actually finished. */
    Optional<CodeReview> findFirstByPullRequestIdAndStatusOrderByCompletedAtDesc(
            UUID pullRequestId, AnalysisStatus status);

    /** Latest attempt regardless of outcome - including one still running. */
    Optional<CodeReview> findFirstByPullRequestIdOrderByCreatedAtDesc(UUID pullRequestId);

    /**
     * Every run for one pull request, newest first.
     *
     * <p>The graph is not an optimisation detail: {@code CodeReviewResponse.fromEntity}
     * reads the pull request's number and the actor's name, so without it a history of
     * twenty runs is forty-one queries.
     */
    @EntityGraph(attributePaths = {"pullRequest", "triggeredBy"})
    List<CodeReview> findByPullRequestIdOrderByCreatedAtDesc(UUID pullRequestId);

    /** Same reason for the graph as above; safe with paging since both are to-one. */
    @EntityGraph(attributePaths = {"pullRequest", "triggeredBy"})
    Page<CodeReview> findByPullRequest_Repository_Id(UUID repositoryId, Pageable pageable);

    @EntityGraph(attributePaths = {"pullRequest", "triggeredBy"})
    Page<CodeReview> findByPullRequest_Repository_Organization_Id(UUID organizationId, Pageable pageable);

    long countByPullRequest_Repository_IdAndStatus(UUID repositoryId, AnalysisStatus status);

    long countByPullRequest_Repository_Organization_IdAndStatus(UUID organizationId, AnalysisStatus status);

    /**
     * Analyses this user triggered on somebody else's pull request, inside a window.
     *
     * <p>The rollup's "pull requests reviewed". Re-analysing your own pull request is
     * not reviewing, so the author is excluded - but a pull request with no DevFlow
     * account behind it is somebody else's work by definition, hence the null branch.
     * Written as {@code <>} alone it would silently drop those rows, because SQL
     * comparisons against null are never true.
     */
    @Query("""
            select count(cr)
            from CodeReview cr
            where cr.triggeredBy.id = :userId
              and (cr.pullRequest.author is null or cr.pullRequest.author.id <> :userId)
              and cr.createdAt >= :from
              and cr.createdAt < :to
            """)
    long countTriggeredByInWindow(@Param("userId") UUID userId,
                                  @Param("from") Instant from,
                                  @Param("to") Instant to);

    /** Score history for the "quality over time" chart. */
    @Query("""
            select cr.completedAt, cr.overallScore, cr.qualityScore, cr.securityScore
            from CodeReview cr
            where cr.pullRequest.repository.id = :repositoryId
              and cr.status = com.devflow.entity.AnalysisStatus.COMPLETED
              and cr.completedAt is not null
            order by cr.completedAt asc
            """)
    List<Object[]> findScoreHistory(@Param("repositoryId") UUID repositoryId);

    /**
     * How long an analysis takes, over one organisation's completed reviews.
     *
     * <p>Scoped rather than global on purpose. A global average is a tempting
     * one-liner for a dashboard and it is also a number derived from other
     * customers' data - harmless-looking, still a leak, and impossible to spot in
     * review once it exists.
     */
    @Query("""
            select avg(cr.durationMs)
            from CodeReview cr
            where cr.pullRequest.repository.organization.id = :organizationId
              and cr.status = com.devflow.entity.AnalysisStatus.COMPLETED
              and cr.durationMs is not null
            """)
    Double findAverageDurationMs(@Param("organizationId") UUID organizationId);
}
