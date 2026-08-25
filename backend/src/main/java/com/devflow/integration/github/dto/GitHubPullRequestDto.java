package com.devflow.integration.github.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * A pull request as GitHub's REST API returns it
 * ({@code GET /repos/{owner}/{repo}/pulls/{number}}).
 *
 * <p>Note that {@code state} is only ever {@code open} or {@code closed}: a merged
 * PR is a closed one with {@code merged_at} set, and a draft is an open one with
 * {@code draft: true}. {@link #toState()} folds those three flags into DevFlow's
 * single {@code PullRequestState}.
 *
 * <p>The size fields ({@code additions}, {@code deletions}, {@code changed_files},
 * {@code commits}) are only populated on the single-PR endpoint. The list endpoint
 * leaves them at zero, which is why {@code PullRequestSyncService} fetches each PR
 * individually rather than trusting the list payload.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class GitHubPullRequestDto {

    private Long id;

    /** The {@code #42} shown on GitHub. Unique per repository. */
    private int number;

    private String title;

    /** The PR description, in Markdown. GitHub calls it {@code body}. */
    private String body;

    /** {@code open} or {@code closed} - never {@code merged}. */
    private String state;

    private boolean draft;

    private GitHubUserDto user;

    private Ref head;

    private Ref base;

    @JsonProperty("html_url")
    private String htmlUrl;

    private int additions;

    private int deletions;

    @JsonProperty("changed_files")
    private int changedFiles;

    private int commits;

    @JsonProperty("created_at")
    private Instant createdAt;

    @JsonProperty("updated_at")
    private Instant updatedAt;

    @JsonProperty("merged_at")
    private Instant mergedAt;

    @JsonProperty("closed_at")
    private Instant closedAt;

    /** A branch pointer: {@code head} is the source, {@code base} the target. */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Ref {
        /** Branch name, e.g. {@code feature/payment-retry}. */
        private String ref;
        /** Commit the branch points at - what the analyser runs against. */
        private String sha;
        private String label;
    }

    public String headBranch() {
        return head != null ? head.getRef() : null;
    }

    public String headSha() {
        return head != null ? head.getSha() : null;
    }

    public String baseBranch() {
        return base != null ? base.getRef() : "main";
    }

    public String authorLogin() {
        return user != null ? user.getLogin() : "unknown";
    }

    public String authorAvatarUrl() {
        return user != null ? user.getAvatarUrl() : null;
    }

    /**
     * Collapse GitHub's {@code state} + {@code merged_at} + {@code draft} into one
     * value. Order matters: a merged PR is also closed, so merged must win.
     */
    public com.devflow.entity.PullRequestState toState() {
        if (mergedAt != null) {
            return com.devflow.entity.PullRequestState.MERGED;
        }
        if ("closed".equalsIgnoreCase(state)) {
            return com.devflow.entity.PullRequestState.CLOSED;
        }
        return draft
                ? com.devflow.entity.PullRequestState.DRAFT
                : com.devflow.entity.PullRequestState.OPEN;
    }
}
