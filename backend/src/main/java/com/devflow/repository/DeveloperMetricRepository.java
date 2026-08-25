package com.devflow.repository;

import com.devflow.entity.DeveloperMetric;
import com.devflow.entity.MetricPeriod;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DeveloperMetricRepository extends JpaRepository<DeveloperMetric, UUID> {

    Optional<DeveloperMetric> findByUserIdAndRepositoryIdAndPeriodTypeAndPeriodStart(
            UUID userId, UUID repositoryId, MetricPeriod periodType, LocalDate periodStart);

    /**
     * The organisation-wide row for a user. Separate method because
     * {@code repository_id is null} cannot be expressed by passing null to the
     * method above - Spring Data would generate {@code = null}, which never
     * matches.
     */
    Optional<DeveloperMetric> findByUserIdAndRepositoryIsNullAndPeriodTypeAndPeriodStart(
            UUID userId, MetricPeriod periodType, LocalDate periodStart);

    List<DeveloperMetric> findByUserIdAndPeriodTypeAndPeriodStartBetweenOrderByPeriodStartAsc(
            UUID userId, MetricPeriod periodType, LocalDate from, LocalDate to);

    List<DeveloperMetric> findByPeriodTypeAndPeriodStart(MetricPeriod periodType, LocalDate periodStart);

    /** Leaderboard rows for the team page, newest window first. */
    @Query("""
            select dm
            from DeveloperMetric dm
            join fetch dm.user
            where dm.user.organization.id = :organizationId
              and dm.repository is null
              and dm.periodType = :periodType
              and dm.periodStart = :periodStart
            order by dm.productivityScore desc nulls last
            """)
    List<DeveloperMetric> findLeaderboard(@Param("organizationId") UUID organizationId,
                                          @Param("periodType") MetricPeriod periodType,
                                          @Param("periodStart") LocalDate periodStart);

    /**
     * The most recent window that actually has organisation-wide rows, at or before
     * {@code notAfter}. Null when the rollup has never run for this organisation.
     *
     * <p>The team page asks for "the current leaderboard", but the current window is
     * empty until the next scheduled rollup - on a fresh install, for up to a day.
     * Resolving the window first means the page shows the most recent real ranking
     * instead of an empty table, which is the difference between "quiet week" and
     * "this feature is broken". Bounded by {@code notAfter} so a row written with a
     * skewed clock cannot pull the page into the future.
     */
    @Query("""
            select max(dm.periodStart)
            from DeveloperMetric dm
            where dm.user.organization.id = :organizationId
              and dm.repository is null
              and dm.periodType = :periodType
              and dm.periodStart <= :notAfter
            """)
    LocalDate findLatestWindowStart(@Param("organizationId") UUID organizationId,
                                    @Param("periodType") MetricPeriod periodType,
                                    @Param("notAfter") LocalDate notAfter);
}
