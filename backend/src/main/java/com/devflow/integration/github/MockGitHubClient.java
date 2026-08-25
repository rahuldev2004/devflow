package com.devflow.integration.github;

import com.devflow.exception.ApiException;
import com.devflow.integration.github.dto.GitHubFileDto;
import com.devflow.integration.github.dto.GitHubPullRequestDto;
import com.devflow.integration.github.dto.GitHubRepositoryDto;
import com.devflow.integration.github.dto.GitHubUserDto;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * A GitHub client backed by bundled fixtures instead of the network - the default,
 * and the reason DevFlow runs with no API keys at all.
 *
 * <p>Three properties make this a useful demo rather than a stub:
 *
 * <ul>
 *   <li><b>The code is real.</b> {@code mock-data/code-samples/} holds actual
 *       source files with deliberately planted defects. The analyser runs on
 *       them for real, so every score and finding on the dashboard is computed,
 *       not authored.
 *   <li><b>Timestamps are relative.</b> Fixtures store {@code openedDaysAgo}
 *       rather than dates, resolved against startup time. A demo opened six
 *       months from now still shows activity "last week".
 *   <li><b>It is deterministic.</b> Diff sizes come from
 *       {@link String#hashCode()}, whose result is specified by the language, so
 *       the same PR shows the same numbers on every machine and every restart.
 * </ul>
 *
 * <p>Avatar URLs are deliberately left null. Pointing them at real
 * {@code avatars.githubusercontent.com} ids would render photographs of
 * uninvolved strangers; the frontend draws initials instead.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "devflow.integrations.github", havingValue = "mock", matchIfMissing = true)
public class MockGitHubClient implements GitHubClient {

    private static final String FIXTURE_ROOT = "mock-data/";
    private static final String SAMPLE_ROOT = FIXTURE_ROOT + "code-samples/";

    /** How many lines of a file the synthetic patch shows. */
    private static final int PATCH_WINDOW_LINES = 40;

    private final ObjectMapper objectMapper;

    /** Repositories, in fixture order. */
    private final List<GitHubRepositoryDto> repositories = new ArrayList<>();

    private final Map<String, GitHubRepositoryDto> repositoriesByFullName = new LinkedHashMap<>();

    private final Map<String, GitHubUserDto> authorsByLogin = new LinkedHashMap<>();

    /** Keyed by repository full name. */
    private final Map<String, List<GitHubPullRequestDto>> pullRequestsByRepo = new LinkedHashMap<>();

    /** Keyed by {@code owner/repo#number}. */
    private final Map<String, List<GitHubFileDto>> filesByPullRequest = new HashMap<>();

    /** Keyed by {@code owner/repo:path}. */
    private final Map<String, String> contentByRepoAndPath = new HashMap<>();

    /**
     * Webhooks "registered" during this run. Mutable because
     * {@code POST /api/repositories/{id}/webhook} has to behave like the real
     * thing: create returns an id, delete makes it go away.
     */
    private final Map<String, String> webhookIdByRepo = new ConcurrentHashMap<>();

    @PostConstruct
    void loadFixtures() {
        try {
            loadAuthors();
            Map<String, CodeSampleFixture> samples = loadCodeSamples();
            loadRepositories();
            loadPullRequests(samples);
        } catch (IOException e) {
            // Fixtures ship inside the jar. If they cannot be read, the demo is
            // broken in a way no runtime fallback can paper over.
            throw new IllegalStateException(
                    "Could not read the bundled GitHub fixtures from " + FIXTURE_ROOT, e);
        }

        log.info("Mock GitHub client ready: {} repositories, {} pull requests, {} code samples",
                repositories.size(),
                pullRequestsByRepo.values().stream().mapToInt(List::size).sum(),
                contentByRepoAndPath.size());
    }

    // --- GitHubClient --------------------------------------------------------

    @Override
    public List<GitHubRepositoryDto> listUserRepositories(String accessToken) {
        // The token is ignored on purpose: there is nothing to authenticate against.
        return List.copyOf(repositories);
    }

    @Override
    public GitHubRepositoryDto getRepository(String fullName, String accessToken) {
        GitHubRepositoryDto repository = repositoriesByFullName.get(fullName);
        if (repository == null) {
            throw ApiException.notFound(
                    "No repository '" + fullName + "' in the demo catalogue. "
                            + "Set devflow.integrations.github=rest to reach real GitHub.");
        }
        return repository;
    }

    @Override
    public List<GitHubPullRequestDto> listPullRequests(String fullName, String state, String accessToken) {
        List<GitHubPullRequestDto> all = pullRequestsByRepo.getOrDefault(fullName, List.of());
        String wanted = state == null ? "open" : state.toLowerCase();

        if ("all".equals(wanted)) {
            return List.copyOf(all);
        }
        // GitHub's filter only has open/closed, and a merged PR counts as closed.
        // Anything unrecognised falls back to open, which is GitHub's default.
        boolean wantClosed = "closed".equals(wanted);
        return all.stream()
                .filter(pr -> "closed".equalsIgnoreCase(pr.getState()) == wantClosed)
                .collect(Collectors.toList());
    }

    @Override
    public GitHubPullRequestDto getPullRequest(String fullName, int number, String accessToken) {
        return pullRequestsByRepo.getOrDefault(fullName, List.of()).stream()
                .filter(pr -> pr.getNumber() == number)
                .findFirst()
                .orElseThrow(() -> ApiException.notFound(
                        "No pull request " + fullName + "#" + number + " in the demo catalogue"));
    }

    @Override
    public List<GitHubFileDto> listPullRequestFiles(String fullName, int number, String accessToken) {
        return List.copyOf(filesByPullRequest.getOrDefault(key(fullName, number), List.of()));
    }

    @Override
    public String getFileContent(String fullName, String path, String ref, String accessToken) {
        // The demo has one version of each file, so the ref is irrelevant here.
        return contentByRepoAndPath.get(fullName + ":" + path);
    }

    @Override
    public String createWebhook(String fullName, String callbackUrl, String secret, String accessToken) {
        // Derived from the name so a reconnect returns the same id, the way
        // GitHub would if the hook already existed.
        String webhookId = String.valueOf(400_000_000L + Math.floorMod(fullName.hashCode(), 100_000_000));
        webhookIdByRepo.put(fullName, webhookId);
        log.info("Mock webhook registered for {} -> {} (id {})", fullName, callbackUrl, webhookId);
        return webhookId;
    }

    @Override
    public void deleteWebhook(String fullName, String webhookId, String accessToken) {
        webhookIdByRepo.remove(fullName);
        log.info("Mock webhook {} removed from {}", webhookId, fullName);
    }

    // --- Fixture loading -----------------------------------------------------

    private void loadAuthors() throws IOException {
        List<GitHubUserDto> authors = readJson("authors.json", new TypeReference<>() {
        });
        for (GitHubUserDto author : authors) {
            authorsByLogin.put(author.getLogin(), author);
        }
    }

    private Map<String, CodeSampleFixture> loadCodeSamples() throws IOException {
        List<CodeSampleFixture> samples = readJson("code-samples.json", new TypeReference<>() {
        });
        Map<String, CodeSampleFixture> byResource = new LinkedHashMap<>();
        for (CodeSampleFixture sample : samples) {
            sample.setContent(readText(SAMPLE_ROOT + sample.getResource()));
            byResource.put(sample.getResource(), sample);
        }
        return byResource;
    }

    private void loadRepositories() throws IOException {
        List<GitHubRepositoryDto> loaded = readJson("repositories.json", new TypeReference<>() {
        });
        Instant now = Instant.now();

        for (int i = 0; i < loaded.size(); i++) {
            GitHubRepositoryDto repository = loaded.get(i);
            // Staggered so the repository list has a believable "last updated" order.
            repository.setCreatedAt(now.minus(400L + i * 30L, ChronoUnit.DAYS));
            repository.setUpdatedAt(now.minus(i + 1L, ChronoUnit.DAYS));
            repository.setPushedAt(now.minus(i + 1L, ChronoUnit.DAYS));

            repositories.add(repository);
            repositoriesByFullName.put(repository.getFullName(), repository);
        }
    }

    private void loadPullRequests(Map<String, CodeSampleFixture> samples) throws IOException {
        Map<String, List<PullRequestFixture>> fixtures =
                readJson("pull-requests.json", new TypeReference<>() {
                });
        Instant now = Instant.now();

        fixtures.forEach((fullName, prFixtures) -> {
            GitHubRepositoryDto repository = repositoriesByFullName.get(fullName);
            if (repository == null) {
                log.warn("pull-requests.json references unknown repository '{}' - skipping", fullName);
                return;
            }

            List<GitHubPullRequestDto> prs = new ArrayList<>();
            for (PullRequestFixture fixture : prFixtures) {
                List<GitHubFileDto> files = buildFiles(fullName, fixture, samples);
                GitHubPullRequestDto pr = buildPullRequest(repository, fixture, files, now);

                prs.add(pr);
                filesByPullRequest.put(key(fullName, fixture.getNumber()), files);
                for (GitHubFileDto file : files) {
                    contentByRepoAndPath.put(fullName + ":" + file.getFilename(), file.getContent());
                }
            }
            // Newest first, matching GitHub's default sort.
            prs.sort((a, b) -> Integer.compare(b.getNumber(), a.getNumber()));
            pullRequestsByRepo.put(fullName, prs);
        });
    }

    private GitHubPullRequestDto buildPullRequest(GitHubRepositoryDto repository,
                                                 PullRequestFixture fixture,
                                                 List<GitHubFileDto> files,
                                                 Instant now) {
        Instant openedAt = now.minus(fixture.getOpenedDaysAgo(), ChronoUnit.DAYS);
        Instant mergedAt = fixture.getMergedDaysAgo() == null
                ? null
                : now.minus(fixture.getMergedDaysAgo(), ChronoUnit.DAYS);
        Instant closedAt = fixture.getClosedDaysAgo() == null
                ? null
                : now.minus(fixture.getClosedDaysAgo(), ChronoUnit.DAYS);

        String state = fixture.isTerminal() ? "closed" : "open";
        // A merged PR is closed with merged_at set, so closed_at must be there too.
        if (mergedAt != null && closedAt == null) {
            closedAt = mergedAt;
        }

        int additions = files.stream().mapToInt(GitHubFileDto::getAdditions).sum();
        int deletions = files.stream().mapToInt(GitHubFileDto::getDeletions).sum();

        return GitHubPullRequestDto.builder()
                .id(repository.getId() * 1000 + fixture.getNumber())
                .number(fixture.getNumber())
                .title(fixture.getTitle())
                .body(fixture.getBody())
                .state(state)
                .draft("draft".equalsIgnoreCase(fixture.getState()))
                .user(authorsByLogin.get(fixture.getAuthor()))
                .head(GitHubPullRequestDto.Ref.builder()
                        .ref(fixture.getBranch())
                        .sha(syntheticSha(repository.getFullName(), fixture.getNumber()))
                        .label(repository.getOwner().getLogin() + ":" + fixture.getBranch())
                        .build())
                .base(GitHubPullRequestDto.Ref.builder()
                        .ref(repository.getDefaultBranch())
                        .label(repository.getOwner().getLogin() + ":" + repository.getDefaultBranch())
                        .build())
                .htmlUrl(repository.getHtmlUrl() + "/pull/" + fixture.getNumber())
                .additions(additions)
                .deletions(deletions)
                .changedFiles(files.size())
                // One commit per changed file, plus a review fixup - close enough
                // to real PR shape to make the metric meaningful.
                .commits(files.size() + Math.floorMod(fixture.getNumber(), 3))
                .createdAt(openedAt)
                .updatedAt(mergedAt != null ? mergedAt : (closedAt != null ? closedAt : openedAt))
                .mergedAt(mergedAt)
                .closedAt(closedAt)
                .build();
    }

    private List<GitHubFileDto> buildFiles(String fullName,
                                           PullRequestFixture fixture,
                                           Map<String, CodeSampleFixture> samples) {
        List<GitHubFileDto> files = new ArrayList<>();

        for (String resource : fixture.getFiles()) {
            CodeSampleFixture sample = samples.get(resource);
            if (sample == null) {
                log.warn("pull-requests.json references unknown code sample '{}' - skipping", resource);
                continue;
            }

            String content = sample.getContent();
            String[] lines = content.split("\n", -1);
            int totalLines = lines.length;

            // Stable per (repo, PR, file), so the same diff numbers appear every run.
            int seed = Math.floorMod((fullName + "#" + fixture.getNumber() + ":" + sample.getPath()).hashCode(),
                    Integer.MAX_VALUE);
            boolean added = seed % 5 == 0;

            int additions = added ? totalLines : 3 + seed % Math.max(1, totalLines / 3);
            int deletions = added ? 0 : seed % Math.max(1, totalLines / 6);

            files.add(GitHubFileDto.builder()
                    .filename(sample.getPath())
                    .status(added ? "added" : "modified")
                    .additions(additions)
                    .deletions(deletions)
                    .changes(additions + deletions)
                    .patch(syntheticPatch(lines, additions))
                    .sha(syntheticSha(fullName, seed))
                    .content(content)
                    .build());
        }
        return files;
    }

    /**
     * Builds a unified diff that looks like the file it came from.
     *
     * <p>It is presentational only: the analyser reads
     * {@link GitHubFileDto#getContent()}, never the patch. Real diff
     * reconstruction would need both sides of the change, and the fixture only
     * has one.
     */
    private String syntheticPatch(String[] lines, int additions) {
        int window = Math.min(PATCH_WINDOW_LINES, lines.length);
        StringBuilder patch = new StringBuilder();
        patch.append("@@ -1,").append(window)
                .append(" +1,").append(window + Math.min(additions, window / 6))
                .append(" @@\n");

        for (int i = 0; i < window; i++) {
            patch.append(i % 7 == 6 ? '+' : ' ').append(lines[i]).append('\n');
        }
        return patch.toString();
    }

    /** A 40-character hex string in the shape of a git SHA. */
    private String syntheticSha(String fullName, int salt) {
        StringBuilder sha = new StringBuilder(40);
        int rolling = Math.floorMod(fullName.hashCode() * 31 + salt, Integer.MAX_VALUE);
        while (sha.length() < 40) {
            // A linear congruential step: cheap, deterministic, and good enough
            // for something that is only ever displayed.
            rolling = Math.floorMod(rolling * 1_103_515_245 + 12_345, Integer.MAX_VALUE);
            sha.append(Integer.toHexString(rolling));
        }
        return sha.substring(0, 40);
    }

    private String key(String fullName, int number) {
        return fullName + "#" + number;
    }

    private <T> T readJson(String name, TypeReference<T> type) throws IOException {
        return objectMapper.readValue(readText(FIXTURE_ROOT + name), type);
    }

    private String readText(String path) throws IOException {
        return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
    }

    // --- Fixture shapes ------------------------------------------------------

    /** One entry of {@code code-samples.json}, plus the file body once loaded. */
    @Data
    @NoArgsConstructor
    static class CodeSampleFixture {
        /** File name under {@code mock-data/code-samples/}. */
        private String resource;
        /** The path this file would have in a real repository. */
        private String path;
        private String content;
    }

    /** One entry of {@code pull-requests.json}. */
    @Data
    @NoArgsConstructor
    static class PullRequestFixture {
        private int number;
        private String title;
        private String body;
        private String author;
        /** {@code open}, {@code draft}, {@code merged} or {@code closed}. */
        private String state;
        private String branch;
        private int openedDaysAgo;
        private Integer mergedDaysAgo;
        private Integer closedDaysAgo;
        private List<String> files = new ArrayList<>();

        boolean isTerminal() {
            return "merged".equalsIgnoreCase(state) || "closed".equalsIgnoreCase(state);
        }
    }
}
