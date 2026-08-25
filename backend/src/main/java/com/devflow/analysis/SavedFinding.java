package com.devflow.analysis;

import java.util.UUID;

/**
 * A finding after it has a row, paired with the domain object it came from.
 *
 * <p>Exists so the AI layer can write back. {@code review_findings} has three columns
 * the reviewer fills in - {@code ai_explanation}, {@code ai_suggested_fix},
 * {@code ai_confidence} - and to fill them it needs to know which row corresponds to
 * which {@link Finding}. The alternative is matching on
 * {@link Finding#fingerprint()} after the fact, which works right up until two
 * findings legitimately share a line.
 *
 * <p>The id rather than the entity, deliberately: an entity handed out of the
 * transaction that loaded it is the exact hazard {@link SourceFile} and
 * {@link PullRequestFacts} exist to avoid.
 */
public record SavedFinding(UUID id, Finding finding) {

    public SavedFinding {
        if (id == null) {
            throw new IllegalArgumentException("A saved finding needs its row id");
        }
        if (finding == null) {
            throw new IllegalArgumentException("A saved finding needs the finding it came from");
        }
    }
}
