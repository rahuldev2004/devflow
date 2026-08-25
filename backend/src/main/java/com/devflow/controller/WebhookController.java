package com.devflow.controller;

import com.devflow.dto.PageResponse;
import com.devflow.dto.WebhookEventResponse;
import com.devflow.entity.WebhookEvent;
import com.devflow.entity.WebhookEventStatus;
import com.devflow.exception.ApiException;
import com.devflow.jobs.AnalysisJobProcessor;
import com.devflow.jobs.AnalysisJobQueue;
import com.devflow.service.WebhookService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * The GitHub webhook endpoint (blueprint section 7).
 *
 * <p>{@code POST /api/webhooks/github} is the only path in this application reachable
 * without a JWT, because GitHub has no way to present one. Its authentication is the
 * HMAC signature on the body, checked in {@code WebhookSignatureVerifier}. Everything
 * else under {@code /api/webhooks} needs ADMIN.
 */
@Slf4j
@RestController
@RequestMapping("/api/webhooks")
@RequiredArgsConstructor
@Tag(name = "Webhooks", description = "GitHub delivery endpoint and the delivery log")
public class WebhookController {

    private final WebhookService webhookService;
    private final AnalysisJobQueue jobQueue;
    private final AnalysisJobProcessor jobProcessor;

    /**
     * Receives a delivery, stores it, queues the work, and returns immediately.
     *
     * <p>The body is taken as {@code byte[]} deliberately: the signature covers the
     * exact bytes GitHub sent, and letting Spring parse the JSON first would leave
     * nothing to verify against.
     *
     * <p>202 rather than 200, for everything that verified - including deliveries
     * DevFlow chooses not to act on. GitHub only cares that the status was 2xx; a
     * 4xx makes it retry, and retrying a {@code ping} forever is noise. The one
     * exception is a bad signature, which answers 401: that is not a delivery to
     * retry, it is a request that had no business being made.
     */
    @PostMapping("/github")
    @Operation(
            summary = "GitHub webhook receiver",
            description = "Authenticated by the X-Hub-Signature-256 HMAC, not by a token. Returns 202 without waiting for the analysis."
    )
    public ResponseEntity<Map<String, Object>> receive(
            @RequestBody(required = false) byte[] payload,
            @Parameter(description = "X-GitHub-Event") @RequestHeader(value = "X-GitHub-Event", required = false) String eventType,
            @Parameter(description = "X-GitHub-Delivery") @RequestHeader(value = "X-GitHub-Delivery", required = false) String deliveryId,
            @Parameter(description = "X-Hub-Signature-256") @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature
    ) {
        if (payload == null || payload.length == 0) {
            throw ApiException.badRequest("Webhook payload is empty");
        }

        WebhookEvent event = webhookService.receive(payload, eventType, deliveryId, signature);

        if (event.getStatus() == WebhookEventStatus.REJECTED) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                    "accepted", false,
                    "reason", "signature verification failed"
            ));
        }

        return ResponseEntity.accepted().body(Map.of(
                "accepted", true,
                "deliveryId", event.getDeliveryId(),
                "status", event.getStatus().name(),
                "reason", event.getErrorMessage() == null ? "queued for analysis" : event.getErrorMessage()
        ));
    }

    /**
     * The delivery log.
     *
     * <p>Not under {@code /github}, so it is covered by the authenticated rules rather
     * than by the public one - the stored payloads contain repository content and the
     * rejected rows are a security signal.
     */
    @GetMapping("/deliveries")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "List webhook deliveries", description = "Newest first. Optionally filtered by processing status.")
    public ResponseEntity<PageResponse<WebhookEventResponse>> deliveries(
            @RequestParam(required = false) WebhookEventStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, 100));
        return ResponseEntity.ok(webhookService.list(status, pageable));
    }

    /** Queue depth and which implementation is live. Used by the settings screen. */
    @GetMapping("/queue")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Report the analysis queue's state")
    public ResponseEntity<Map<String, Object>> queue() {
        return ResponseEntity.ok(Map.of(
                "implementation", jobQueue.describe(),
                "pending", jobQueue.pending(),
                "analysisPipelineInstalled", jobProcessor.hasAnalysisPipeline()
        ));
    }
}
