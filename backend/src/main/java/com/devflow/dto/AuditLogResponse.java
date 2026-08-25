package com.devflow.dto;

import com.devflow.entity.AuditLog;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/** An audit trail entry. Admin-only - see the {@code @PreAuthorize} on the controller. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditLogResponse {

    private UUID id;
    private String actorEmail;
    private String action;
    private String entityType;
    private String entityId;
    private String description;
    private String httpMethod;
    private String path;
    private Integer statusCode;
    private String ipAddress;
    private boolean success;
    private Instant createdAt;

    public static AuditLogResponse fromEntity(AuditLog log) {
        return AuditLogResponse.builder()
                .id(log.getId())
                .actorEmail(log.getActorEmail())
                .action(log.getAction())
                .entityType(log.getEntityType())
                .entityId(log.getEntityId())
                .description(log.getDescription())
                .httpMethod(log.getHttpMethod())
                .path(log.getPath())
                .statusCode(log.getStatusCode())
                .ipAddress(log.getIpAddress())
                .success(log.isSuccess())
                .createdAt(log.getCreatedAt())
                .build();
    }
}
