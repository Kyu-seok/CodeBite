package com.codebite.solution.dto;

import jakarta.validation.constraints.NotNull;

public record ResolveReportRequest(
        @NotNull ResolveAction action
) {
    public enum ResolveAction {
        /** Closes the report as RESOLVED and leaves the content as it is (the Reports page's Resolve). */
        RESOLVE,
        DISMISS,
        HIDE_CONTENT,
        DELETE_CONTENT
    }
}
