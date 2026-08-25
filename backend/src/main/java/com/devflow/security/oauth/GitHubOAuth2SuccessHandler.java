package com.devflow.security.oauth;

import com.devflow.config.OAuth2Properties;
import com.devflow.entity.User;
import com.devflow.service.GitHubOAuthUserService;
import com.devflow.service.OAuthHandoffService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;

/**
 * Completes a GitHub sign-in and sends the browser back to the frontend.
 *
 * <p>The redirect carries a single-use code, not the JWT itself - see
 * {@link OAuthHandoffService} for why.
 *
 * <p>Deliberately not a {@code @Component}: it depends on
 * {@link OAuth2AuthorizedClientService}, which only exists once a GitHub OAuth app
 * is configured. As a component-scanned bean it would break startup in demo mode,
 * so {@code OAuth2SecurityConfig} declares it instead.
 */
@Slf4j
@RequiredArgsConstructor
public class GitHubOAuth2SuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    private final GitHubOAuthUserService oauthUserService;
    private final OAuthHandoffService handoffService;
    private final OAuth2AuthorizedClientService authorizedClientService;
    private final OAuth2Properties properties;

    @Override
    public void onAuthenticationSuccess(
            HttpServletRequest request,
            HttpServletResponse response,
            Authentication authentication
    ) throws IOException {

        if (!(authentication instanceof OAuth2AuthenticationToken token)) {
            // Cannot happen on this filter chain, but failing closed beats
            // casting blindly.
            log.warn("OAuth success handler received a {}", authentication.getClass().getSimpleName());
            redirect(request, response, frontendUrl("error", "unexpected_authentication"));
            return;
        }

        String accessToken = loadAccessToken(token);
        User user = oauthUserService.upsert(token.getPrincipal(), accessToken);
        String code = handoffService.issue(user.getEmail());

        log.info("GitHub sign-in completed for {}", user.getEmail());
        redirect(request, response, frontendUrl("code", code));
    }

    /**
     * Pulls the GitHub token out of the authorized-client store.
     *
     * <p>The token is not part of the authentication object; Spring Security keeps
     * it separately so that it can be refreshed independently of the login. Null is
     * tolerated here - a user with no stored token still gets an account, they just
     * fall back to the configured personal access token when calling GitHub.
     */
    private String loadAccessToken(OAuth2AuthenticationToken token) {
        OAuth2AuthorizedClient client = authorizedClientService.loadAuthorizedClient(
                token.getAuthorizedClientRegistrationId(),
                token.getName()
        );
        if (client == null || client.getAccessToken() == null) {
            log.warn("No authorized client stored for {}; continuing without a GitHub token", token.getName());
            return null;
        }
        return client.getAccessToken().getTokenValue();
    }

    private String frontendUrl(String param, String value) {
        return UriComponentsBuilder.fromUriString(properties.getFrontendRedirectUri())
                .queryParam(param, value)
                .build()
                .toUriString();
    }

    private void redirect(HttpServletRequest request, HttpServletResponse response, String url) throws IOException {
        if (response.isCommitted()) {
            log.warn("Response already committed; cannot redirect to the frontend");
            return;
        }
        getRedirectStrategy().sendRedirect(request, response, url);
    }
}
