package com.devflow.integration.github.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One changed file in a pull request
 * ({@code GET /repos/{owner}/{repo}/pulls/{number}/files}).
 *
 * <p>{@link #patch} is absent for binary files and for very large diffs - GitHub
 * simply omits the field rather than returning an error, so callers must treat
 * null as "no diff available" and not as a failure.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class GitHubFileDto {

    /** Repository-relative path. GitHub calls it {@code filename}. */
    private String filename;

    /** {@code added}, {@code modified}, {@code removed}, {@code renamed}, {@code copied}, {@code changed}, {@code unchanged}. */
    private String status;

    @JsonProperty("previous_filename")
    private String previousFilename;

    private int additions;

    private int deletions;

    private int changes;

    /** Unified diff. Null for binaries and oversized diffs. */
    private String patch;

    /** Blob SHA at the head commit - the ref for fetching full content. */
    private String sha;

    @JsonProperty("raw_url")
    private String rawUrl;

    @JsonProperty("contents_url")
    private String contentsUrl;

    /**
     * Full file content at the head commit.
     *
     * <p>Not part of GitHub's response: the mock client fills it directly, and the
     * REST client populates it with a follow-up call to the contents API. Keeping
     * it on this DTO means the sync service handles both clients identically.
     */
    private String content;
}
