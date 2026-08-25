package com.devflow.service;

import com.devflow.config.JobProperties;
import com.devflow.dto.PageResponse;
import com.devflow.dto.WebhookEventResponse;
import com.devflow.entity.Repository;
import com.devflow.entity.ReviewTrigger;
import com.devflow.entity.WebhookEvent;
import com.devflow.entity.WebhookEventStatus;
import com.devflow.jobs.AnalysisJob;
import com.devflow.jobs.AnalysisJobQueue;
import com.devflow.repository.RepositoryRepository;
import com.devflow.repository.WebhookEventRepository;
import com.devflow.security.WebhookSignatureVerifier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Receives GitHub webhook deliveries (blueprint section 7).
 *
 * <p>The order of operations is the whole design:
 *
 * <ol>
 *   <li><b>Verify the signature</b> over the raw bytes. A failure is recorded, not
 *       discarded - a run of rejected deliveries is worth being able to see.</li>
 *   <li><b>Store the delivery</b> before any work starts. This is what makes a failed
 *       analysis replayable and a crashed worker recoverable; a queue alone loses
 *       both.</li>
 *   <li><b>Queue, then return.</b> GitHub abandons a delivery after ten seconds and an
 *       analysis takes far longer, so the response cannot wait for the work.</li>
 * </ol>
 *
 * <p>Idempotency comes from the unique index on {@code delivery_id}. GitHub retries a
 * delivery it did not get a 2xx for, and re-delivers on every push, edit, review and
 * label change; without that constraint the same commit would be analysed several
 * times over.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WebhookService {

    /**
     * Events that lead to an analysis. Everything else - {@code ping}, stars, forks,
     * issue comments - is stored and marked {@code IGNORED}, which is more useful than
     * a 400: the delivery log then shows what GitHub is actually sending.
     */
    private static final Set<String> ANALYSED_EVENTS = Set.of("pull_request", "pull_request_review", "push");

    /**
     * Pull-request actions worth re-analysing. {@code synchronize} is the important
     * one - it means new commits were pushed to the branch. Deliberately excluded:
     * {@code labeled}, {@code assigned}, {@code review_requested} and friends, none of
     * which change a single line of code.
     */
    private static final Set<String> ANALYSED_ACTIONS = Set.of("opened", "reopened", "synchronize", "ready_for_review");

    private final WebhookEventRepository eventRepository;
    private final RepositoryRepository repositoryRepository;
    private final WebhookSignatureVerifier signatureVerifier;
    private final AnalysisJobQueue jobQueue;
    private final ObjectMapper objectMapper;
    private final JobProperties jobProperties;

    /**
     * Handles one delivery end to end.
     *
     * @return the stored delivery, whatever its outcome. The caller answers 202 for
     *         all of them except a bad signature - see {@code WebhookController} for
     *         why a rejected signature is the one case that gets an error status.
     */
    @Transactional
    public WebhookEvent receive(byte[] payload, String eventType, String deliveryId, String signature) {
        boolean signatureValid = signatureVerifier.isValid(payload, signature);

        // A delivery with no id cannot be de-duplicated, so it gets a synthetic one.
        // This only happens for hand-made requests; GitHub always sends the header.
        String id = (deliveryId == null || deliveryId.isBlank())
                ? "local-" + UUID.randomUUID()
                : deliveryId;

        Optional<WebhookEvent> existing = eventRepository.findByDeliveryId(id);
        if (existing.isPresent()) {
            log.info("Ignoring duplicate delivery {} ({})", id, eventType);
            return existing.get();
        }

        JsonNode body = parse(payload);
        String action = text(body, "action");
        String repositoryFullName = body.path("repository").path("full_name").asText(null);
        Integer pullRequestNumber = pullRequestNumber(body, eventType);

        WebhookEvent event = WebhookEvent.builder()
                .deliveryId(id)
                .eventType(eventType == null ? "unknown" : eventType)
                .action(action)
                .repositoryFullName(repositoryFullName)
                .repository(resolveRepository(repositoryFullName).orElse(null))
                .pullRequestNumber(pullRequestNumber)
                .signatureValid(signatureValid)
                .status(WebhookEventStatus.RECEIVED)
                .payload(new String(payload, StandardCharsets.UTF_8))
                .build();

        if (!signatureValid) {
            event.setStatus(WebhookEventStatus.REJECTED);
            event.setErrorMessage("X-Hub-Signature-256 did not verify");
            return save(event);
        }

        String skipReason = reasonToSkip(event);
        if (skipReason != null) {
            event.setStatus(WebhookEventStatus.IGNORED);
            event.setErrorMessage(skipReason);
            log.debug("Delivery {} ignored: {}", id, skipReason);
            return save(event);
        }

        WebhookEvent stored = save(event);
        jobQueue.enqueue(AnalysisJob.forWebhook(
                stored.getId(), stored.getRepositoryFullName(), stored.getPullRequestNumber()));
        log.info("Accepted delivery {}: {} {} on {}#{}",
                id, eventType, action, repositoryFullName, pullRequestNumber);
        return stored;
    }

    /**
     * Re-queues deliveries that were accepted but never finished.
     *
     * <p>Runs once the application is up. Anything left in {@code RECEIVED} or
     * {@code PROCESSING} was either sitting in an in-memory queue when the process
     * stopped, or in a worker's hands when it was killed. Both are invisible without
     * this sweep - the row would simply sit there forever looking like it was about to
     * be handled.
     *
     * <p>Bounded by {@code max-attempts} so a delivery that fails deterministically is
     * not re-queued on every single restart.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional(readOnly = true)
    public void requeueUnfinishedDeliveries() {
        List<WebhookEvent> stuck = new ArrayList<>(eventRepository
                .findByStatusAndAttemptsLessThan(WebhookEventStatus.RECEIVED, jobProperties.getMaxAttempts()));
        stuck.addAll(eventRepository
                .findByStatusAndAttemptsLessThan(WebhookEventStatus.PROCESSING, jobProperties.getMaxAttempts()));

        int requeued = 0;
        for (WebhookEvent event : stuck) {
            if (event.getRepositoryFullName() == null || event.getPullRequestNumber() == null) {
                continue;
            }
            jobQueue.enqueue(new AnalysisJob(
                    event.getId(),
                    event.getRepositoryFullName(),
                    event.getPullRequestNumber(),
                    ReviewTrigger.WEBHOOK,
                    event.getAttempts() + 1
            ));
            requeued++;
        }

        if (requeued > 0) {
            log.info("Re-queued {} unfinished webhook delivery/deliveries after startup", requeued);
        }
    }

    /** Delivery log for the settings screen. ADMIN-only at the controller. */
    @Transactional(readOnly = true)
    public PageResponse<WebhookEventResponse> list(WebhookEventStatus status, Pageable pageable) {
        Page<WebhookEvent> page = status == null
                ? eventRepository.findAllByOrderByReceivedAtDesc(pageable)
                : eventRepository.findByStatusOrderByReceivedAtDesc(status, pageable);
        return PageResponse.of(page, WebhookEventResponse::fromEntity);
    }

    // --- Internals -----------------------------------------------------------

    /**
     * Handles the race between two concurrent deliveries of the same id.
     *
     * <p>The check-then-insert above is not atomic: GitHub's retry can arrive while
     * the first copy is still in flight, both find nothing, and both insert. The
     * unique index catches it, and the loser reads the winner's row instead of
     * failing the request - GitHub would only retry again.
     */
    private WebhookEvent save(WebhookEvent event) {
        try {
            return eventRepository.save(event);
        } catch (DataIntegrityViolationException e) {
            log.info("Concurrent duplicate of delivery {}", event.getDeliveryId());
            return eventRepository.findByDeliveryId(event.getDeliveryId()).orElseThrow(() -> e);
        }
    }

    /**
     * Why this delivery leads to no analysis, or null if it does.
     *
     * <p>Ordered from cheapest to most specific so the delivery log's reason is the
     * most informative one available.
     */
    private String reasonToSkip(WebhookEvent event) {
        if (!ANALYSED_EVENTS.contains(event.getEventType())) {
            return "event type " + event.getEventType() + " does not trigger analysis";
        }
        if (event.getAction() != null && !ANALYSED_ACTIONS.contains(event.getAction())) {
            return "action " + event.getAction() + " does not change any code";
        }
        if (event.getRepositoryFullName() == null) {
            return "payload names no repository";
        }
        if (event.getRepository() == null) {
            return event.getRepositoryFullName() + " is not connected to DevFlow";
        }
        if (!event.getRepository().isAnalysisEnabled()) {
            return "analysis is switched off for " + event.getRepositoryFullName();
        }
        if (event.getPullRequestNumber() == null) {
            return "payload names no pull request";
        }
        return null;
    }

    /**
     * Finds the pull-request number, which sits in a different place per event type.
     *
     * <p>A {@code push} to a branch with an open PR carries no PR number at all, so
     * those deliveries are stored and ignored; the {@code synchronize} event that
     * accompanies the same push is the one that drives the re-analysis.
     */
    private Integer pullRequestNumber(JsonNode body, String eventType) {
        JsonNode direct = body.path("pull_request").path("number");
        if (direct.isInt()) {
            return direct.asInt();
        }
        JsonNode numbered = body.path("number");
        if (numbered.isInt()) {
            return numbered.asInt();
        }
        log.debug("No pull request number in a {} delivery", eventType);
        return null;
    }

    private Optional<Repository> resolveRepository(String fullName) {
        if (fullName == null) {
            return Optional.empty();
        }
        return repositoryRepository.findByFullName(fullName);
    }

    /**
     * A body that will not parse is still stored, as an empty object. The signature
     * may well have been valid, in which case something upstream is mangling requests
     * and the stored row is the evidence.
     */
    private JsonNode parse(byte[] payload) {
        try {
            return objectMapper.readTree(payload);
        } catch (Exception e) {
            log.warn("Webhook payload is not valid JSON: {}", e.getMessage());
            return objectMapper.createObjectNode();
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isTextual() ? value.asText() : null;
    }
}
