package com.devflow.service;

import com.devflow.dto.CountByLabelResponse;
import com.devflow.dto.PageResponse;
import com.devflow.dto.SecurityFindingResponse;
import com.devflow.entity.FindingStatus;
import com.devflow.entity.Repository;
import com.devflow.entity.SecurityFinding;
import com.devflow.entity.Severity;
import com.devflow.repository.SecurityFindingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The security page: every open vulnerability across the repositories the caller can
 * see, in one filterable list (blueprint section 11).
 *
 * <p>Distinct from {@code CodeReviewService.securityFindings}, which answers "what did
 * this one review find". The question here is the other one - "where are we exposed
 * right now" - and it crosses repositories, pull requests and reviews, so no single
 * review is the right place to hang it off.
 *
 * <p>Scoping is the interesting part. Everything is restricted to
 * {@link RepositoryService#visibleRepositories()}, which for anyone other than an ADMIN
 * means the repositories they hold a membership row on. The organisation-wide numbers in
 * {@link AnalyticsService} are counts; these are findings, complete with the file, the
 * line and a description of how the vulnerability works. A developer who cannot read a
 * repository's code has no business reading its exploit inventory.
 *
 * <p>That is also why the summary here is computed over the same repository set rather
 * than reusing the organisation-wide breakdown: tiles that count more than the table
 * underneath them look like a page dropping rows.
 */
@Service
@RequiredArgsConstructor
public class SecurityFindingService {

    private final SecurityFindingRepository securityFindingRepository;
    private final RepositoryService repositoryService;

    /**
     * The filtered list.
     *
     * <p>A null filter means "no restriction" rather than "match null" - the query
     * handles all three the same way. {@code vulnerabilityType} is matched exactly,
     * because the values come from {@link #vulnerabilityTypes()} and a substring match
     * would make "SQL Injection" also select "NoSQL Injection".
     */
    @Transactional(readOnly = true)
    public PageResponse<SecurityFindingResponse> list(UUID repositoryId,
                                                     Severity severity,
                                                     FindingStatus status,
                                                     String vulnerabilityType,
                                                     Pageable pageable) {
        List<UUID> scope = scope(repositoryId);
        if (scope.isEmpty()) {
            return PageResponse.of(Page.<SecurityFinding>empty(pageable), SecurityFindingResponse::fromEntity);
        }

        Page<SecurityFinding> page = securityFindingRepository.search(
                scope, severity, status, blankToNull(vulnerabilityType), pageable);
        return PageResponse.of(page, SecurityFindingResponse::fromEntity);
    }

    /**
     * Open findings per severity, in {@code Severity}'s own order.
     *
     * <p>Severities with nothing against them are still returned, as zero. A tile that
     * disappears when it reaches zero is the one piece of good news the page never gets
     * to deliver, and it makes the row of tiles change width as findings are fixed.
     */
    @Transactional(readOnly = true)
    public List<CountByLabelResponse> severityBreakdown() {
        List<UUID> scope = scope(null);
        Map<String, Long> counts = new HashMap<>();
        if (!scope.isEmpty()) {
            for (Object[] row : securityFindingRepository.countOpenBySeverityForRepositories(scope)) {
                if (row.length >= 2 && row[0] != null) {
                    counts.put(String.valueOf(row[0]), row[1] instanceof Number number ? number.longValue() : 0L);
                }
            }
        }

        List<CountByLabelResponse> result = new ArrayList<>(Severity.values().length);
        for (Severity value : Severity.values()) {
            result.add(CountByLabelResponse.of(value.name(), counts.get(value.name())));
        }
        return result;
    }

    /** The vulnerability classes actually present, for the filter dropdown. */
    @Transactional(readOnly = true)
    public List<String> vulnerabilityTypes() {
        List<UUID> scope = scope(null);
        return scope.isEmpty() ? List.of() : securityFindingRepository.findDistinctVulnerabilityTypes(scope);
    }

    /**
     * Which repositories this call may read.
     *
     * <p>With a {@code repositoryId} the access check is explicit and answers 404 when
     * it fails, which is what the repository detail page does for the same id - a
     * silently empty list would read as "no vulnerabilities" rather than "not yours".
     * Without one, the caller's whole visible set.
     */
    private List<UUID> scope(UUID repositoryId) {
        if (repositoryId != null) {
            return List.of(repositoryService.requireReadAccess(repositoryId).getId());
        }
        return repositoryService.visibleRepositories().stream()
                .map(Repository::getId)
                .toList();
    }

    private String blankToNull(String value) {
        return StringUtils.hasText(value) ? value : null;
    }
}
