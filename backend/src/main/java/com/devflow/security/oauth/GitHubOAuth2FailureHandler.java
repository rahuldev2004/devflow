package com.devflow.security.oauth;

import com.devflow.config.OAuth2Properties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;

/**
 * Sends a failed GitHub sign-in back to the frontend with a reason it can show.
 *
 * <p>The default handler renders Spring Security's own error page, which is a dead
 * end for a single-page app: the user ends up on {@code localhost:8080} looking at
 * a stack trace instead of back on the login screen.
 *
 * <p>Only the error *code* travels in the URL, never the exception message. GitHub's
 * and Spring's messages can quote the redirect URI, the client id, and occasionally
 * the state parameter, none of which belongs in browser history.
 */
@Slf4j
@RequiredArgsConstructor
public class GitHubOAuth2FailureHandler extends SimpleUrlAuthenticationFailureHandler {

    private final OAuth2Properties properties;

    @Override
    public void onAuthenticationFailure(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException exception
    ) throws IOException {

        // Logged at warn with the full message: the operator needs the detail that
        // the user must not be given.
        log.warn("GitHub sign-in failed: {}", exception.getMessage());

        String url = UriComponentsBuilder.fromUriString(properties.getFrontendRedirectUri())
                .queryParam("error", errorCode(exception))
                .build()
                .toUriString();

        if (response.isCommitted()) {
            log.warn("Response already committed; cannot redirect to the frontend");
            return;
        }
        getRedirectStrategy().sendRedirect(request, response, url);
    }

    /**
     * Prefers GitHub's own error code ({@code access_denied} when the user clicks
     * "Cancel", {@code bad_verification_code}, and so on) so the frontend can tell a
     * deliberate cancellation apart from a real breakage.
     */
    private String errorCode(AuthenticationException exception) {
        if (exception instanceof OAuth2AuthenticationException oauthException) {
            String code = oauthException.getError().getErrorCode();
            if (code != null && !code.isBlank()) {
                return code;
            }
        }
        return "authentication_failed";
    }
}
