package com.devflow.integration.github;

import com.devflow.config.GitHubProperties;
import com.devflow.entity.Language;
import com.devflow.exception.ApiException;
import com.devflow.integration.github.dto.GitHubFileDto;
import com.devflow.integration.github.dto.GitHubPullRequestDto;
import com.devflow.integration.github.dto.GitHubRepositoryDto;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * GitHub REST v3 client (blueprint section 16). Active when
 * {@code devflow.integrations.github=rest}.
 *
 * <p>Two things this handles that a naive client does not:
 *
 * <ul>
 *   <li><b>Conditional requests.</b> Responses are cached by ETag and re-sent
 *       with {@code If-None-Match}. GitHub answers unchanged resources with 304,
 *       and 304s do not count against the hourly rate limit - which matters a
 *       lot when a sync re-reads the same repository list every few minutes.
 *   <li><b>Rate-limit awareness.</b> {@code X-RateLimit-Remaining} is logged as
 *       it runs down, and exhaustion produces a message naming the reset time
 *       instead of an opaque 403.
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "devflow.integrations.github", havingValue = "rest")
public class RestGitHubClient implements GitHubClient {

    private static final String API_VERSION_HEADER = "X-GitHub-Api-Version";
    private static final String API_VERSION = "2022-11-28";
    private static final String ACCEPT = "application/vnd.github+json";

    private static final String RATE_LIMIT_REMAINING = "X-RateLimit-Remaining";
    private static final String RATE_LIMIT_RESET = "X-RateLimit-Reset";

    /** Warn once the hourly budget drops below this. */
    private static final int RATE_LIMIT_WARN_THRESHOLD = 100;

    /** Entries in the ETag cache. Bounded so a long-running sync cannot leak memory. */
    private static final int ETAG_CACHE_SIZE = 500;

    /** GitHub truncates the file list past this; asking for more is pointless. */
    private static final int MAX_FILES_PER_PR = 300;

    /** Files above this size are skipped: the analyser gains nothing from a 400 KB minified bundle. */
    private static final int MAX_FILE_BYTES = 400_000;

    private final WebClient webClient;
    private final ObjectMapper objectMapper;
    private final GitHubProperties properties;
    private final Duration timeout;

    /**
     * URL to (ETag, body). Access is synchronised rather than concurrent because
     * a 304 has to read and write as one step, and this is not a hot path.
     */
    private final Map<String, CachedResponse> etagCache = Collections.synchronizedMap(
            new LinkedHashMap<String, CachedResponse>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CachedResponse> eldest) {
                    return size() > ETAG_CACHE_SIZE;
                }
            });

    public RestGitHubClient(WebClient.Builder webClientBuilder,
                            ObjectMapper objectMapper,
                            GitHubProperties properties) {
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.timeout = Duration.ofSeconds(properties.getTimeoutSeconds());
        this.webClient = webClientBuilder
                .baseUrl(properties.getApiBaseUrl())
                .defaultHeader(HttpHeaders.ACCEPT, ACCEPT)
                .defaultHeader(API_VERSION_HEADER, API_VERSION)
                .defaultHeader(HttpHeaders.USER_AGENT, "DevFlow")
                .build();

        log.info("GitHub REST client active against {}", properties.getApiBaseUrl());
    }

    // --- GitHubClient --------------------------------------------------------

    @Override
    public List<GitHubRepositoryDto> listUserRepositories(String accessToken) {
        return get("/user/repos?per_page=100&sort=updated&affiliation=owner,organization_member",
                accessToken, new TypeReference<List<GitHubRepositoryDto>>() {
                });
    }

    @Override
    public GitHubRepositoryDto getRepository(String fullName, String accessToken) {
        return get("/repos/" + fullName, accessToken, new TypeReference<GitHubRepositoryDto>() {
        });
    }

    @Override
    public List<GitHubPullRequestDto> listPullRequests(String fullName, String state, String accessToken) {
        String wanted = StringUtils.hasText(state) ? state : "open";
        return get("/repos/" + fullName + "/pulls?state=" + wanted + "&per_page=100&sort=updated&direction=desc",
                accessToken, new TypeReference<List<GitHubPullRequestDto>>() {
                });
    }

    @Override
    public GitHubPullRequestDto getPullRequest(String fullName, int number, String accessToken) {
        // Only this endpoint returns additions/deletions/changed_files - the list
        // endpoint leaves them at zero.
        return get("/repos/" + fullName + "/pulls/" + number, accessToken,
                new TypeReference<GitHubPullRequestDto>() {
                });
    }

    @Override
    public List<GitHubFileDto> listPullRequestFiles(String fullName, int number, String accessToken) {
        List<GitHubFileDto> files = get(
                "/repos/" + fullName + "/pulls/" + number + "/files?per_page=" + Math.min(MAX_FILES_PER_PR, 100),
                accessToken, new TypeReference<List<GitHubFileDto>>() {
                });

        GitHubPullRequestDto pullRequest = getPullRequest(fullName, number, accessToken);
        String ref = pullRequest.headSha();

        // MockGitHubClient hands back files with content already attached. Doing
        // the same here means the sync service never has to know which client it
        // is talking to.
        for (GitHubFileDto file : files) {
            if (!"removed".equalsIgnoreCase(file.getStatus())
                    && Language.fromPath(file.getFilename()).isAnalysable()) {
                file.setContent(getFileContent(fullName, file.getFilename(), ref, accessToken));
            }
        }
        return files;
    }

    @Override
    public String getFileContent(String fullName, String path, String ref, String accessToken) {
        String url = "/repos/" + fullName + "/contents/" + path
                + (StringUtils.hasText(ref) ? "?ref=" + ref : "");
        try {
            ContentResponse response = get(url, accessToken, new TypeReference<ContentResponse>() {
            });
            if (response == null || !"base64".equals(response.encoding)) {
                // Directories, submodules and symlinks come back with a different
                // shape; none of them have content to analyse.
                return null;
            }
            if (response.size > MAX_FILE_BYTES) {
                log.debug("Skipping {}:{} - {} bytes exceeds the analysis limit", fullName, path, response.size);
                return null;
            }
            // GitHub wraps base64 at 60 characters; MIME decoding handles the newlines.
            byte[] decoded = Base64.getMimeDecoder().decode(response.content);
            return new String(decoded, StandardCharsets.UTF_8);
        } catch (ApiException e) {
            // A file that vanished between listing and fetching is normal during
            // a force-push, and must not abort the whole sync.
            log.debug("Could not fetch {}:{} - {}", fullName, path, e.getMessage());
            return null;
        }
    }

    @Override
    public String createWebhook(String fullName, String callbackUrl, String secret, String accessToken) {
        Map<String, Object> body = Map.of(
                "name", "web",
                "active", true,
                "events", List.of("pull_request", "push"),
                "config", Map.of(
                        "url", callbackUrl,
                        "content_type", "json",
                        "secret", secret,
                        "insecure_ssl", "0"
                )
        );

        WebhookResponse response = await(webClient.post()
                .uri("/repos/" + fullName + "/hooks")
                .headers(headers -> authorize(headers, accessToken))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchangeToMono(clientResponse -> readBody(clientResponse, "/repos/" + fullName + "/hooks"))
                .map(raw -> parse(raw, new TypeReference<WebhookResponse>() {
                })), "/repos/" + fullName + "/hooks");

        if (response == null || response.id == null) {
            throw ApiException.badRequest("GitHub did not return a webhook id for " + fullName);
        }
        return String.valueOf(response.id);
    }

    @Override
    public void deleteWebhook(String fullName, String webhookId, String accessToken) {
        String path = "/repos/" + fullName + "/hooks/" + webhookId;
        await(webClient.delete()
                .uri(path)
                .headers(headers -> authorize(headers, accessToken))
                .exchangeToMono(response -> {
                    // 404 means someone removed it on GitHub first - the end state
                    // is what we wanted, so treat it as success.
                    if (response.statusCode().isError() && response.statusCode().value() != 404) {
                        return this.<String>failed(response, path);
                    }
                    return response.releaseBody().then(Mono.just(""));
                }), path);
    }

    // --- HTTP ----------------------------------------------------------------

    private <T> T get(String path, String accessToken, TypeReference<T> type) {
        String cacheKey = path;
        CachedResponse cached = etagCache.get(cacheKey);

        String raw = await(webClient.get()
                .uri(path)
                .headers(headers -> {
                    authorize(headers, accessToken);
                    if (cached != null) {
                        headers.setIfNoneMatch(cached.etag());
                    }
                })
                .exchangeToMono(response -> {
                    logRateLimit(path, response.headers().asHttpHeaders());

                    if (response.statusCode().value() == HttpStatus.NOT_MODIFIED.value() && cached != null) {
                        log.debug("304 from GitHub for {} - serving the cached copy", path);
                        return response.releaseBody().then(Mono.just(cached.body()));
                    }
                    String etag = response.headers().asHttpHeaders().getETag();
                    return readBody(response, path)
                            .doOnNext(body -> {
                                if (StringUtils.hasText(etag)) {
                                    etagCache.put(cacheKey, new CachedResponse(etag, body));
                                }
                            });
                }), path);

        return parse(raw, type);
    }

    /**
     * Blocks on a GitHub call and turns every failure mode into an
     * {@link ApiException} with a message a developer can act on.
     *
     * <p>Reactor rethrows unchecked exceptions from {@code block()} unwrapped, so
     * an {@code ApiException} raised inside the pipeline arrives here as itself.
     */
    private <T> T await(Mono<T> call, String path) {
        try {
            return call.block(timeout);
        } catch (ApiException e) {
            throw e;
        } catch (IllegalStateException e) {
            throw new ApiException(
                    "GitHub did not respond within " + timeout.toSeconds() + "s (" + path + ")",
                    HttpStatus.GATEWAY_TIMEOUT);
        } catch (RuntimeException e) {
            // DNS failure, connection refused, TLS problem - WebClient wraps these
            // in WebClientRequestException, which says nothing useful on its own.
            log.warn("GitHub call to {} failed: {}", path, e.getMessage());
            throw new ApiException("Could not reach GitHub: " + e.getMessage(), HttpStatus.BAD_GATEWAY);
        }
    }

    private Mono<String> readBody(ClientResponse response, String path) {
        if (response.statusCode().isError()) {
            return failed(response, path);
        }
        return response.bodyToMono(String.class).defaultIfEmpty("");
    }

    private <T> Mono<T> failed(ClientResponse response, String path) {
        HttpStatusCode status = response.statusCode();
        return response.bodyToMono(String.class)
                .defaultIfEmpty("")
                .flatMap(body -> Mono.error(toApiException(status, body, path)));
    }

    private ApiException toApiException(HttpStatusCode status, String body, String path) {
        int code = status.value();
        if (code == 401) {
            return ApiException.unauthorized(
                    "GitHub rejected the access token. Reconnect your GitHub account.");
        }
        if (code == 403 && body.contains("rate limit")) {
            return new ApiException(
                    "GitHub API rate limit exceeded. Try again after the limit resets.",
                    HttpStatus.TOO_MANY_REQUESTS);
        }
        if (code == 403) {
            return ApiException.forbidden(
                    "GitHub denied access to " + path + ". The token may be missing a scope.");
        }
        if (code == 404) {
            return ApiException.notFound("GitHub has no " + path
                    + ", or the token cannot see it.");
        }
        log.warn("GitHub {} on {} - {}", code, path, truncate(body));
        return new ApiException("GitHub request failed with status " + code,
                HttpStatus.BAD_GATEWAY);
    }

    private void authorize(HttpHeaders headers, String accessToken) {
        String token = StringUtils.hasText(accessToken) ? accessToken : properties.getToken();
        if (StringUtils.hasText(token)) {
            headers.setBearerAuth(token);
        }
        // Without a token GitHub still serves public repositories, at 60
        // requests/hour instead of 5,000.
    }

    private void logRateLimit(String path, HttpHeaders headers) {
        String remaining = headers.getFirst(RATE_LIMIT_REMAINING);
        if (remaining == null) {
            return;
        }
        try {
            int left = Integer.parseInt(remaining);
            if (left <= RATE_LIMIT_WARN_THRESHOLD) {
                String reset = headers.getFirst(RATE_LIMIT_RESET);
                Instant resetAt = reset == null ? null : Instant.ofEpochSecond(Long.parseLong(reset));
                log.warn("GitHub rate limit low: {} requests left (resets at {}), last call {}",
                        left, resetAt, path);
            }
        } catch (NumberFormatException e) {
            // A malformed header is not worth failing a request over.
            log.debug("Unparseable rate-limit header '{}' on {}", remaining, path);
        }
    }

    private <T> T parse(String raw, TypeReference<T> type) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            return objectMapper.readValue(raw, type);
        } catch (Exception e) {
            throw new ApiException("Could not read GitHub's response: " + e.getMessage(),
                    HttpStatus.BAD_GATEWAY);
        }
    }

    private String truncate(String body) {
        if (body == null) {
            return "";
        }
        return body.length() <= 300 ? body : body.substring(0, 300) + "...";
    }

    /** A cached GitHub response, replayed whenever GitHub answers 304. */
    private record CachedResponse(String etag, String body) {
    }

    /** {@code GET /repos/{owner}/{repo}/contents/{path}} - only the fields we read. */
    static class ContentResponse {
        public String content;
        public String encoding;
        public int size;
    }

    /** {@code POST /repos/{owner}/{repo}/hooks} - only the fields we read. */
    static class WebhookResponse {
        public Long id;
    }
}
