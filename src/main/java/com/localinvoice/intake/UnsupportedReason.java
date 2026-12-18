package com.localinvoice.intake;

/** Why the MVP refuses a document instead of reading it. The message is shown to the user. */
public enum UnsupportedReason {
    NOT_A_PDF("This is not a PDF file."),
    DAMAGED("The PDF is damaged and could not be opened."),
    NO_PAGES("The PDF has no pages."),
    PASSWORD_PROTECTED("The PDF is password-protected."),
    SCANNED("This is a scan or photo with no readable text."),
    MULTIPLE_INVOICES("The PDF holds more than one invoice. Split it and upload each invoice separately."),
    CREDIT_OR_DEBIT_NOTE("This is a credit or debit note, not an invoice."),
    REVERSE_CHARGE("Tax on this invoice is payable under reverse charge."),
    BILL_OF_SUPPLY("This is a bill of supply, which charges no GST."),
    IMPORT("This is an import document, not a domestic tax invoice."),
    UNREGISTERED_SUPPLIER("No GSTIN was found, so this does not look like a GST tax invoice.");

    private final String message;

    UnsupportedReason(String message) {
        this.message = message;
    }

    public String message() {
        return message;
    }
}
