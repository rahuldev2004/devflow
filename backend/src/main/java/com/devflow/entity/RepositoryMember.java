package com.devflow.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * Grants a user access to one repository at a specific level (blueprint
 * section 14, {@code repository_members}).
 *
 * <p>This is what makes {@code GET /api/repositories} return "my repositories"
 * rather than everything in the database. It is a join entity rather than a
 * {@code @ManyToMany} because the relationship carries data of its own.
 */
@Entity
@Table(name = "repository_members", uniqueConstraints = {
        @UniqueConstraint(name = "uk_repository_members_repo_user",
                columnNames = {"repository_id", "user_id"})
}, indexes = {
        @Index(name = "idx_repository_members_user", columnList = "user_id")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RepositoryMember {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "repository_id", nullable = false)
    private Repository repository;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private MemberRole role = MemberRole.CONTRIBUTOR;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = Instant.now();
    }
}
