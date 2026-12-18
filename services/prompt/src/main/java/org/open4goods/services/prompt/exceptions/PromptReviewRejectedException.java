package org.open4goods.services.prompt.exceptions;

import java.util.List;

/**
 * Thrown when the reviewer of a prompt refuses its output (GOU-4398): the output is not published.
 */
public class PromptReviewRejectedException extends RuntimeException {

    private final String promptKey;
    private final List<String> issues;

    public PromptReviewRejectedException(String promptKey, List<String> issues) {
        super("Reviewer refused the output of prompt " + promptKey + ": " + issues);
        this.promptKey = promptKey;
        this.issues = List.copyOf(issues);
    }

    public String getPromptKey() {
        return promptKey;
    }

    public List<String> getIssues() {
        return issues;
    }
}
