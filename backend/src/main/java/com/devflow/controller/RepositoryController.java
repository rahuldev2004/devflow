package com.devflow.controller;

import com.devflow.audit.Audited;
import com.devflow.dto.*;
import com.devflow.service.RepositoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Repository management (blueprint section 16).
 *
 * <p>{@code @PreAuthorize} here is the coarse gate: it keeps a VIEWER out of every
 * mutation. The finer question - whether this particular user may change this
 * particular repository - depends on their membership row and is answered inside
 * {@link RepositoryService}.
 */
@RestController
@RequestMapping("/api/repositories")
@RequiredArgsConstructor
@Tag(name = "Repositories", description = "Connect and manage GitHub repositories")
public class RepositoryController {

    private static final String CAN_WRITE = "hasAnyRole('ADMIN', 'DEVELOPER')";

    private final RepositoryService repositoryService;

    @GetMapping
    @Operation(summary = "List the repositories the current user can see")
    public ResponseEntity<List<RepositoryResponse>> list() {
        return ResponseEntity.ok(repositoryService.listVisible());
    }

    @GetMapping("/connectable")
    @Operation(summary = "List GitHub repositories that are not connected yet")
    @PreAuthorize(CAN_WRITE)
    public ResponseEntity<List<ConnectableRepositoryResponse>> listConnectable() {
        return ResponseEntity.ok(repositoryService.listConnectable());
    }

    @PostMapping("/connect")
    @Operation(summary = "Connect a GitHub repository, register its webhook and import its pull requests")
    @PreAuthorize(CAN_WRITE)
    @Audited(action = "REPOSITORY_CONNECTED", entityType = "Repository",
            description = "Connected a GitHub repository to DevFlow")
    public ResponseEntity<RepositoryResponse> connect(@Valid @RequestBody ConnectRepositoryRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(repositoryService.connect(request));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get one repository")
    public ResponseEntity<RepositoryResponse> get(@PathVariable UUID id) {
        return ResponseEntity.ok(repositoryService.get(id));
    }

    @GetMapping("/{id}/members")
    @Operation(summary = "List the members of a repository")
    public ResponseEntity<List<RepositoryMemberResponse>> members(@PathVariable UUID id) {
        return ResponseEntity.ok(repositoryService.listMembers(id));
    }

    @PatchMapping("/{id}/settings")
    @Operation(summary = "Update repository settings, e.g. pause analysis")
    @PreAuthorize(CAN_WRITE)
    @Audited(action = "REPOSITORY_SETTINGS_UPDATED", entityType = "Repository",
            description = "Changed repository analysis settings")
    public ResponseEntity<RepositoryResponse> updateSettings(
            @PathVariable UUID id,
            @RequestBody UpdateRepositorySettingsRequest request
    ) {
        return ResponseEntity.ok(repositoryService.updateSettings(id, request));
    }

    @PostMapping("/{id}/sync")
    @Operation(summary = "Re-import pull requests from GitHub")
    @PreAuthorize(CAN_WRITE)
    @Audited(action = "REPOSITORY_SYNCED", entityType = "Repository",
            description = "Re-imported pull requests from GitHub")
    public ResponseEntity<SyncResultResponse> sync(@PathVariable UUID id) {
        return ResponseEntity.ok(repositoryService.sync(id));
    }

    @PostMapping("/{id}/webhook")
    @Operation(summary = "Register the DevFlow webhook on GitHub")
    @PreAuthorize(CAN_WRITE)
    @Audited(action = "WEBHOOK_REGISTERED", entityType = "Repository",
            description = "Registered the DevFlow webhook on GitHub")
    public ResponseEntity<RepositoryResponse> registerWebhook(@PathVariable UUID id) {
        return ResponseEntity.ok(repositoryService.registerWebhook(id));
    }

    @DeleteMapping("/{id}/webhook")
    @Operation(summary = "Remove the DevFlow webhook from GitHub")
    @PreAuthorize(CAN_WRITE)
    @Audited(action = "WEBHOOK_REMOVED", entityType = "Repository",
            description = "Removed the DevFlow webhook from GitHub")
    public ResponseEntity<RepositoryResponse> removeWebhook(@PathVariable UUID id) {
        return ResponseEntity.ok(repositoryService.removeWebhook(id));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Disconnect a repository, keeping its analysis history")
    @PreAuthorize(CAN_WRITE)
    @Audited(action = "REPOSITORY_DISCONNECTED", entityType = "Repository",
            description = "Disconnected a repository; its analysis history was kept")
    public ResponseEntity<Void> disconnect(@PathVariable UUID id) {
        repositoryService.disconnect(id);
        return ResponseEntity.noContent().build();
    }
}
