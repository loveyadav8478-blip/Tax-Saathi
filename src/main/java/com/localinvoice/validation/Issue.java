package com.localinvoice.validation;

/**
 * Something a person should look at. Stored in validation_issue.
 *
 * @param expected what would have been right, in words a reviewer understands
 * @param actual   the value found, or null
 */
public record Issue(Rule rule, Severity severity, String field, String expected, String actual) {

    public enum Rule {
        // Found while reading the document
        MODEL_ANSWER,
        UNREADABLE_VALUE,
        NOT_IN_DOCUMENT,
        SOURCES_DISAGREE,
        NOT_CONFIRMED,
        CORRECTED_BY_RULE,
        // Found by checking the values
        MISSING_VALUE,
        GSTIN_CHECKSUM,
        BUYER_IS_NOT_CLIENT,
        INVOICE_DATE,
        TOTAL_ARITHMETIC,
        LINES_ARITHMETIC,
        LINE_AMOUNT,
        LINE_TAX,
        TAX_TYPE,
        TAX_UNEXPLAINED,
        DUPLICATE;

        /**
         * A doubt about the reading stays until a person changes or confirms the value. The other
         * rules simply run again on the new values.
         */
        public boolean isAboutReading() {
            return ordinal() <= CORRECTED_BY_RULE.ordinal();
        }
    }

    /** One error sends an invoice to review. A warning alone does not. */
    public enum Severity {
        ERROR,
        WARNING
    }

    public static Issue error(Rule rule, String field, String expected, Object actual) {
        return new Issue(rule, Severity.ERROR, field, expected, actual == null ? null : actual.toString());
    }

    public static Issue warning(Rule rule, String field, String expected, Object actual) {
        return new Issue(rule, Severity.WARNING, field, expected, actual == null ? null : actual.toString());
    }

    public boolean isError() {
        return severity == Severity.ERROR;
    }
}
