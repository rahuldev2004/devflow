package com.devflow.controller;

import com.devflow.audit.Audited;
import com.devflow.dto.SimulateWebhookRequest;
import com.devflow.entity.WebhookEvent;
import com.devflow.exception.ApiException;
import com.devflow.security.WebhookSignatureVerifier;
import com.devflow.service.WebhookService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

/**
 * Lets the whole webhook-to-analysis flow be demonstrated without GitHub.
 *
 * <p>Real deliveries need a publicly reachable URL, which on a laptop means an ngrok
 * tunnel and a registered OAuth app. That is a lot of setup to watch a queue work, so
 * this endpoint builds a payload in GitHub's shape, signs it with the configured
 * webhook secret, and feeds it through {@code WebhookService} - the same path a real
 * delivery takes.
 *
 * <p>It signs rather than bypasses on purpose. An endpoint that skipped verification
 * would be a way to have DevFlow analyse arbitrary repositories, and it would also
 * mean the signature check was never exercised until the first real delivery arrived
 * in production.
 *
 * <p>Requires DEVELOPER or ADMIN: it costs GitHub API calls and CPU, so a VIEWER
 * should not be able to trigger it.
 */
@Slf4j
@RestController
@RequestMapping("/api/demo")
@RequiredArgsConstructor
@Tag(name = "Demo", description = "Simulates GitHub deliveries so the async flow can be seen without a public URL")
public class DemoController {

    private final WebhookService webhookService;
    private final WebhookSignatureVerifier signatureVerifier;
    private final ObjectMapper objectMapper;

    @PostMapping("/simulate-webhook")
    @PreAuthorize("hasAnyRole('ADMIN', 'DEVELOPER')")
    @Audited(action = "WEBHOOK_SIMULATED", entityType = "WebhookEvent",
            description = "Fed a signed synthetic GitHub delivery through the webhook path")
    @Operation(
            summary = "Simulate a GitHub pull_request delivery",
            description = "Builds and signs a payload, then processes it through the real webhook path. Returns 202; watch the logs or GET /api/webhooks/deliveries for the result."
    )
    public ResponseEntity<Map<String, Object>> simulateWebhook(@Valid @RequestBody SimulateWebhookRequest request) {
        byte[] payload = buildPayload(request);
        String signature = signatureVerifier.sign(payload);
        String deliveryId = "demo-" + UUID.randomUUID();

        WebhookEvent event = webhookService.receive(payload, "pull_request", deliveryId, signature);
        log.info("Simulated delivery {} for {}#{} -> {}",
                deliveryId, request.getRepositoryFullName(), request.getPullRequestNumber(), event.getStatus());

        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of(
                "deliveryId", deliveryId,
                "status", event.getStatus().name(),
                "detail", event.getErrorMessage() == null ? "queued for analysis" : event.getErrorMessage()
        ));
    }

    /**
     * Builds the minimum a {@code pull_request} payload needs to be recognised:
     * {@code action}, {@code number}, {@code pull_request.number} and
     * {@code repository.full_name}. Everything else DevFlow needs about the pull
     * request is fetched from the GitHub client during the sync, so duplicating it
     * here would just be a second source of truth that could disagree.
     */
    private byte[] buildPayload(SimulateWebhookRequest request) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("action", request.getAction() == null ? "synchronize" : request.getAction());
        root.put("number", request.getPullRequestNumber());
        root.putObject("pull_request").put("number", request.getPullRequestNumber());
        root.putObject("repository").put("full_name", request.getRepositoryFullName());

        try {
            return objectMapper.writeValueAsBytes(root);
        } catch (Exception e) {
            // Serialising an ObjectNode we just built cannot realistically fail.
            throw ApiException.badRequest("Could not build the simulated payload: " + e.getMessage());
        }
    }
}
