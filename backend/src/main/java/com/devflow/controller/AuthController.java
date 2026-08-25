package com.devflow.controller;

import com.devflow.audit.Audited;
import com.devflow.dto.AuthProvidersResponse;
import com.devflow.dto.AuthResponse;
import com.devflow.dto.LoginRequest;
import com.devflow.dto.OAuthExchangeRequest;
import com.devflow.dto.RegisterRequest;
import com.devflow.dto.UserResponse;
import com.devflow.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * Registration, sign-in and the GitHub OAuth handoff.
 *
 * <p>Every endpoint that establishes an identity is audited, including the ones that fail.
 * A rejected login is the single most useful row in {@code audit_logs} - it is how
 * credential stuffing looks from the inside, and {@code RateLimitFilter} slows that down
 * without leaving any record of it having happened.
 *
 * <p>These are public paths, so there is no authenticated user for the audit entry to name.
 * {@code AuditWriter} falls back to the email the request claimed and leaves the user
 * foreign key null, which keeps a claim distinguishable from a verified identity.
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@Tag(name = "Authentication", description = "Registration, login, and the GitHub OAuth handoff")
public class AuthController {

    private final AuthService authService;

    @PostMapping("/register")
    @Operation(summary = "Create an account", description = "New accounts get the DEVELOPER role; ADMIN is granted through team management.")
    @Audited(action = "USER_REGISTERED", entityType = "User", description = "Created an account")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(request));
    }

    @PostMapping("/login")
    @Operation(summary = "Sign in with email and password")
    @Audited(action = "USER_LOGIN", entityType = "User", description = "Signed in with email and password")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok(authService.login(request));
    }

    /**
     * Second half of the GitHub login. The browser arrives at the frontend with a
     * one-time code in the query string; the frontend posts it here and gets the
     * actual token in a response body, which does not end up in history or logs.
     */
    @PostMapping("/oauth/exchange")
    @Operation(
            summary = "Exchange a GitHub sign-in code for a token",
            description = "Codes are single-use and expire after a minute. Public by design: the code is the credential."
    )
    @Audited(action = "OAUTH_CODE_EXCHANGED", entityType = "User",
            description = "Exchanged a GitHub sign-in code for a token")
    public ResponseEntity<AuthResponse> exchangeOAuthCode(@Valid @RequestBody OAuthExchangeRequest request) {
        return ResponseEntity.ok(authService.exchangeOAuthCode(request.getCode()));
    }

    @GetMapping("/providers")
    @Operation(
            summary = "List the enabled sign-in methods and integrations",
            description = "Lets the login screen hide the GitHub button, and the UI show a demo-mode banner, when no credentials are configured."
    )
    public ResponseEntity<AuthProvidersResponse> providers() {
        return ResponseEntity.ok(authService.providers());
    }

    @GetMapping("/me")
    @Operation(summary = "Return the signed-in user")
    public ResponseEntity<UserResponse> getCurrentUser(Authentication authentication) {
        // authentication.getName() == the JWT subject (email), set by JwtAuthFilter
        return ResponseEntity.ok(authService.getCurrentUser(authentication.getName()));
    }
}
