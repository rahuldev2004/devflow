package com.devflow.repository;

import com.devflow.entity.FindingStatus;
import com.devflow.entity.SecurityFinding;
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

public interface SecurityFindingRepository extends JpaRepository<SecurityFinding, UUID> {

    List<SecurityFinding> findByCodeReviewId(UUID codeReviewId);

    /** See {@code ReviewFindingRepository.findByPullRequestFileIdIn} - same FK problem. */
    List<SecurityFinding> findByPullRequestFileIdIn(Collection<UUID> fileIds);

    Page<SecurityFinding> findByRepositoryId(UUID repositoryId, Pageable pageable);

    Page<SecurityFinding> findByRepositoryIdAndStatus(UUID repositoryId, FindingStatus status, Pageable pageable);

    Page<SecurityFinding> findByRepository_Organization_IdAndStatus(
            UUID organizationId, FindingStatus status, Pageable pageable);

    long countByCodeReviewId(UUID codeReviewId);

    long countByRepositoryIdAndStatus(UUID repositoryId, FindingStatus status);

    long countByRepositoryIdAndStatusAndSeverity(UUID repositoryId, FindingStatus status, Severity severity);

    long countByRepository_Organization_IdAndStatus(UUID organizationId, FindingStatus status);

    long countByRepository_Organization_IdAndStatusAndSeverity(
            UUID organizationId, FindingStatus status, Severity severity);

    /**
     * Security findings raised on one author's window of pull requests.
     *
     * <p>Every status, not just OPEN: this feeds a developer's history, and a finding
     * they introduced and then fixed still happened. Filtering to OPEN would rewrite
     * last quarter's numbers every time somebody closed something.
     */
    @Query("""
            select count(sf)
            from SecurityFinding sf
            where sf.codeReview.pullRequest.author.id = :authorId
              and sf.codeReview.pullRequest.openedAt >= :from
              and sf.codeReview.pullRequest.openedAt < :to
            """)
    long countByAuthorInWindow(@Param("authorId") UUID authorId,
                               @Param("from") Instant from,
                               @Param("to") Instant to);

    @Query("""
            select sf.severity, count(sf)
            from SecurityFinding sf
            where sf.repository.organization.id = :organizationId
              and sf.status = com.devflow.entity.FindingStatus.OPEN
            group by sf.severity
            """)
    List<Object[]> countBySeverityForOrganization(@Param("organizationId") UUID organizationId);

    /** Which vulnerability classes dominate - drives the security page summary. */
    @Query("""
            select sf.vulnerabilityType, sf.owaspCategory, count(sf)
            from SecurityFinding sf
            where sf.repository.organization.id = :organizationId
              and sf.status = com.devflow.entity.FindingStatus.OPEN
            group by sf.vulnerabilityType, sf.owaspCategory
            order by count(sf) desc
            """)
    List<Object[]> countByVulnerabilityType(@Param("organizationId") UUID organizationId, Pageable pageable);

    @Query("""
            select sf
            from SecurityFinding sf
            where sf.repository.organization.id = :organizationId
              and sf.status = com.devflow.entity.FindingStatus.OPEN
            order by
              case
                when sf.severity = com.devflow.entity.Severity.CRITICAL then 0
                when sf.severity = com.devflow.entity.Severity.HIGH then 1
                when sf.severity = com.devflow.entity.Severity.MEDIUM then 2
                when sf.severity = com.devflow.entity.Severity.LOW then 3
                else 4
              end asc,
              sf.createdAt desc
            """)
    List<SecurityFinding> findOpenBySeverityOrdered(@Param("organizationId") UUID organizationId, Pageable pageable);

    /**
     * The security page's table: every finding in a set of repositories, filtered.
     *
     * <p>Scoped by repository id rather than by organisation, unlike everything else
     * on this interface. That is the whole security argument for this query: repository
     * visibility is a membership row, not an organisation column
     * ({@code RepositoryService.canRead}), and this endpoint returns finding content -
     * file paths, code snippets, a description of how to exploit the thing. The
     * organisation-wide counts elsewhere are aggregates, where the same reasoning does
     * not apply. The caller passes the ids it has already established are visible.
     *
     * <p>Three optional filters in one query rather than eight derived finders, for the
     * reason given on {@code AuditLogRepository.search}. The ordering is severity-first
     * and lives here rather than in the {@code Pageable}, because "worst first" is not
     * a column: it is the {@code case} below.
     *
     * <p>{@code countQuery} is given explicitly. Spring Data derives one by rewriting
     * the select clause, and a derived count over an {@code order by} containing a
     * {@code case} expression is exactly where that rewriting has historically gone
     * wrong - a paginated endpoint that throws on page 1 is not worth saving six lines.
     */
    @Query(value = """
            select sf
            from SecurityFinding sf
            where sf.repository.id in :repositoryIds
              and (:severity is null or sf.severity = :severity)
              and (:status is null or sf.status = :status)
              and (:vulnerabilityType is null or sf.vulnerabilityType = :vulnerabilityType)
            order by
              case
                when sf.severity = com.devflow.entity.Severity.CRITICAL then 0
                when sf.severity = com.devflow.entity.Severity.HIGH then 1
                when sf.severity = com.devflow.entity.Severity.MEDIUM then 2
                when sf.severity = com.devflow.entity.Severity.LOW then 3
                else 4
              end asc,
              sf.createdAt desc
            """,
            countQuery = """
            select count(sf)
            from SecurityFinding sf
            where sf.repository.id in :repositoryIds
              and (:severity is null or sf.severity = :severity)
              and (:status is null or sf.status = :status)
              and (:vulnerabilityType is null or sf.vulnerabilityType = :vulnerabilityType)
            """)
    Page<SecurityFinding> search(@Param("repositoryIds") Collection<UUID> repositoryIds,
                                @Param("severity") Severity severity,
                                @Param("status") FindingStatus status,
                                @Param("vulnerabilityType") String vulnerabilityType,
                                Pageable pageable);

    /**
     * Open findings by severity across the same set of repositories {@link #search} sees.
     *
     * <p>Deliberately not reusing {@link #countBySeverityForOrganization}: the security
     * page's summary tiles sit directly above its table, and a tile counting the whole
     * organisation over a table showing only the caller's repositories is a page that
     * appears to be losing rows.
     */
    @Query("""
            select sf.severity, count(sf)
            from SecurityFinding sf
            where sf.repository.id in :repositoryIds
              and sf.status = com.devflow.entity.FindingStatus.OPEN
            group by sf.severity
            """)
    List<Object[]> countOpenBySeverityForRepositories(@Param("repositoryIds") Collection<UUID> repositoryIds);

    /** Vulnerability classes present in these repositories, for the filter dropdown. */
    @Query("""
            select distinct sf.vulnerabilityType
            from SecurityFinding sf
            where sf.repository.id in :repositoryIds
            order by sf.vulnerabilityType
            """)
    List<String> findDistinctVulnerabilityTypes(@Param("repositoryIds") Collection<UUID> repositoryIds);
}
