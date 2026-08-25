package com.devflow.integration.github;

import com.devflow.integration.github.dto.*;

import java.util.List;

/**
 * GitHub REST API client (blueprint section 6, 16).
 *
 * <p>Two implementations: {@link MockGitHubClient} (the default, needs no keys)
 * and {@link RestGitHubClient} (calls GitHub's actual API). The active one is
 * selected by {@code devflow.integrations.github} in application.yml.
 */
public interface GitHubClient {

    /**
     * List repositories the authenticated user has admin access to.
     *
     * @param accessToken GitHub OAuth token
     * @return repositories sorted by updated_at desc
     */
    List<GitHubRepositoryDto> listUserRepositories(String accessToken);

    /**
     * Fetch full metadata for one repository.
     *
     * @param fullName {@code owner/repo}
     * @param accessToken optional; public repos don't need it
     * @return repository details
     */
    GitHubRepositoryDto getRepository(String fullName, String accessToken);

    /**
     * List pull requests for a repository.
     *
     * @param fullName {@code owner/repo}
     * @param state {@code open}, {@code closed}, or {@code all}
     * @param accessToken optional for public repos
     * @return PRs sorted by updated_at desc, max 100
     */
    List<GitHubPullRequestDto> listPullRequests(String fullName, String state, String accessToken);

    /**
     * Fetch one pull request with its full metadata.
     *
     * @param fullName {@code owner/repo}
     * @param number PR number
     * @param accessToken optional for public repos
     * @return PR details
     */
    GitHubPullRequestDto getPullRequest(String fullName, int number, String accessToken);

    /**
     * List changed files in a pull request.
     *
     * @param fullName {@code owner/repo}
     * @param number PR number
     * @param accessToken optional for public repos
     * @return files with patches, max 300 per PR (GitHub's limit)
     */
    List<GitHubFileDto> listPullRequestFiles(String fullName, int number, String accessToken);

    /**
     * Fetch raw file content at a specific ref.
     *
     * @param fullName {@code owner/repo}
     * @param path file path
     * @param ref commit SHA or branch name
     * @param accessToken optional for public repos
     * @return decoded UTF-8 content, or null if binary/too large
     */
    String getFileContent(String fullName, String path, String ref, String accessToken);

    /**
     * Create a webhook on the repository (blueprint section 7).
     *
     * @param fullName {@code owner/repo}
     * @param callbackUrl DevFlow's {@code /api/webhooks/github} URL
     * @param secret HMAC secret for signature verification
     * @param accessToken must have admin:repo_hook scope
     * @return the created webhook's id
     */
    String createWebhook(String fullName, String callbackUrl, String secret, String accessToken);

    /**
     * Delete a webhook.
     *
     * @param fullName {@code owner/repo}
     * @param webhookId returned by {@link #createWebhook}
     * @param accessToken must have admin:repo_hook scope
     */
    void deleteWebhook(String fullName, String webhookId, String accessToken);
}
