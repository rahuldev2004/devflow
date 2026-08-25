package com.devflow.repository;

import com.devflow.entity.PullRequestFile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PullRequestFileRepository extends JpaRepository<PullRequestFile, UUID> {

    List<PullRequestFile> findByPullRequestId(UUID pullRequestId);

    List<PullRequestFile> findByPullRequestIdAndAnalyzedTrue(UUID pullRequestId);

    Optional<PullRequestFile> findByPullRequestIdAndFilePath(UUID pullRequestId, String filePath);

    long countByPullRequestId(UUID pullRequestId);

    /** Called before re-syncing a PR, so a force-push cannot leave stale files behind. */
    void deleteByPullRequestId(UUID pullRequestId);
}
