package com.devflow.controller;

import com.devflow.dto.AnalyticsOverviewResponse;
import com.devflow.dto.DeveloperAnalyticsResponse;
import com.devflow.dto.DeveloperMetricResponse;
import com.devflow.dto.RepositoryAnalyticsResponse;
import com.devflow.entity.MetricPeriod;
import com.devflow.service.AnalyticsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Aggregated metrics for the dashboard, the repository analytics tab and the team page
 * (blueprint sections 10 and 12).
 *
 * <p>Read-only, and no {@code @PreAuthorize} anywhere. Every role including VIEWER is
 * meant to see these numbers - that is what a VIEWER account is for - and the scoping
 * that actually matters is per-organisation and per-repository, which
 * {@code AnalyticsService} enforces on every call. A role check here would let the
 * organisation scope look optional.
 *
 * <p>Nothing takes an organisation id. The caller's organisation comes from their own
 * row, so there is no parameter to tamper with; an endpoint that accepted one would be
 * a cross-tenant read waiting for the day somebody forgot to compare it.
 */
@RestController
@RequestMapping("/api/analytics")
@RequiredArgsConstructor
@Tag(name = "Analytics", description = "Organisation, repository and developer metrics")
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    @GetMapping("/overview")
    @Operation(
            summary = "Everything the organisation dashboard shows, in one response",
            description = "Counters, three breakdowns and two trends. Scoped to the caller's organisation; "
                    + "an account that belongs to none gets zeros rather than an error."
    )
    public ResponseEntity<AnalyticsOverviewResponse> overview() {
        return ResponseEntity.ok(analyticsService.overview());
    }

    @GetMapping("/repositories/{id}")
    @Operation(
            summary = "One repository's score history and open work",
            description = "Requires read access to the repository; 404 otherwise, as elsewhere. "
                    + "The score history covers every completed review, so this is heavier than "
                    + "GET /api/repositories/{id} and is only fetched when the analytics tab opens."
    )
    public ResponseEntity<RepositoryAnalyticsResponse> repository(@PathVariable UUID id) {
        return ResponseEntity.ok(analyticsService.forRepository(id));
    }

    @GetMapping("/developers/{id}")
    @Operation(
            summary = "One developer's rollup history and totals",
            description = "Readable by anyone in the same organisation; 404 outside it. Returns empty "
                    + "windows for a developer the scheduled rollup has not covered yet, which is the "
                    + "correct answer on a fresh install rather than an error."
    )
    public ResponseEntity<DeveloperAnalyticsResponse> developer(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "WEEKLY") MetricPeriod period) {
        return ResponseEntity.ok(analyticsService.forDeveloper(id, period));
    }

    @GetMapping("/team")
    @Operation(
            summary = "Organisation leaderboard for the most recent completed window",
            description = "Ordered by productivity score, highest first. Each row carries its own "
                    + "periodStart, because the newest window with data may not be the current one - "
                    + "the rollup runs on a schedule, so today's window is usually still empty."
    )
    public ResponseEntity<List<DeveloperMetricResponse>> team(
            @RequestParam(defaultValue = "WEEKLY") MetricPeriod period) {
        return ResponseEntity.ok(analyticsService.leaderboard(period));
    }
}
