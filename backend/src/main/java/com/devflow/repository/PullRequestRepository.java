package com.devflow.repository;

import com.devflow.entity.PullRequest;
import com.devflow.entity.PullRequestState;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PullRequestRepository extends JpaRepository<PullRequest, UUID> {

    /** The natural key: PR numbers are unique per repository, not globally. */
    Optional<PullRequest> findByRepositoryIdAndNumber(UUID repositoryId, int number);

    Page<PullRequest> findByRepositoryId(UUID repositoryId, Pageable pageable);

    Page<PullRequest> findByRepositoryIdAndState(UUID repositoryId, PullRequestState state, Pageable pageable);

    Page<PullRequest> findByRepository_Organization_Id(UUID organizationId, Pageable pageable);

    Page<PullRequest> findByRepository_Organization_IdAndState(
            UUID organizationId, PullRequestState state, Pageable pageable);

    /**
     * Cross-repository listing, restricted to an explicit set of repositories.
     *
     * <p>The caller resolves which repositories it may see and passes their ids,
     * rather than this filtering by organisation: a DEVELOPER belongs to the
     * organisation but is only a member of some of its repositories, and an
     * organisation-scoped query would quietly show them the rest.
     *
     * <p>Callers must guard against an empty collection - {@code in ()} is not
     * valid SQL on every database.
     */
    Page<PullRequest> findByRepositoryIdInOrderByUpdatedAtDesc(
            Collection<UUID> repositoryIds, Pageable pageable);

    Page<PullRequest> findByRepositoryIdInAndStateOrderByUpdatedAtDesc(
            Collection<UUID> repositoryIds, PullRequestState state, Pageable pageable);

    long countByRepositoryId(UUID repositoryId);

    long countByRepositoryIdAndState(UUID repositoryId, PullRequestState state);

    long countByRepository_Organization_Id(UUID organizationId);

    long countByRepository_Organization_IdAndState(UUID organizationId, PullRequestState state);

    /**
     * One author's pull requests opened inside a window - the rollup's input.
     *
     * <p>Half-open ({@code >= from}, {@code < to}) rather than the derived
     * {@code Between}, which is inclusive at both ends and would count a pull request
     * opened exactly at midnight into two adjacent windows. Adjacent windows summing to
     * more than the total is the kind of error nobody reports and nobody can reproduce.
     */
    @Query("""
            select pr
            from PullRequest pr
            where pr.author.id = :authorId
              and pr.openedAt >= :from
              and pr.openedAt < :to
            """)
    List<PullRequest> findOpenedByAuthorInWindow(@Param("authorId") UUID authorId,
                                                 @Param("from") Instant from,
                                                 @Param("to") Instant to);

    /**
     * One author's pull requests merged inside a window.
     *
     * <p>Anchored on the merge, not the open, so a pull request opened in March and
     * merged in April counts towards April's throughput. Anchoring everything on
     * {@code openedAt} would be one query fewer and would report zero merges for a team
     * whose reviews take longer than a window.
     */
    @Query("""
            select pr
            from PullRequest pr
            where pr.author.id = :authorId
              and pr.mergedAt >= :from
              and pr.mergedAt < :to
            """)
    List<PullRequest> findMergedByAuthorInWindow(@Param("authorId") UUID authorId,
                                                 @Param("from") Instant from,
                                                 @Param("to") Instant to);

    /**
     * Recent activity feed for the dashboard. Eagerly fetches the repository
     * because the feed shows {@code owner/name} on every row and
     * {@code open-in-view} is disabled, so a lazy load here would throw.
     */
    @Query("""
            select pr
            from PullRequest pr
            join fetch pr.repository r
            where r.organization.id = :organizationId
            order by pr.updatedAt desc
            """)
    List<PullRequest> findRecentForOrganization(@Param("organizationId") UUID organizationId, Pageable pageable);

    @Query("""
            select avg(pr.overallScore)
            from PullRequest pr
            where pr.repository.id = :repositoryId
              and pr.overallScore is not null
            """)
    Double findAverageOverallScore(@Param("repositoryId") UUID repositoryId);

    /**
     * Raw {@code (openedAt, mergedAt)} pairs for lead-time statistics.
     *
     * <p>Averaging the interval in SQL would mean a dialect-specific date
     * function - H2 and PostgreSQL disagree - and the project has to run on both.
     * The window is bounded by {@code since}, so this stays a small result set
     * and the arithmetic happens in the service.
     */
    @Query("""
            select pr.openedAt, pr.mergedAt
            from PullRequest pr
            where pr.repository.organization.id = :organizationId
              and pr.openedAt is not null
              and pr.mergedAt is not null
              and pr.mergedAt >= :since
            """)
    List<Object[]> findMergeDurations(@Param("organizationId") UUID organizationId,
                                      @Param("since") Instant since);

    /** Open timestamps for the activity chart; bucketed per day in the service. */
    @Query("""
            select pr.openedAt
            from PullRequest pr
            where pr.repository.organization.id = :organizationId
              and pr.openedAt >= :since
            order by pr.openedAt asc
            """)
    List<Instant> findOpenedAtSince(@Param("organizationId") UUID organizationId,
                                    @Param("since") Instant since);

    @Query("""
            select pr.state, count(pr)
            from PullRequest pr
            where pr.repository.organization.id = :organizationId
            group by pr.state
            """)
    List<Object[]> countByStateForOrganization(@Param("organizationId") UUID organizationId);
}
