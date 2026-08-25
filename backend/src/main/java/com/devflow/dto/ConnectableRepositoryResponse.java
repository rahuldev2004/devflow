package com.devflow.dto;

import com.devflow.entity.Language;
import com.devflow.integration.github.dto.GitHubRepositoryDto;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * A GitHub repository the user could connect, for the "add repository" picker.
 *
 * <p>Deliberately not {@link GitHubRepositoryDto}: that is GitHub's wire shape,
 * and returning it straight from the API would make the frontend contract move
 * whenever GitHub's does.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConnectableRepositoryResponse {

    private String fullName;
    private String name;
    private String owner;
    private String description;
    private String htmlUrl;
    private String defaultBranch;
    private Language primaryLanguage;
    private boolean privateRepository;
    private boolean fork;
    private int starsCount;

    /**
     * False when the token lacks admin rights on the repository. The UI uses it to
     * warn that live updates will need a manual webhook rather than failing later.
     */
    private boolean canRegisterWebhook;

    private Instant pushedAt;

    public static ConnectableRepositoryResponse fromGitHub(GitHubRepositoryDto remote) {
        return ConnectableRepositoryResponse.builder()
                .fullName(remote.getFullName())
                .name(remote.getName())
                .owner(remote.getOwner() != null ? remote.getOwner().getLogin() : null)
                .description(remote.getDescription())
                .htmlUrl(remote.getHtmlUrl())
                .defaultBranch(remote.getDefaultBranch())
                .primaryLanguage(Language.fromGitHubName(remote.getLanguage()))
                .privateRepository(remote.isPrivateRepo())
                .fork(remote.isFork())
                .starsCount(remote.getStargazersCount())
                .canRegisterWebhook(remote.canRegisterWebhook())
                .pushedAt(remote.getPushedAt())
                .build();
    }
}
