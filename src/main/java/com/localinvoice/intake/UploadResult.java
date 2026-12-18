package com.localinvoice.intake;

/**
 * What happened to one uploaded file.
 *
 * @param period the month that holds the document, which may differ from the upload's month
 *               when the file was already there
 */
public record UploadResult(String filename, Outcome outcome, long documentId, String period) {

    public enum Outcome {
        QUEUED,
        ALREADY_UPLOADED
    }
}
