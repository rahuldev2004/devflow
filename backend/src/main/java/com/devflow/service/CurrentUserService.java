package com.devflow.service;

import com.devflow.entity.Role;
import com.devflow.entity.User;
import com.devflow.exception.ApiException;
import com.devflow.repository.UserRepository;
import com.devflow.security.SecretCipher;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Resolves the {@link User} row behind the current request.
 *
 * <p>{@code JwtAuthFilter} puts a Spring Security {@code UserDetails} in the
 * context, which carries the email and the role but not the entity. Services need
 * the entity itself - for {@code connected_by}, for organisation scoping, for the
 * user's GitHub token - so every one of them would otherwise repeat the same
 * lookup.
 */
@Service
@RequiredArgsConstructor
public class CurrentUserService {

    private final UserRepository userRepository;
    private final SecretCipher secretCipher;

    /**
     * The authenticated user, or a 401 if there isn't one.
     *
     * <p>Reaching this with no authentication means a security misconfiguration
     * rather than a client error - the endpoint should not have been routed here
     * at all - but a 401 is still the correct answer to send back.
     */
    @Transactional(readOnly = true)
    public User require() {
        return find().orElseThrow(() -> ApiException.unauthorized("Authentication required"));
    }

    /** The authenticated user if there is one, empty on an anonymous request. */
    @Transactional(readOnly = true)
    public Optional<User> find() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getPrincipal())) {
            return Optional.empty();
        }
        return userRepository.findByEmail(authentication.getName());
    }

    public boolean isAdmin() {
        return find().map(user -> user.getRole() == Role.ADMIN).orElse(false);
    }

    /**
     * The user's decrypted GitHub token, or empty if they never linked an account.
     *
     * <p>{@code MockGitHubClient} ignores the token entirely, so a demo user with
     * no linked account works exactly as well as one with a token.
     */
    public Optional<String> githubToken() {
        return find()
                .map(User::getGithubAccessToken)
                .map(secretCipher::decrypt);
    }

    /** Convenience for the common "call GitHub as this user, or unauthenticated" case. */
    public String githubTokenOrNull() {
        return githubToken().orElse(null);
    }
}
