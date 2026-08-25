package com.devflow.controller;

import com.devflow.audit.AuditLogService;
import com.devflow.dto.AuditLogResponse;
import com.devflow.dto.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The admin audit log viewer (blueprint section 13).
 *
 * <p>{@code @PreAuthorize} on the class, so it applies to anything added here later. The
 * trail records who did what from which address; handing that to DEVELOPER or VIEWER turns
 * an accountability feature into an internal surveillance tool, and the {@code ipAddress}
 * column alone is enough to make it one.
 *
 * <p>Read-only by design. There is no endpoint to delete or amend an entry, and there
 * should not be: a trail an administrator can edit proves nothing about an administrator.
 * Retention is a database concern, handled by whoever runs the deployment.
 */
@RestController
@RequestMapping("/api/admin/audit-logs")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Audit Log", description = "Admin-only trail of state-changing actions")
public class AuditLogController {

    private static final int MAX_PAGE_SIZE = 100;

    private final AuditLogService auditLogService;

    @GetMapping
    @Operation(
            summary = "List audit entries, newest first",
            description = "All three filters are optional and combine. Failed actions are included - "
                    + "a refused attempt is usually the entry worth finding - so check the success flag "
                    + "rather than assuming every row describes something that happened."
    )
    public ResponseEntity<PageResponse<AuditLogResponse>> list(
            @RequestParam(required = false) String action,
            @RequestParam(required = false) UUID userId,
            // Absolute rather than "last N hours": the API stays exact and the UI does the
            // arithmetic for its dropdown. A relative parameter cannot express the one query
            // that matters after an incident, which is a specific window in the past.
            @RequestParam(required = false) Instant since,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE));
        return ResponseEntity.ok(auditLogService.list(action, userId, since, pageable));
    }

    @GetMapping("/actions")
    @Operation(
            summary = "Action names present in the trail",
            description = "For the filter dropdown. Reflects what has actually been recorded, so a "
                    + "fresh install returns an empty list rather than a catalogue of actions with no rows."
    )
    public ResponseEntity<List<String>> actions() {
        return ResponseEntity.ok(auditLogService.actions());
    }
}
