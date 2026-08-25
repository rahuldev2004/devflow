package com.devflow.integration.github.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * A repository as GitHub's REST API returns it
 * ({@code GET /repos/{owner}/{repo}}).
 *
 * <p>This is the wire shape, kept separate from {@link com.devflow.entity.Repository}
 * so a change on GitHub's side never forces a database migration.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class GitHubRepositoryDto {

    private Long id;

    private String name;

    /** {@code owner/name}. */
    @JsonProperty("full_name")
    private String fullName;

    private GitHubUserDto owner;

    private String description;

    @JsonProperty("html_url")
    private String htmlUrl;

    @JsonProperty("clone_url")
    private String cloneUrl;

    @JsonProperty("default_branch")
    private String defaultBranch;

    /** GitHub's own guess at the dominant language, e.g. {@code Java}. May be null. */
    private String language;

    /**
     * Jackson maps JSON {@code private} to this field via the explicit annotation -
     * {@code private} is a Java keyword, so the property name cannot be reused.
     */
    @JsonProperty("private")
    private boolean privateRepo;

    private boolean fork;

    private boolean archived;

    @JsonProperty("stargazers_count")
    private int stargazersCount;

    @JsonProperty("forks_count")
    private int forksCount;

    @JsonProperty("open_issues_count")
    private int openIssuesCount;

    @JsonProperty("created_at")
    private Instant createdAt;

    @JsonProperty("updated_at")
    private Instant updatedAt;

    @JsonProperty("pushed_at")
    private Instant pushedAt;

    /**
     * Present on {@code /user/repos} responses. DevFlow needs
     * {@code permissions.admin} to know whether it can register a webhook.
     */
    private Permissions permissions;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Permissions {
        private boolean admin;
        private boolean push;
        private boolean pull;
    }

    /** True when DevFlow can create the webhook itself rather than asking the user to. */
    public boolean canRegisterWebhook() {
        return permissions != null && permissions.isAdmin();
    }
}
