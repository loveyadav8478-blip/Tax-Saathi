package com.localinvoice.extraction;

import static org.assertj.core.api.Assertions.assertThat;

import com.localinvoice.intake.UnsupportedReason;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class DocumentTypeCheckTest {

    private static final String BODY = "GSTIN: 32AAAAA0000A1ZB\nCGST 9.00 SGST 9.00\nTotal 118.00\n";

    @ParameterizedTest
    @CsvSource({
            "01-same-state,",
            "02-other-state-mixed-rates,",
            "03-many-lines,",
            "04-online-order-no-buyer-gstin,",
            "05-credit-note,CREDIT_OR_DEBIT_NOTE",
            "07-reverse-charge,REVERSE_CHARGE",
            "08-bill-of-supply,BILL_OF_SUPPLY",
            "09-two-invoices,MULTIPLE_INVOICES"})
    void classifiesTheSyntheticSamples(String name, UnsupportedReason expected) throws IOException {
        byte[] content = Files.readAllBytes(Path.of("samples", "synthetic", "pdfs", name + ".pdf"));
        assertThat(DocumentTypeCheck.findProblem(PdfText.read(content)).orElse(null)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "TAX INVOICE",
            "Tax Invoice/Bill of Supply/Cash Memo",
            "TAX INVOICE\nReverse Charge: No",
            "TAX INVOICE\nReverse Charge (Y/N): N",
            "TAX INVOICE\nReverse Charge Y/N : N",
            "TAX INVOICE\nWhether tax is payable under reverse charge - No",
            "TAX INVOICE\nOur bank will accept a credit note or debit note only when it is signed by the manager in person",
            "TAX INVOICE\nInvoice No: A-1 Page 1 of 1"})
    void acceptsOrdinaryInvoices(String heading) {
        assertThat(DocumentTypeCheck.findProblem(PdfText.ofPages(heading + "\n" + BODY))).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "CREDIT NOTE | CREDIT_OR_DEBIT_NOTE",
            "Debit Note (Original) | CREDIT_OR_DEBIT_NOTE",
            "Credit Note No: 17 | CREDIT_OR_DEBIT_NOTE",
            "TAX INVOICE Reverse Charge: Yes | REVERSE_CHARGE",
            "TAX INVOICE Reverse Charge (Y/N): Y | REVERSE_CHARGE",
            "TAX INVOICE Tax payable on reverse charge basis : YES | REVERSE_CHARGE",
            "BILL OF SUPPLY | BILL_OF_SUPPLY",
            "BILL OF ENTRY FOR HOME CONSUMPTION | IMPORT"})
    void refusesOtherDocuments(String heading, UnsupportedReason expected) {
        assertThat(DocumentTypeCheck.findProblem(PdfText.ofPages(heading + "\n" + BODY))).contains(expected);
    }

    @Test
    void refusesCombinedTitleWithoutGst() {
        PdfText pdf = PdfText.ofPages("Tax Invoice/Bill of Supply/Cash Memo\nGSTIN: 32AAAAA0000A1ZB\nTotal 100.00");
        assertThat(DocumentTypeCheck.findProblem(pdf)).contains(UnsupportedReason.BILL_OF_SUPPLY);
    }

    @Test
    void refusesDocumentWithoutAnyGstin() {
        PdfText pdf = PdfText.ofPages("Payment receipt\nPaid 500.00 on 05/11/2026");
        assertThat(DocumentTypeCheck.findProblem(pdf)).contains(UnsupportedReason.UNREGISTERED_SUPPLIER);
    }

    @Test
    void leavesMisprintedGstinForReview() {
        PdfText pdf = PdfText.ofPages("TAX INVOICE\nGSTIN: 32AAAAA0000A1ZX\nCGST 9.00");
        assertThat(DocumentTypeCheck.findProblem(pdf)).isEmpty();
    }

    @Test
    void acceptsOneInvoiceOverSeveralPages() {
        assertThat(severalInvoices("Invoice No: A-1 Page 1 of 2", "Invoice No: A-1 Page 2 of 2")).isFalse();
        assertThat(severalInvoices("Invoice No: A-1", "continued")).isFalse();
    }

    @Test
    void acceptsPrintedCopiesOfOneInvoice() {
        assertThat(severalInvoices("ORIGINAL Invoice No: A-1 Page 1 of 1", "DUPLICATE Invoice No: A-1 Page 1 of 1"))
                .isFalse();
    }

    @Test
    void refusesTwoInvoicesEvenWhenANumberIsUnreadable() {
        assertThat(severalInvoices("Invoice No: A-1", "Invoice No: B-2")).isTrue();
        assertThat(severalInvoices("Invoice No: A-1 Page 1 of 1", "Page 1 of 1")).isTrue();
    }

    /** A marketplace adds its delivery bill to the seller's invoice, with its own kind of number. */
    @Test
    void refusesPagesOfDifferentBusinesses() {
        String seller = "Invoice Number A-1 GSTIN 32BBBBB0000B1Z2";
        assertThat(severalInvoices(seller, "Bill of Supply Number 77 GSTIN 29CCCCC0000C1ZG")).isTrue();
        assertThat(severalInvoices(seller, "Totals GSTIN 32BBBBB0000B1Z2")).isFalse();
        assertThat(severalInvoices(seller + " Buyer 32AAAAA0000A1ZB", "Buyer 32AAAAA0000A1ZB")).isFalse();
    }

    private static boolean severalInvoices(String... pages) {
        return DocumentTypeCheck.holdsSeveralInvoices(PdfText.ofPages(pages));
    }
}
