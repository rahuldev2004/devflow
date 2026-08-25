package com.devflow.dto;

import com.devflow.entity.Role;
import com.devflow.entity.User;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserResponse {

    private UUID id;
    private String name;
    private String email;
    private Role role;
    private String githubUsername;
    private String avatarUrl;

    public static UserResponse fromEntity(User user) {
        return UserResponse.builder()
                .id(user.getId())
                .name(user.getName())
                .email(user.getEmail())
                .role(user.getRole())
                .githubUsername(user.getGithubUsername())
                .avatarUrl(user.getAvatarUrl())
                .build();
    }
}
