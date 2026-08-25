package com.devflow.audit;

import com.devflow.dto.AuditLogResponse;
import com.devflow.dto.PageResponse;
import com.devflow.repository.AuditLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Reads back the audit trail for the admin log viewer (blueprint section 13).
 *
 * <p>Read-only and organisation-blind, unlike every other service here. That is not an
 * oversight: {@code audit_logs} is a single-tenant table in a single-tenant deployment, the
 * endpoint is ADMIN-only, and the entries an administrator most needs are the ones with no
 * organisation attached at all - failed logins, scheduled jobs, actions by accounts that
 * have since been deleted. Filtering by organisation would hide exactly those.
 */
@Service
@RequiredArgsConstructor
public class AuditLogService {

    private final AuditLogRepository auditLogRepository;

    /**
     * A page of entries, newest first, with any combination of the filters applied.
     *
     * <p>Every filter is nullable and means "do not filter". The repository query handles
     * that, so there is no branching here and no combination that can be missed.
     */
    @Transactional(readOnly = true)
    public PageResponse<AuditLogResponse> list(String action, UUID userId, Instant since, Pageable pageable) {
        return PageResponse.of(
                auditLogRepository.search(blankToNull(action), userId, since, pageable),
                AuditLogResponse::fromEntity);
    }

    /** The action names present in the table, for the viewer's filter dropdown. */
    @Transactional(readOnly = true)
    public List<String> actions() {
        return auditLogRepository.findDistinctActions();
    }

    /**
     * Treats an empty query string as absent.
     *
     * <p>A cleared filter box submits {@code ?action=}, which binds to {@code ""}. Passed
     * through it would match nothing, so the page would come back empty and look like a
     * trail with no entries in it.
     */
    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
