package com.devflow.repository;

import com.devflow.entity.FindingCategory;
import com.devflow.entity.FindingStatus;
import com.devflow.entity.ReviewFinding;
import com.devflow.entity.Severity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ReviewFindingRepository extends JpaRepository<ReviewFinding, UUID> {

    List<ReviewFinding> findByCodeReviewId(UUID codeReviewId);

    /**
     * Findings pointing at files that are about to be deleted.
     *
     * <p>{@code pull_request_file_id} is a nullable foreign key, so re-syncing a
     * force-pushed PR cannot simply drop the old file rows - the delete would be
     * refused. The sync service loads these and clears the link first, keeping the
     * historical finding while letting the stale file go.
     */
    List<ReviewFinding> findByPullRequestFileIdIn(Collection<UUID> fileIds);

    Page<ReviewFinding> findByCodeReviewId(UUID codeReviewId, Pageable pageable);

    Page<ReviewFinding> findByCodeReviewIdAndCategory(UUID codeReviewId, FindingCategory category, Pageable pageable);

    Page<ReviewFinding> findByCodeReviewIdAndSeverity(UUID codeReviewId, Severity severity, Pageable pageable);

    /**
     * Both filters at once, because the review page has both dropdowns.
     *
     * <p>A fourth derived query rather than filtering the single-filter result in the
     * service: narrowing a page after the database has already paged it returns fewer
     * rows than the caller asked for and a total that does not match what it holds.
     */
    Page<ReviewFinding> findByCodeReviewIdAndCategoryAndSeverity(
            UUID codeReviewId, FindingCategory category, Severity severity, Pageable pageable);

    /**
     * Findings for one review, worst first.
     *
     * <p>The severity is persisted as a string, so a plain {@code order by
     * severity} would sort alphabetically - CRITICAL, HIGH, INFO, LOW, MEDIUM -
     * which puts INFO above LOW. Hence the explicit ranking.
     */
    @Query("""
            select f
            from ReviewFinding f
            where f.codeReview.id = :codeReviewId
            order by
              case
                when f.severity = com.devflow.entity.Severity.CRITICAL then 0
                when f.severity = com.devflow.entity.Severity.HIGH then 1
                when f.severity = com.devflow.entity.Severity.MEDIUM then 2
                when f.severity = com.devflow.entity.Severity.LOW then 3
                else 4
              end asc,
              f.filePath asc,
              f.startLine asc
            """)
    List<ReviewFinding> findByCodeReviewIdSeverityOrdered(@Param("codeReviewId") UUID codeReviewId);

    long countByCodeReviewId(UUID codeReviewId);

    long countByCodeReviewIdAndSeverity(UUID codeReviewId, Severity severity);

    long countByCodeReviewIdAndCategory(UUID codeReviewId, FindingCategory category);

    long countByCodeReview_PullRequest_Repository_IdAndStatus(UUID repositoryId, FindingStatus status);

    /** Category breakdown for a repository, as {@code [FindingCategory, Long]} rows. */
    @Query("""
            select f.category, count(f)
            from ReviewFinding f
            where f.codeReview.pullRequest.repository.id = :repositoryId
              and f.status = com.devflow.entity.FindingStatus.OPEN
            group by f.category
            """)
    List<Object[]> countByCategoryForRepository(@Param("repositoryId") UUID repositoryId);

    /** Severity breakdown across the whole organisation, for the dashboard. */
    @Query("""
            select f.severity, count(f)
            from ReviewFinding f
            where f.codeReview.pullRequest.repository.organization.id = :organizationId
              and f.status = com.devflow.entity.FindingStatus.OPEN
            group by f.severity
            """)
    List<Object[]> countBySeverityForOrganization(@Param("organizationId") UUID organizationId);

    /** The rules that fire most often - "top issues" on the analytics page. */
    @Query("""
            select f.ruleId, f.title, f.severity, count(f)
            from ReviewFinding f
            where f.codeReview.pullRequest.repository.organization.id = :organizationId
              and f.status = com.devflow.entity.FindingStatus.OPEN
            group by f.ruleId, f.title, f.severity
            order by count(f) desc
            """)
    List<Object[]> findTopRules(@Param("organizationId") UUID organizationId, Pageable pageable);

    @Query("""
            select coalesce(sum(f.estimatedEffortMinutes), 0)
            from ReviewFinding f
            where f.codeReview.pullRequest.repository.id = :repositoryId
              and f.status = com.devflow.entity.FindingStatus.OPEN
            """)
    Long sumOpenEffortMinutes(@Param("repositoryId") UUID repositoryId);

    /**
     * Findings raised on one author's window of pull requests, by current status.
     *
     * <p>The rollup's "findings resolved", and worth being precise about what it counts:
     * findings on the pull requests this developer opened during the window that are
     * resolved <em>now</em> - not findings resolved during the window.
     * {@code review_findings} keeps no {@code resolved_at}, so the second number does
     * not exist, and reporting the first one under the second one's name would make a
     * developer's history change every time somebody triaged an old finding.
     */
    @Query("""
            select count(f)
            from ReviewFinding f
            where f.codeReview.pullRequest.author.id = :authorId
              and f.codeReview.pullRequest.openedAt >= :from
              and f.codeReview.pullRequest.openedAt < :to
              and f.status = :status
            """)
    long countByAuthorInWindow(@Param("authorId") UUID authorId,
                               @Param("from") Instant from,
                               @Param("to") Instant to,
                               @Param("status") FindingStatus status);
}
