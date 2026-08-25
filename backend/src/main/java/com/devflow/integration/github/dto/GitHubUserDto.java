package com.devflow.integration.github.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * A GitHub user or organisation, as it appears nested inside repository and
 * pull-request payloads.
 *
 * <p>{@code ignoreUnknown} is not optional here: GitHub's user object carries
 * about thirty URL fields DevFlow has no use for, and new ones appear without
 * an API version bump.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class GitHubUserDto {

    private Long id;

    /** The handle, e.g. {@code octocat}. */
    private String login;

    private String name;

    private String email;

    @JsonProperty("avatar_url")
    private String avatarUrl;

    @JsonProperty("html_url")
    private String htmlUrl;

    /** {@code User} or {@code Organization}. */
    private String type;
}
