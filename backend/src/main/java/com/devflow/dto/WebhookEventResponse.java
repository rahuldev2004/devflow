package com.devflow.dto;

import com.devflow.entity.WebhookEvent;
import com.devflow.entity.WebhookEventStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * A webhook delivery, for the settings screen's delivery log.
 *
 * <p>The raw payload is deliberately not exposed: it can be large and it carries
 * repository content that has no business being in a UI list.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WebhookEventResponse {

    private UUID id;
    private String deliveryId;
    private String eventType;
    private String action;
    private String repositoryFullName;
    private Integer pullRequestNumber;
    private boolean signatureValid;
    private WebhookEventStatus status;
    private int attempts;
    private String errorMessage;
    private Instant receivedAt;
    private Instant processedAt;

    public static WebhookEventResponse fromEntity(WebhookEvent event) {
        return WebhookEventResponse.builder()
                .id(event.getId())
                .deliveryId(event.getDeliveryId())
                .eventType(event.getEventType())
                .action(event.getAction())
                .repositoryFullName(event.getRepositoryFullName())
                .pullRequestNumber(event.getPullRequestNumber())
                .signatureValid(event.isSignatureValid())
                .status(event.getStatus())
                .attempts(event.getAttempts())
                .errorMessage(event.getErrorMessage())
                .receivedAt(event.getReceivedAt())
                .processedAt(event.getProcessedAt())
                .build();
    }
}
