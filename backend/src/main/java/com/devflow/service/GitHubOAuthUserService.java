package com.devflow.service;

import com.devflow.entity.Role;
import com.devflow.entity.User;
import com.devflow.repository.UserRepository;
import com.devflow.security.SecretCipher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Turns a GitHub OAuth login into a DevFlow user (blueprint section 6).
 *
 * <p>Separate from the success handler so the upsert runs inside a real
 * transaction: Spring Security invokes the handler through the
 * {@code AuthenticationSuccessHandler} interface, and relying on
 * {@code @Transactional} surviving that indirection is the kind of thing that
 * works until someone changes an injection point.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GitHubOAuthUserService {

    private final UserRepository userRepository;
    private final SecretCipher secretCipher;

    /**
     * Finds or creates the account behind a GitHub identity and stores the access
     * token, encrypted.
     *
     * <p>Matching is by GitHub id first and email second. The id is the only truly
     * stable key - a user can rename their account - but matching on email as a
     * fallback is what lets someone who registered with a password later link their
     * GitHub account instead of ending up with two profiles.
     */
    @Transactional
    public User upsert(OAuth2User principal, String accessToken) {
        String githubId = stringAttribute(principal, "id");
        String login = stringAttribute(principal, "login");
        String email = resolveEmail(principal, login);
        String name = firstNonBlank(stringAttribute(principal, "name"), login, email);
        String avatarUrl = stringAttribute(principal, "avatar_url");

        User user = userRepository.findByGithubId(githubId)
                .or(() -> userRepository.findByEmail(email))
                .orElseGet(() -> {
                    log.info("Creating a DevFlow account for GitHub user {}", login);
                    return User.builder()
                            .email(email)
                            // No password hash: this account can only sign in
                            // through GitHub until someone sets one.
                            .role(Role.DEVELOPER)
                            .build();
                });

        user.setName(name);
        user.setGithubId(githubId);
        user.setGithubUsername(login);
        user.setAvatarUrl(avatarUrl);
        user.setGithubAccessToken(secretCipher.encrypt(accessToken));

        return userRepository.save(user);
    }

    /**
     * GitHub returns {@code email: null} for the majority of users, who keep it
     * private, and DevFlow uses the email as its login identifier. The
     * {@code users.noreply.github.com} form is GitHub's own convention for exactly
     * this case: unique, stable, and obviously not a deliverable address.
     */
    private String resolveEmail(OAuth2User principal, String login) {
        String email = stringAttribute(principal, "email");
        if (StringUtils.hasText(email)) {
            return email.toLowerCase();
        }
        return login.toLowerCase() + "@users.noreply.github.com";
    }

    private static String stringAttribute(OAuth2User principal, String name) {
        Object value = principal.getAttribute(name);
        // GitHub sends the numeric id as a JSON number, so this is not redundant.
        return value != null ? String.valueOf(value) : null;
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (StringUtils.hasText(candidate)) {
                return candidate;
            }
        }
        return "Unknown";
    }
}
