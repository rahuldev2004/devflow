package com.devflow.config;

import com.devflow.security.oauth.GitHubOAuth2FailureHandler;
import com.devflow.security.oauth.GitHubOAuth2SuccessHandler;
import com.devflow.service.GitHubOAuthUserService;
import com.devflow.service.OAuthHandoffService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.AuthenticatedPrincipalOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.web.SecurityFilterChain;

/**
 * "Login with GitHub", wired only when a GitHub OAuth app is actually configured
 * (blueprint section 6).
 *
 * <p>Two things about this class are deliberate and easy to get wrong.
 *
 * <p><b>It is a second filter chain, not an addition to the first.</b> The OAuth2
 * authorization-code flow needs a session: Spring Security stores the {@code state}
 * parameter server-side between sending the browser to GitHub and receiving it back,
 * and {@code state} is the only thing standing between this endpoint and a login-CSRF
 * attack. The main chain is {@code STATELESS}, which silently discards that state and
 * makes every callback fail with "authorization_request_not_found". So the OAuth paths
 * get their own chain with {@code IF_REQUIRED} sessions, ordered first, and the API
 * chain stays completely stateless.
 *
 * <p><b>Everything here is conditional.</b> In demo mode there is no client id, so
 * this configuration - and with it the {@code ClientRegistrationRepository}, the
 * authorized-client store and both handlers - does not exist. Requests to
 * {@code /oauth2/authorization/github} then fall through to the API chain and get a
 * clean 401 instead of failing deep inside Spring Security with a blank client id.
 * {@code GET /api/auth/providers} tells the frontend which case it is in so the
 * button can be hidden.
 */
@Slf4j
@Configuration
@Conditional(GitHubOAuthEnabledCondition.class)
public class OAuth2SecurityConfig {

    /**
     * {@code repo} and {@code admin:repo_hook} are the expensive ones: the first is
     * needed to read private repositories and their diffs, the second to install the
     * webhook that drives automatic analysis. Without them DevFlow can only ever
     * review public code, and only when told to by hand.
     */
    private static final String[] SCOPES = {"read:user", "user:email", "repo", "admin:repo_hook"};

    /**
     * The registration id ({@code github}) is what makes the callback URL
     * {@code /login/oauth2/code/github}. It has to match the "Authorization callback
     * URL" set on the GitHub OAuth app.
     */
    @Bean
    public ClientRegistrationRepository clientRegistrationRepository(GitHubProperties properties) {
        log.info("GitHub OAuth login enabled for client id {}...", abbreviate(properties.getClientId()));

        ClientRegistration github = CommonOAuth2Provider.GITHUB
                .getBuilder("github")
                .clientId(properties.getClientId())
                .clientSecret(properties.getClientSecret())
                .scope(SCOPES)
                .build();

        return new InMemoryClientRegistrationRepository(github);
    }

    /**
     * Holds the GitHub access token for the duration of the login so that
     * {@link GitHubOAuth2SuccessHandler} can copy it into the user row, encrypted.
     * In-memory is enough: the durable copy lives in the database, and this store is
     * read once, microseconds after it is written.
     */
    @Bean
    public OAuth2AuthorizedClientService authorizedClientService(
            ClientRegistrationRepository clientRegistrationRepository
    ) {
        return new InMemoryOAuth2AuthorizedClientService(clientRegistrationRepository);
    }

    @Bean
    public OAuth2AuthorizedClientRepository authorizedClientRepository(
            OAuth2AuthorizedClientService authorizedClientService
    ) {
        return new AuthenticatedPrincipalOAuth2AuthorizedClientRepository(authorizedClientService);
    }

    @Bean
    public GitHubOAuth2SuccessHandler gitHubOAuth2SuccessHandler(
            GitHubOAuthUserService oauthUserService,
            OAuthHandoffService handoffService,
            OAuth2AuthorizedClientService authorizedClientService,
            OAuth2Properties properties
    ) {
        return new GitHubOAuth2SuccessHandler(
                oauthUserService, handoffService, authorizedClientService, properties);
    }

    @Bean
    public GitHubOAuth2FailureHandler gitHubOAuth2FailureHandler(OAuth2Properties properties) {
        return new GitHubOAuth2FailureHandler(properties);
    }

    /**
     * Ordered ahead of {@code SecurityConfig}'s chain and scoped to the two OAuth
     * paths, so nothing else in the application is affected by the session policy
     * here.
     */
    @Bean
    @Order(1)
    public SecurityFilterChain oauth2FilterChain(
            HttpSecurity http,
            ClientRegistrationRepository clientRegistrationRepository,
            OAuth2AuthorizedClientService authorizedClientService,
            GitHubOAuth2SuccessHandler successHandler,
            GitHubOAuth2FailureHandler failureHandler
    ) throws Exception {

        http
                .securityMatcher("/oauth2/**", "/login/oauth2/**")
                // The flow's own `state` parameter is the CSRF defence here; the
                // callback is a GET, which CsrfFilter would not check anyway.
                .csrf(csrf -> csrf.disable())
                // IF_REQUIRED, not ALWAYS: a session is created when the
                // authorization request is saved and abandoned right after the
                // callback consumes it.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                // Reaching these endpoints is the whole point of being anonymous.
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .oauth2Login(oauth -> oauth
                        .clientRegistrationRepository(clientRegistrationRepository)
                        .authorizedClientService(authorizedClientService)
                        .successHandler(successHandler)
                        .failureHandler(failureHandler)
                );

        return http.build();
    }

    private static String abbreviate(String clientId) {
        return clientId.length() <= 6 ? clientId : clientId.substring(0, 6);
    }
}
