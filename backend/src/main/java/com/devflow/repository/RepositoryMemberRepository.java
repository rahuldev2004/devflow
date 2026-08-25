package com.devflow.repository;

import com.devflow.entity.MemberRole;
import com.devflow.entity.RepositoryMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RepositoryMemberRepository extends JpaRepository<RepositoryMember, UUID> {

    Optional<RepositoryMember> findByRepositoryIdAndUserId(UUID repositoryId, UUID userId);

    boolean existsByRepositoryIdAndUserId(UUID repositoryId, UUID userId);

    List<RepositoryMember> findByRepositoryId(UUID repositoryId);

    List<RepositoryMember> findByUserId(UUID userId);

    long countByRepositoryId(UUID repositoryId);

    void deleteByRepositoryIdAndUserId(UUID repositoryId, UUID userId);

    /**
     * Loads members with their user eagerly, for the team page. Without the fetch
     * join this would be one query per member, and {@code open-in-view} is off so
     * lazy access outside the transaction would fail outright.
     */
    @Query("""
            select rm
            from RepositoryMember rm
            join fetch rm.user
            where rm.repository.id = :repositoryId
            order by rm.role asc, rm.createdAt asc
            """)
    List<RepositoryMember> findByRepositoryIdWithUser(@Param("repositoryId") UUID repositoryId);

    List<RepositoryMember> findByRepositoryIdAndRole(UUID repositoryId, MemberRole role);
}
