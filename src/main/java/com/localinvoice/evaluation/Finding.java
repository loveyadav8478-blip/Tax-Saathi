package com.localinvoice.evaluation;

/** One problem in a label. An error must be fixed; a warning only needs a second look. */
public record Finding(Severity severity, String field, String message) {

    public enum Severity {
        ERROR,
        WARNING
    }

    static Finding error(String field, String message) {
        return new Finding(Severity.ERROR, field, message);
    }

    static Finding warning(String field, String message) {
        return new Finding(Severity.WARNING, field, message);
    }
}
