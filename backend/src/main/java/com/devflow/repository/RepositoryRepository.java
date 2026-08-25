package com.devflow.repository;

import com.devflow.entity.Repository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RepositoryRepository extends JpaRepository<Repository, UUID> {

    Optional<Repository> findByFullName(String fullName);

    Optional<Repository> findByGithubId(String githubId);

    boolean existsByFullName(String fullName);

    List<Repository> findByOrganizationIdAndActiveTrue(UUID organizationId);

    Page<Repository> findByOrganizationIdAndActiveTrue(UUID organizationId, Pageable pageable);

    long countByOrganizationIdAndActiveTrue(UUID organizationId);

    /**
     * Repositories the user has been granted access to. This - not
     * {@code findAll()} - is what {@code GET /api/repositories} calls, so a user
     * cannot see repositories they were never added to.
     */
    @Query("""
            select rm.repository
            from RepositoryMember rm
            where rm.user.id = :userId
              and rm.repository.active = true
            order by rm.repository.name asc
            """)
    List<Repository> findAllVisibleTo(@Param("userId") UUID userId);

    @Query("""
            select avg(r.overallScore)
            from Repository r
            where r.organization.id = :organizationId
              and r.active = true
              and r.overallScore is not null
            """)
    Double findAverageOverallScore(@Param("organizationId") UUID organizationId);

    @Query("""
            select avg(r.securityScore)
            from Repository r
            where r.organization.id = :organizationId
              and r.active = true
              and r.securityScore is not null
            """)
    Double findAverageSecurityScore(@Param("organizationId") UUID organizationId);
}
