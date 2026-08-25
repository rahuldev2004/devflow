package com.devflow.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * One changed file inside a pull request (blueprint section 14,
 * {@code pull_request_files}).
 *
 * <p>{@link #content} holds the file as it looks on the PR's head commit, which
 * is what the analyser needs - a diff alone cannot tell you a method is 80 lines
 * long or that nesting is four deep. {@link #patch} is kept separately so the UI
 * can show the actual change.
 */
@Entity
@Table(name = "pull_request_files", indexes = {
        @Index(name = "idx_pr_files_pull_request", columnList = "pull_request_id")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PullRequestFile {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pull_request_id", nullable = false)
    private PullRequest pullRequest;

    /** Repository-relative path, e.g. {@code src/main/java/com/acme/PaymentService.java}. */
    @Column(name = "file_path", nullable = false, length = 1000)
    private String filePath;

    @Enumerated(EnumType.STRING)
    @Column(name = "change_type", nullable = false)
    @Builder.Default
    private FileChangeType changeType = FileChangeType.MODIFIED;

    /** Only set when {@link #changeType} is {@code RENAMED}. */
    @Column(name = "previous_file_path", length = 1000)
    private String previousFilePath;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private Language language = Language.OTHER;

    @Builder.Default
    private int additions = 0;

    @Builder.Default
    private int deletions = 0;

    @Column(name = "lines_of_code")
    @Builder.Default
    private int linesOfCode = 0;

    /** Unified diff for this file, as GitHub returns it. */
    @Column(columnDefinition = "TEXT")
    private String patch;

    /** Full file content at the head commit - the analyser's actual input. */
    @Column(columnDefinition = "TEXT")
    private String content;

    @Column(length = 40)
    private String sha;

    /** False when the file was skipped, e.g. binary, generated or too large. */
    @Column(nullable = false)
    @Builder.Default
    private boolean analyzed = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = Instant.now();
    }
}
