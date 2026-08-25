package com.devflow.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Result of a manual sync, so the UI can say what actually happened instead of
 * just closing a spinner.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SyncResultResponse {

    private String repositoryFullName;
    private int pullRequestsSynced;
    private Instant syncedAt;

    public static SyncResultResponse of(String repositoryFullName, int pullRequestsSynced) {
        return SyncResultResponse.builder()
                .repositoryFullName(repositoryFullName)
                .pullRequestsSynced(pullRequestsSynced)
                .syncedAt(Instant.now())
                .build();
    }
}
