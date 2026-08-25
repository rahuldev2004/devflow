package com.devflow.service;

import com.devflow.config.GitHubProperties;
import com.devflow.entity.Repository;
import com.devflow.entity.User;
import com.devflow.repository.RepositoryRepository;
import com.devflow.security.SecretCipher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.UUID;

/**
 * Works out which GitHub credential to use for background work.
 *
 * <p>{@link CurrentUserService#githubToken()} answers this for anything happening on
 * a request thread, but a queue worker has no {@code SecurityContext} - by the time
 * it runs, the user who pushed the button may have logged out, and a webhook-driven
 * run had no user at all. What it has instead is the repository, and the repository
 * remembers who connected it.
 *
 * <p>Loading the token is deliberately transactional: {@code Repository.connectedBy}
 * is lazy, and with {@code open-in-view: false} reading it from a worker thread
 * outside a transaction throws.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GitHubTokenResolver {

    private final RepositoryRepository repositoryRepository;
    private final GitHubProperties properties;
    private final SecretCipher secretCipher;

    /**
     * The token to call GitHub with on this repository's behalf, or null when there
     * is none. Null is a legitimate answer: public repositories are readable
     * unauthenticated (at a much lower rate limit), and the mock client ignores the
     * argument entirely.
     */
    @Transactional(readOnly = true)
    public String forRepository(UUID repositoryId) {
        String token = repositoryRepository.findById(repositoryId)
                .map(Repository::getConnectedBy)
                .map(User::getGithubAccessToken)
                .map(secretCipher::decrypt)
                .orElse(null);

        if (StringUtils.hasText(token)) {
            return token;
        }

        // Falls back to the deployment-wide personal access token. Without it,
        // private repositories simply return 404 from GitHub.
        if (StringUtils.hasText(properties.getToken())) {
            return properties.getToken();
        }

        log.debug("No GitHub token available for repository {}", repositoryId);
        return null;
    }
}
