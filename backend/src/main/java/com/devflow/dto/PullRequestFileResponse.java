package com.devflow.dto;

import com.devflow.entity.FileChangeType;
import com.devflow.entity.Language;
import com.devflow.entity.PullRequestFile;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * A changed file in a pull request.
 *
 * <p>{@link #content} is left out of {@link #fromEntity} on purpose - a file
 * listing would otherwise ship the full text of every changed file. Use
 * {@link #withContent} for the single-file view.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PullRequestFileResponse {

    private UUID id;
    private String filePath;
    private String previousFilePath;
    private FileChangeType changeType;
    private Language language;
    private int additions;
    private int deletions;
    private int linesOfCode;
    private boolean analyzed;
    private String patch;
    private String content;

    public static PullRequestFileResponse fromEntity(PullRequestFile file) {
        return PullRequestFileResponse.builder()
                .id(file.getId())
                .filePath(file.getFilePath())
                .previousFilePath(file.getPreviousFilePath())
                .changeType(file.getChangeType())
                .language(file.getLanguage())
                .additions(file.getAdditions())
                .deletions(file.getDeletions())
                .linesOfCode(file.getLinesOfCode())
                .analyzed(file.isAnalyzed())
                .patch(file.getPatch())
                .build();
    }

    public static PullRequestFileResponse withContent(PullRequestFile file) {
        PullRequestFileResponse response = fromEntity(file);
        response.setContent(file.getContent());
        return response;
    }
}
