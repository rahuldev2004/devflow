package com.devflow.service;

import com.devflow.entity.*;
import com.devflow.exception.ApiException;
import com.devflow.integration.github.GitHubClient;
import com.devflow.integration.github.dto.GitHubFileDto;
import com.devflow.integration.github.dto.GitHubPullRequestDto;
import com.devflow.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Imports pull requests and their changed files from GitHub (blueprint
 * section 16).
 *
 * <p>Everything is an upsert keyed on the natural identifiers - {@code (repository,
 * number)} for a PR and {@code (pullRequest, filePath)} for a file. GitHub
 * re-delivers the same pull request on every push, edit, review and label change,
 * so insert-only would produce duplicates within minutes of connecting.
 *
 * <p>The important subtlety is force-pushes. A rewritten branch can drop files
 * that were previously part of the diff, and those rows have to go, or the
 * analyser will keep reporting problems in code the PR no longer touches. Because
 * findings hold a nullable foreign key to {@code pull_request_files}, the stale
 * rows cannot simply be deleted - see {@link #deleteStaleFiles}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PullRequestSyncService {

    /**
     * GitHub's list endpoint returns at most 100 per page and DevFlow does not
     * paginate it: an initial import is meant to seed recent activity, not to
     * reconstruct years of history. Later PRs arrive by webhook.
     */
    private static final int MAX_PULL_REQUESTS_PER_SYNC = 100;

    /**
     * Files larger than this are stored but not analysed. A 400 KB single file is
     * either generated or vendored, and running 35 rules over it produces hundreds
     * of findings that bury the real ones.
     */
    private static final int MAX_ANALYSABLE_CHARS = 200_000;

    private final PullRequestRepository pullRequestRepository;
    private final PullRequestFileRepository fileRepository;
    private final RepositoryRepository repositoryRepository;
    private final UserRepository userRepository;
    private final ReviewFindingRepository reviewFindingRepository;
    private final SecurityFindingRepository securityFindingRepository;
    private final GitHubClient gitHubClient;

    /**
     * Imports every pull request GitHub reports for the repository.
     *
     * @return how many pull requests were created or updated
     */
    @Transactional
    public int syncRepository(Repository repository, String accessToken) {
        List<GitHubPullRequestDto> summaries =
                gitHubClient.listPullRequests(repository.getFullName(), "all", accessToken);

        if (summaries.size() > MAX_PULL_REQUESTS_PER_SYNC) {
            log.info("{} reported {} pull requests; importing the first {}",
                    repository.getFullName(), summaries.size(), MAX_PULL_REQUESTS_PER_SYNC);
            summaries = summaries.subList(0, MAX_PULL_REQUESTS_PER_SYNC);
        }

        int synced = 0;
        for (GitHubPullRequestDto summary : summaries) {
            try {
                syncOne(repository, summary.getNumber(), accessToken);
                synced++;
            } catch (RuntimeException e) {
                // One unreadable PR - deleted branch, permissions change mid-import -
                // must not abandon the other ninety-nine.
                log.warn("Skipped {}#{} during sync: {}",
                        repository.getFullName(), summary.getNumber(), e.getMessage());
            }
        }

        refreshRepositoryCounters(repository);
        log.info("Synced {}/{} pull requests for {}", synced, summaries.size(), repository.getFullName());
        return synced;
    }

    /**
     * Imports or refreshes a single pull request, including its changed files.
     * This is what the webhook worker calls for each delivery.
     */
    @Transactional
    public PullRequest syncPullRequest(Repository repository, int number, String accessToken) {
        PullRequest pullRequest = syncOne(repository, number, accessToken);
        refreshRepositoryCounters(repository);
        return pullRequest;
    }

    /**
     * The same sync, starting from an id rather than an entity.
     *
     * <p>This is the overload queue workers use. They have no transaction of their
     * own and no persistence context, so anything they loaded earlier arrives here
     * detached, with lazy {@code organization} and {@code connectedBy} proxies that
     * cannot be touched. Re-reading the row inside this transaction removes the
     * question entirely - and it is also the fresher value, since the job may have
     * been sitting in the queue for minutes.
     */
    @Transactional
    public PullRequest syncPullRequest(UUID repositoryId, int number, String accessToken) {
        Repository repository = repositoryRepository.findById(repositoryId)
                .orElseThrow(() -> ApiException.notFound("Repository no longer exists"));
        // Direct call, not through the proxy - already inside this transaction.
        return syncPullRequest(repository, number, accessToken);
    }

    /** Looks a repository up by the {@code owner/name} a webhook payload carries. */
    @Transactional(readOnly = true)
    public Repository requireRepositoryByFullName(String fullName) {
        return repositoryRepository.findByFullName(fullName)
                .orElseThrow(() -> ApiException.notFound("Repository " + fullName + " is not connected"));
    }

    // --- Internals -----------------------------------------------------------

    private PullRequest syncOne(Repository repository, int number, String accessToken) {
        // Always the single-PR endpoint, never the list payload: additions,
        // deletions, changed_files and commits are only populated here, and those
        // four numbers drive the risk score. RestGitHubClient's ETag cache makes
        // the repeat call cheap on subsequent syncs.
        GitHubPullRequestDto remote =
                gitHubClient.getPullRequest(repository.getFullName(), number, accessToken);

        PullRequest pullRequest = pullRequestRepository
                .findByRepositoryIdAndNumber(repository.getId(), number)
                .orElseGet(() -> PullRequest.builder()
                        .repository(repository)
                        .number(number)
                        .build());

        applyRemote(pullRequest, remote);
        pullRequestRepository.save(pullRequest);

        syncFiles(pullRequest, repository, number, accessToken);
        return pullRequest;
    }

    private void applyRemote(PullRequest pullRequest, GitHubPullRequestDto remote) {
        pullRequest.setGithubId(remote.getId() != null ? String.valueOf(remote.getId()) : null);
        pullRequest.setTitle(truncate(remote.getTitle(), 500));
        pullRequest.setDescription(remote.getBody());
        pullRequest.setState(remote.toState());
        pullRequest.setHtmlUrl(remote.getHtmlUrl());

        pullRequest.setAuthorLogin(remote.authorLogin());
        pullRequest.setAuthorAvatarUrl(remote.authorAvatarUrl());
        pullRequest.setAuthor(resolveAuthor(remote));

        pullRequest.setHeadBranch(StringUtils.hasText(remote.headBranch()) ? remote.headBranch() : "unknown");
        pullRequest.setBaseBranch(remote.baseBranch());
        pullRequest.setHeadSha(remote.headSha());

        pullRequest.setAdditions(remote.getAdditions());
        pullRequest.setDeletions(remote.getDeletions());
        pullRequest.setChangedFilesCount(remote.getChangedFiles());
        pullRequest.setCommitsCount(remote.getCommits());

        if (remote.getCreatedAt() != null) {
            pullRequest.setOpenedAt(remote.getCreatedAt());
        }
        pullRequest.setMergedAt(remote.getMergedAt());
        pullRequest.setClosedAt(remote.getClosedAt());
    }

    /**
     * Links the PR to a DevFlow account when one matches the GitHub login.
     *
     * <p>Matching on the login rather than the email is deliberate: GitHub hides
     * the email of most users, and the login is stable across renames of the
     * display name.
     */
    private User resolveAuthor(GitHubPullRequestDto remote) {
        if (remote.getUser() == null) {
            return null;
        }
        String login = remote.getUser().getLogin();
        if (!StringUtils.hasText(login)) {
            return null;
        }
        return userRepository.findByGithubUsername(login).orElse(null);
    }

    private void syncFiles(PullRequest pullRequest, Repository repository, int number, String accessToken) {
        List<GitHubFileDto> remoteFiles =
                gitHubClient.listPullRequestFiles(repository.getFullName(), number, accessToken);

        Map<String, PullRequestFile> existing = fileRepository.findByPullRequestId(pullRequest.getId()).stream()
                // A PR cannot legitimately contain the same path twice; if GitHub
                // ever says otherwise, the first row wins rather than throwing.
                .collect(Collectors.toMap(PullRequestFile::getFilePath, Function.identity(), (a, b) -> a));

        Set<String> seen = new HashSet<>();
        List<PullRequestFile> toSave = new ArrayList<>();

        for (GitHubFileDto remote : remoteFiles) {
            String path = remote.getFilename();
            if (!StringUtils.hasText(path) || !seen.add(path)) {
                continue;
            }
            PullRequestFile file = existing.get(path);
            if (file == null) {
                file = PullRequestFile.builder()
                        .pullRequest(pullRequest)
                        .filePath(path)
                        .build();
            }
            applyRemoteFile(file, remote);
            toSave.add(file);
        }

        fileRepository.saveAll(toSave);

        List<PullRequestFile> stale = existing.values().stream()
                .filter(file -> !seen.contains(file.getFilePath()))
                .toList();
        deleteStaleFiles(stale);

        // GitHub's changed_files is authoritative, but it is capped at 3000 while
        // the files endpoint returns at most 300. When they disagree, what DevFlow
        // actually holds is the honest number to show.
        if (pullRequest.getChangedFilesCount() == 0) {
            pullRequest.setChangedFilesCount(toSave.size());
        }
    }

    private void applyRemoteFile(PullRequestFile file, GitHubFileDto remote) {
        FileChangeType changeType = FileChangeType.fromGitHub(remote.getStatus());
        Language language = Language.fromPath(remote.getFilename());
        String content = remote.getContent();

        file.setChangeType(changeType);
        file.setPreviousFilePath(remote.getPreviousFilename());
        file.setLanguage(language);
        file.setAdditions(remote.getAdditions());
        file.setDeletions(remote.getDeletions());
        file.setPatch(remote.getPatch());
        file.setContent(content);
        file.setSha(truncate(remote.getSha(), 40));
        file.setLinesOfCode(countLines(content));

        // Set at sync time rather than by the analyser: this is the flag
        // findByPullRequestIdAndAnalyzedTrue selects on, so it has to mean "worth
        // analysing" before the first analysis has ever run.
        file.setAnalyzed(changeType.isAnalysable()
                && language.isAnalysable()
                && content != null
                && content.length() <= MAX_ANALYSABLE_CHARS);
    }

    /**
     * Removes files a force-push dropped from the diff.
     *
     * <p>{@code review_findings} and {@code security_findings} both hold a nullable
     * {@code pull_request_file_id}, so the delete would be refused while those
     * rows point at it. The findings are historical records worth keeping, so the
     * link is cleared rather than the finding deleted - the file path is stored on
     * the finding itself, which is what the UI displays anyway.
     */
    private void deleteStaleFiles(List<PullRequestFile> stale) {
        if (stale.isEmpty()) {
            return;
        }
        List<UUID> ids = stale.stream().map(PullRequestFile::getId).toList();

        List<ReviewFinding> reviewFindings = reviewFindingRepository.findByPullRequestFileIdIn(ids);
        reviewFindings.forEach(finding -> finding.setPullRequestFile(null));
        reviewFindingRepository.saveAll(reviewFindings);

        List<SecurityFinding> securityFindings = securityFindingRepository.findByPullRequestFileIdIn(ids);
        securityFindings.forEach(finding -> finding.setPullRequestFile(null));
        securityFindingRepository.saveAll(securityFindings);

        fileRepository.deleteAll(stale);
        log.debug("Dropped {} file(s) no longer in the diff", stale.size());
    }

    /**
     * Recomputes the cached PR counters on the repository row.
     *
     * <p>These are denormalised so the dashboard can list every repository without
     * a per-row count query; the price is having to refresh them here.
     */
    private void refreshRepositoryCounters(Repository repository) {
        long total = pullRequestRepository.countByRepositoryId(repository.getId());
        long open = pullRequestRepository.countByRepositoryIdAndState(repository.getId(), PullRequestState.OPEN)
                + pullRequestRepository.countByRepositoryIdAndState(repository.getId(), PullRequestState.DRAFT);

        repository.setTotalPullRequests((int) total);
        repository.setOpenPullRequests((int) open);
        repository.setLastSyncedAt(Instant.now());
        repositoryRepository.save(repository);
    }

    private static int countLines(String content) {
        if (content == null || content.isEmpty()) {
            return 0;
        }
        int lines = 1;
        for (int i = 0; i < content.length(); i++) {
            if (content.charAt(i) == '\n') {
                lines++;
            }
        }
        // A trailing newline terminates the last line, it does not start a new one.
        return content.charAt(content.length() - 1) == '\n' ? lines - 1 : lines;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
