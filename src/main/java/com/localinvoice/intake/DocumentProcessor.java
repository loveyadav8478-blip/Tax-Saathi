package com.localinvoice.intake;

import java.io.IOException;
import java.nio.file.Path;

/** Turns a stored file into a result. Throwing means "try again later". */
public interface DocumentProcessor {

    Result process(long clientId, long documentId, Path file) throws IOException;

    /** Extra rows to save in the same transaction that completes the job. */
    interface Details {
        void save(long clientId, long documentId);
    }

    /**
     * @param pageCount         null when the file could not be opened
     * @param unsupportedReason required for UNSUPPORTED, otherwise null
     */
    record Result(DocumentStatus status, Integer pageCount, String unsupportedReason, Details details) {

        public static Result unsupported(Integer pageCount, UnsupportedReason reason, Details details) {
            return new Result(DocumentStatus.UNSUPPORTED, pageCount, reason.message(), details);
        }

        /** For a document that was read: CLEAN or NEEDS_REVIEW. */
        public static Result read(DocumentStatus status, int pageCount, Details details) {
            return new Result(status, pageCount, null, details);
        }
    }
}
