package com.localinvoice.intake;

public enum DocumentStatus {
    UPLOADED,
    QUEUED,
    EXTRACTING,
    CLEAN,
    NEEDS_REVIEW,
    UNSUPPORTED,
    /** A person decided that the file does not belong in the books. */
    LEFT_OUT,
    APPROVED,
    EXPORTED
}
