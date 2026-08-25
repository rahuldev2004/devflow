package com.devflow.repository;

import com.devflow.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    Optional<User> findByGithubId(String githubId);

    /**
     * Used when syncing pull requests: GitHub reports an author login, and this is
     * what links that PR to a DevFlow account. Outside contributors legitimately
     * have no match, so the result is routinely empty.
     */
    Optional<User> findByGithubUsername(String githubUsername);

    boolean existsByEmail(String email);

    /**
     * Every account's id, for the nightly rollup.
     *
     * <p>Ids rather than entities: the rollup gives each user its own transaction and
     * only needs the foreign key, so loading the rows here would mean holding every
     * account in memory for the length of the job to use one column of each.
     */
    @Query("select u.id from User u")
    List<UUID> findAllIds();

    long countByOrganizationId(UUID organizationId);
}
