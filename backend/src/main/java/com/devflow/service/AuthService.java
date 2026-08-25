package com.devflow.service;

import com.devflow.config.GitHubProperties;
import com.devflow.dto.AuthProvidersResponse;
import com.devflow.dto.AuthResponse;
import com.devflow.dto.LoginRequest;
import com.devflow.dto.RegisterRequest;
import com.devflow.dto.UserResponse;
import com.devflow.entity.Role;
import com.devflow.entity.User;
import com.devflow.exception.ApiException;
import com.devflow.repository.UserRepository;
import com.devflow.security.JwtUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtUtil jwtUtil;
    private final OAuthHandoffService handoffService;
    private final GitHubProperties gitHubProperties;

    @Value("${devflow.integrations.github}")
    private String githubMode;

    @Value("${devflow.integrations.ai}")
    private String aiMode;

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(request.getEmail())) {
            throw ApiException.conflict("An account with this email already exists");
        }

        User user = User.builder()
                .name(request.getName())
                .email(request.getEmail().toLowerCase())
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .role(Role.DEVELOPER) // default role; ADMIN is assigned via team management, not self-registration
                .build();

        userRepository.save(user);

        return AuthResponse.of(issueToken(user), UserResponse.fromEntity(user));
    }

    public AuthResponse login(LoginRequest request) {
        // Delegates credential checking to Spring Security's AuthenticationManager,
        // which uses CustomUserDetailsService + BCryptPasswordEncoder under the hood.
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(
                        request.getEmail().toLowerCase(),
                        request.getPassword()
                )
        );

        User user = userRepository.findByEmail(request.getEmail().toLowerCase())
                .orElseThrow(() -> ApiException.notFound("User not found"));

        return AuthResponse.of(issueToken(user), UserResponse.fromEntity(user));
    }

    /**
     * Completes a GitHub sign-in by trading the one-time handoff code for a JWT.
     *
     * <p>No password is involved and none is checked: the code itself is the proof,
     * because it was minted by {@code GitHubOAuth2SuccessHandler} only after GitHub
     * had already authenticated the user. {@link OAuthHandoffService#redeem} is what
     * makes it single-use and short-lived.
     */
    @Transactional(readOnly = true)
    public AuthResponse exchangeOAuthCode(String code) {
        String email = handoffService.redeem(code);

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> ApiException.notFound("User not found"));

        return AuthResponse.of(issueToken(user), UserResponse.fromEntity(user));
    }

    /**
     * Reports which sign-in methods and integrations are live, so the frontend can
     * adapt instead of offering buttons that cannot work.
     */
    public AuthProvidersResponse providers() {
        return AuthProvidersResponse.builder()
                .githubOAuthEnabled(gitHubProperties.isOauthConfigured())
                .githubAuthorizeUrl("/oauth2/authorization/github")
                .liveGitHub("rest".equalsIgnoreCase(githubMode))
                .liveAi("llm".equalsIgnoreCase(aiMode))
                .build();
    }

    public UserResponse getCurrentUser(String email) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> ApiException.notFound("User not found"));
        return UserResponse.fromEntity(user);
    }

    /**
     * The single place a DevFlow token is created.
     *
     * <p>Both sign-in paths - password and GitHub - come through here so the claim
     * set cannot drift between them. A token missing {@code role} would authenticate
     * fine and then fail every {@code @PreAuthorize} check, which is a confusing way
     * to find out about a copy-paste.
     */
    private String issueToken(User user) {
        return jwtUtil.generateToken(user.getEmail(), Map.of(
                "userId", user.getId().toString(),
                "role", user.getRole().name()
        ));
    }
}
