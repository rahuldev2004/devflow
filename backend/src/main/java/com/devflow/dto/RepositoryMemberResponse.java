package com.devflow.dto;

import com.devflow.entity.MemberRole;
import com.devflow.entity.RepositoryMember;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * A repository member for the team screen.
 *
 * <p>Reads the lazy {@code user} association - query with
 * {@code findByRepositoryIdWithUser} or call from inside a transaction.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RepositoryMemberResponse {

    private UUID id;
    private UUID userId;
    private String name;
    private String email;
    private String avatarUrl;
    private String githubUsername;
    private MemberRole role;
    private Instant addedAt;

    public static RepositoryMemberResponse fromEntity(RepositoryMember member) {
        return RepositoryMemberResponse.builder()
                .id(member.getId())
                .userId(member.getUser().getId())
                .name(member.getUser().getName())
                .email(member.getUser().getEmail())
                .avatarUrl(member.getUser().getAvatarUrl())
                .githubUsername(member.getUser().getGithubUsername())
                .role(member.getRole())
                .addedAt(member.getCreatedAt())
                .build();
    }
}
