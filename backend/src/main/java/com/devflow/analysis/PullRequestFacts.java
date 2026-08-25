package com.devflow.analysis;

import com.devflow.entity.PullRequest;

/**
 * A pull request's facts, read out inside a transaction and safe to carry anywhere.
 *
 * <p>Same reason {@link SourceFile} exists. With {@code spring.jpa.open-in-view: false}
 * a detached {@link PullRequest} is a landmine on a worker thread: everything works
 * until something touches an association, and then it fails a long way from the cause.
 * The AI reviewer needs the title and the diff size to say anything specific about a
 * pull request, and this is how it gets them without a managed entity in reach.
 *
 * <p>Only the fields somebody outside the transaction actually reads. Adding the whole
 * entity's worth would make it a mirror of the table, which is the thing to avoid - a
 * value type earns its keep by being smaller than what it replaces.
 */
public record PullRequestFacts(

        String title,
        String description,
        String authorLogin,
        String headBranch,
        String baseBranch,
        int number,
        int additions,
        int deletions,
        int changedFilesCount,
        int commitsCount
) {

    public static PullRequestFacts from(PullRequest pullRequest) {
        return new PullRequestFacts(
                pullRequest.getTitle(),
                pullRequest.getDescription(),
                pullRequest.getAuthorLogin(),
                pullRequest.getHeadBranch(),
                pullRequest.getBaseBranch(),
                pullRequest.getNumber(),
                pullRequest.getAdditions(),
                pullRequest.getDeletions(),
                pullRequest.getChangedFilesCount(),
                pullRequest.getCommitsCount());
    }

    /** Lines touched either way - the number people mean by "how big is this PR". */
    public int changedLines() {
        return additions + deletions;
    }

    /**
     * A rough size band, used to decide what a review can honestly say.
     *
     * <p>A clean 40-line change and a clean 4000-line change deserve different
     * sentences: the first is genuinely reassuring, the second mostly means the rules
     * had a lot of surface and no strong opinion about most of it.
     */
    public String sizeBand() {
        int lines = changedLines();
        if (lines <= 50) {
            return "small";
        }
        if (lines <= 250) {
            return "moderate";
        }
        if (lines <= 1000) {
            return "large";
        }
        return "very large";
    }

    public boolean hasDescription() {
        return description != null && !description.isBlank();
    }
}
