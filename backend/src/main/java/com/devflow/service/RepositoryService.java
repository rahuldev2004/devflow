package com.devflow.service;

import com.devflow.config.GitHubProperties;
import com.devflow.dto.ConnectRepositoryRequest;
import com.devflow.dto.ConnectableRepositoryResponse;
import com.devflow.dto.RepositoryMemberResponse;
import com.devflow.dto.RepositoryResponse;
import com.devflow.dto.SyncResultResponse;
import com.devflow.dto.UpdateRepositorySettingsRequest;
import com.devflow.entity.*;
import com.devflow.exception.ApiException;
import com.devflow.integration.github.GitHubClient;
import com.devflow.integration.github.dto.GitHubRepositoryDto;
import com.devflow.repository.OrganizationRepository;
import com.devflow.repository.RepositoryMemberRepository;
import com.devflow.repository.RepositoryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Connecting, listing and disconnecting repositories (blueprint section 16).
 *
 * <p>Two access rules run through everything here:
 *
 * <ul>
 *   <li>A repository is only visible to its members, or to an organisation ADMIN.
 *       An unauthorised read answers 404 rather than 403 - a 403 would confirm
 *       that {@code acme/secret-project} exists.</li>
 *   <li>Changing settings, syncing or disconnecting additionally needs write
 *       access: organisation ADMIN, or repository OWNER/MAINTAINER.</li>
 * </ul>
 *
 * <p>Disconnecting is a soft delete. Wiping the row would take every analysis,
 * finding and metric with it, and reconnecting the same repository next week
 * should not lose its history.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RepositoryService {

    private final RepositoryRepository repositoryRepository;
    private final RepositoryMemberRepository memberRepository;
    private final OrganizationRepository organizationRepository;
    private final GitHubClient gitHubClient;
    private final GitHubProperties gitHubProperties;
    private final CurrentUserService currentUserService;
    private final PullRequestSyncService pullRequestSyncService;

    // --- Reads ---------------------------------------------------------------

    /** Repositories the caller may see, newest activity first. */
    @Transactional(readOnly = true)
    public List<RepositoryResponse> listVisible() {
        return visibleRepositories().stream().map(RepositoryResponse::fromEntity).toList();
    }

    /**
     * The repositories the caller may see, as entities.
     *
     * <p>Package-private, and returning entities rather than DTOs on purpose:
     * {@code PullRequestService} needs both their ids (to scope its query) and the
     * entities themselves (so that mapping a page of pull requests resolves
     * {@code pr.getRepository()} from the persistence context instead of issuing a
     * query per row). Must be called from inside a transaction.
     */
    List<Repository> visibleRepositories() {
        User user = currentUserService.require();

        return user.getRole() == Role.ADMIN && user.getOrganization() != null
                // An ADMIN administers the organisation, so membership rows would
                // only get in the way of the one screen they need most.
                ? repositoryRepository.findByOrganizationIdAndActiveTrue(user.getOrganization().getId())
                : repositoryRepository.findAllVisibleTo(user.getId());
    }

    @Transactional(readOnly = true)
    public RepositoryResponse get(UUID repositoryId) {
        return RepositoryResponse.fromEntity(requireReadAccess(repositoryId));
    }

    @Transactional(readOnly = true)
    public List<RepositoryMemberResponse> listMembers(UUID repositoryId) {
        requireReadAccess(repositoryId);
        return memberRepository.findByRepositoryIdWithUser(repositoryId).stream()
                .map(RepositoryMemberResponse::fromEntity)
                .toList();
    }

    /**
     * GitHub repositories the caller could still connect.
     *
     * <p>Already-connected ones are filtered out rather than hidden in the UI, so
     * the list is short enough to be useful. Archived repositories are dropped
     * too: nothing new will ever be pushed to them.
     */
    @Transactional(readOnly = true)
    public List<ConnectableRepositoryResponse> listConnectable() {
        User user = currentUserService.require();
        String token = currentUserService.githubTokenOrNull();

        List<GitHubRepositoryDto> candidates = gitHubClient.listUserRepositories(token);

        Set<String> connected = new HashSet<>();
        if (user.getOrganization() != null) {
            repositoryRepository.findByOrganizationIdAndActiveTrue(user.getOrganization().getId())
                    .forEach(repository -> connected.add(repository.getFullName()));
        }

        return candidates.stream()
                .filter(candidate -> !candidate.isArchived())
                .filter(candidate -> !connected.contains(candidate.getFullName()))
                .map(ConnectableRepositoryResponse::fromGitHub)
                .toList();
    }

    // --- Connect / disconnect ------------------------------------------------

    /**
     * Connects a GitHub repository: imports its metadata, makes the caller its
     * owner, and - unless asked not to - registers a webhook and imports open PRs.
     *
     * <p>A previously disconnected repository is revived instead of duplicated:
     * {@code full_name} is unique, so a second insert would fail, and re-using the
     * row keeps the old analyses attached.
     */
    @Transactional
    public RepositoryResponse connect(ConnectRepositoryRequest request) {
        User user = currentUserService.require();
        String token = currentUserService.githubTokenOrNull();
        String fullName = request.getFullName().trim();

        Repository existing = repositoryRepository.findByFullName(fullName).orElse(null);
        if (existing != null && existing.isActive()) {
            throw ApiException.conflict("This repository is already connected");
        }

        GitHubRepositoryDto remote = gitHubClient.getRepository(fullName, token);
        Repository repository = existing != null
                ? applyRemoteMetadata(existing, remote)
                : newRepository(remote, user);

        repository.setActive(true);
        repositoryRepository.save(repository);

        // The connector always ends up an owner, including on a reconnect where a
        // different person may have set it up originally.
        upsertMembership(repository, user, MemberRole.OWNER);

        if (request.isCreateWebhook()) {
            tryRegisterWebhook(repository, token);
        }
        if (request.isSyncPullRequests()) {
            // Failures here must not undo the connection - the repository is
            // connected either way, and a sync can be retried from the UI.
            try {
                pullRequestSyncService.syncRepository(repository, token);
            } catch (RuntimeException e) {
                log.warn("Initial pull request sync failed for {}: {}", fullName, e.getMessage());
            }
        }

        log.info("Connected repository {} for user {}", fullName, user.getEmail());
        return RepositoryResponse.fromEntity(repository);
    }

    /** Soft-disconnects the repository and removes its webhook from GitHub. */
    @Transactional
    public void disconnect(UUID repositoryId) {
        Repository repository = requireWriteAccess(repositoryId);

        if (repository.getWebhookId() != null) {
            tryRemoveWebhook(repository, currentUserService.githubTokenOrNull());
        }

        repository.setActive(false);
        repository.setAnalysisEnabled(false);
        repositoryRepository.save(repository);

        log.info("Disconnected repository {}", repository.getFullName());
    }

    /** Applies whichever settings the request actually carries. */
    @Transactional
    public RepositoryResponse updateSettings(UUID repositoryId, UpdateRepositorySettingsRequest request) {
        Repository repository = requireWriteAccess(repositoryId);
        if (request.getAnalysisEnabled() != null) {
            repository.setAnalysisEnabled(request.getAnalysisEnabled());
        }
        repositoryRepository.save(repository);
        return RepositoryResponse.fromEntity(repository);
    }

    // --- Webhook management --------------------------------------------------

    /**
     * Registers the webhook for an already-connected repository, e.g. after the
     * user has granted the {@code admin:repo_hook} scope that connecting lacked.
     */
    @Transactional
    public RepositoryResponse registerWebhook(UUID repositoryId) {
        Repository repository = requireWriteAccess(repositoryId);
        if (repository.getWebhookId() != null) {
            throw ApiException.conflict("A webhook is already registered for this repository");
        }
        String webhookId = gitHubClient.createWebhook(
                repository.getFullName(),
                gitHubProperties.getWebhookCallbackUrl(),
                gitHubProperties.getWebhookSecret(),
                currentUserService.githubTokenOrNull()
        );
        repository.setWebhookId(webhookId);
        repositoryRepository.save(repository);
        return RepositoryResponse.fromEntity(repository);
    }

    @Transactional
    public RepositoryResponse removeWebhook(UUID repositoryId) {
        Repository repository = requireWriteAccess(repositoryId);
        if (repository.getWebhookId() == null) {
            throw ApiException.badRequest("No webhook is registered for this repository");
        }
        tryRemoveWebhook(repository, currentUserService.githubTokenOrNull());
        repositoryRepository.save(repository);
        return RepositoryResponse.fromEntity(repository);
    }

    // --- Sync ----------------------------------------------------------------

    /** Re-imports pull requests from GitHub. */
    @Transactional
    public SyncResultResponse sync(UUID repositoryId) {
        Repository repository = requireWriteAccess(repositoryId);
        int synced = pullRequestSyncService.syncRepository(repository, currentUserService.githubTokenOrNull());
        return SyncResultResponse.of(repository.getFullName(), synced);
    }

    // --- Access control ------------------------------------------------------

    /**
     * Loads a repository the caller is allowed to read.
     *
     * <p>Package-private so {@code PullRequestService} can reuse exactly the same
     * rule instead of writing a second, subtly different one. Must be called from
     * inside a transaction - it touches the lazy {@code organization}.
     */
    Repository requireReadAccess(UUID repositoryId) {
        Repository repository = repositoryRepository.findById(repositoryId)
                .orElseThrow(() -> ApiException.notFound("Repository not found"));
        User user = currentUserService.require();

        if (!repository.isActive() && user.getRole() != Role.ADMIN) {
            throw ApiException.notFound("Repository not found");
        }
        if (!canRead(repository, user)) {
            // Deliberately 404, not 403: see the class javadoc.
            throw ApiException.notFound("Repository not found");
        }
        return repository;
    }

    /** As {@link #requireReadAccess}, plus maintainer rights. Transaction required. */
    Repository requireWriteAccess(UUID repositoryId) {
        Repository repository = repositoryRepository.findById(repositoryId)
                .orElseThrow(() -> ApiException.notFound("Repository not found"));
        User user = currentUserService.require();

        if (!canRead(repository, user)) {
            throw ApiException.notFound("Repository not found");
        }
        if (user.getRole() != Role.ADMIN && !hasWriteMembership(repository, user)) {
            throw ApiException.forbidden("You need maintainer access on this repository");
        }
        return repository;
    }

    private boolean canRead(Repository repository, User user) {
        if (user.getRole() == Role.ADMIN && sameOrganization(repository, user)) {
            return true;
        }
        return memberRepository.existsByRepositoryIdAndUserId(repository.getId(), user.getId());
    }

    private boolean hasWriteMembership(Repository repository, User user) {
        return memberRepository.findByRepositoryIdAndUserId(repository.getId(), user.getId())
                .map(member -> member.getRole().canWrite())
                .orElse(false);
    }

    private boolean sameOrganization(Repository repository, User user) {
        return repository.getOrganization() != null
                && user.getOrganization() != null
                && repository.getOrganization().getId().equals(user.getOrganization().getId());
    }

    // --- Helpers -------------------------------------------------------------

    private Repository newRepository(GitHubRepositoryDto remote, User user) {
        Repository repository = Repository.builder()
                .organization(resolveOrganization(user))
                .connectedBy(user)
                .build();
        return applyRemoteMetadata(repository, remote);
    }

    /**
     * Copies the fields DevFlow mirrors from GitHub. Scores, counters and webhook
     * id are left alone - they are DevFlow's own state, not GitHub's.
     */
    private Repository applyRemoteMetadata(Repository repository, GitHubRepositoryDto remote) {
        String fullName = remote.getFullName();
        repository.setFullName(fullName);
        repository.setName(StringUtils.hasText(remote.getName()) ? remote.getName() : shortName(fullName));
        repository.setOwner(remote.getOwner() != null ? remote.getOwner().getLogin() : ownerOf(fullName));
        repository.setDescription(remote.getDescription());
        repository.setGithubId(remote.getId() != null ? String.valueOf(remote.getId()) : null);
        repository.setHtmlUrl(remote.getHtmlUrl());
        repository.setCloneUrl(remote.getCloneUrl());
        repository.setPrimaryLanguage(Language.fromGitHubName(remote.getLanguage()));
        repository.setVisibility(RepositoryVisibility.fromGitHub(remote.isPrivateRepo()));
        repository.setStarsCount(remote.getStargazersCount());
        repository.setForksCount(remote.getForksCount());
        repository.setOpenIssuesCount(remote.getOpenIssuesCount());
        if (StringUtils.hasText(remote.getDefaultBranch())) {
            repository.setDefaultBranch(remote.getDefaultBranch());
        }
        return repository;
    }

    private void upsertMembership(Repository repository, User user, MemberRole role) {
        memberRepository.findByRepositoryIdAndUserId(repository.getId(), user.getId())
                .ifPresentOrElse(
                        member -> {
                            member.setRole(role);
                            memberRepository.save(member);
                        },
                        () -> memberRepository.save(RepositoryMember.builder()
                                .repository(repository)
                                .user(user)
                                .role(role)
                                .build())
                );
    }

    /**
     * Every repository needs an organisation, because the analytics queries scope
     * by it. A user who signed up with email and password has none yet, so one is
     * created the first time they connect something - otherwise their dashboard
     * would silently aggregate over nothing.
     */
    private Organization resolveOrganization(User user) {
        if (user.getOrganization() != null) {
            return user.getOrganization();
        }
        Organization organization = organizationRepository.save(
                Organization.builder().name(user.getName() + "'s workspace").build());
        user.setOrganization(organization);
        log.info("Created workspace organisation for {}", user.getEmail());
        return organization;
    }

    /**
     * Webhook registration is best-effort during connect. Missing the
     * {@code admin:repo_hook} scope is a normal state - the user can grant it and
     * call {@code POST /{id}/webhook} later - and it should not block the import.
     */
    private void tryRegisterWebhook(Repository repository, String token) {
        try {
            String webhookId = gitHubClient.createWebhook(
                    repository.getFullName(),
                    gitHubProperties.getWebhookCallbackUrl(),
                    gitHubProperties.getWebhookSecret(),
                    token
            );
            repository.setWebhookId(webhookId);
        } catch (RuntimeException e) {
            log.warn("Could not register a webhook on {}: {}", repository.getFullName(), e.getMessage());
        }
    }

    /**
     * Clears the local webhook id even when the remote delete fails. A webhook
     * DevFlow can no longer reach is worse than a stale one on GitHub: the local
     * id would keep claiming live updates are wired up when they are not.
     */
    private void tryRemoveWebhook(Repository repository, String token) {
        try {
            gitHubClient.deleteWebhook(repository.getFullName(), repository.getWebhookId(), token);
        } catch (RuntimeException e) {
            log.warn("Could not delete webhook {} on {}: {}",
                    repository.getWebhookId(), repository.getFullName(), e.getMessage());
        }
        repository.setWebhookId(null);
    }

    private static String ownerOf(String fullName) {
        int slash = fullName.indexOf('/');
        return slash > 0 ? fullName.substring(0, slash) : fullName;
    }

    private static String shortName(String fullName) {
        int slash = fullName.indexOf('/');
        return slash >= 0 ? fullName.substring(slash + 1) : fullName;
    }
}
