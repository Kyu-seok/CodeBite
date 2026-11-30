package com.codebite.judge.dto;

/**
 * One compiler or runtime error, at a line and column of the user's code when the parser read them.
 * The editor underlines from the column (or the line's first non-blank) to the end of the line.
 */
public record CodeError(
        Integer line,
        Integer column,
        String message,
        Severity severity,
        boolean inUserCode
) {
    public enum Severity {
        ERROR,
        WARNING
    }

    public static CodeError templateError(String message) {
        return new CodeError(null, null, message, Severity.ERROR, false);
    }
}
