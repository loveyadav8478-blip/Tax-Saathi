package com.localinvoice.extraction;

import static org.assertj.core.api.Assertions.assertThat;

import com.localinvoice.validation.Issue;
import com.localinvoice.validation.Issue.Rule;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class InvoiceAssemblerTest {

    private static final PdfText SAME_STATE = PdfText.ofPages("""
            TAX INVOICE
            Sample Shop Invoice No: A-17 Date: 05/11/2026
            GSTIN: 32BBBBB0000B1Z2 Place of supply: Kerala (32)
            1 LED light 9405 2 100.00 200.00 9% CGST 18.00
            9% SGST 18.00
            2 Copper wire 8544 1 1,000.50 1,000.50 9% CGST 90.05
            9% SGST 90.05
            Grand total Rs. 1,416.60
            """);
    private static final PdfText OTHER_STATE = PdfText.ofPages("""
            TAX INVOICE Sample Shop Invoice No: B-2 Date: 05/11/2026 GSTIN: 29CCCCC0000C1ZG
            1 Cable 8544 1 253.39 253.39 18% IGST 45.61
            Taxable value 253.39 IGST 45.61 Round off -0.40 Total 298.60
            """);

    @Test
    void readsPrintedValuesAndAddsUpTotalsThatAreNotPrinted() {
        ExtractedInvoice invoice = InvoiceAssembler.assemble(SAME_STATE,
                header("Sample Shop", "32BBBBB0000B1Z2", "A-17", "05/11/2026", "Kerala (32)", "", "", "", "", "",
                        "Rs. 1,416.60"),
                List.of(line("LED light", "9405", "2", "100.00", "200.00", "9%", "18.00", "18.00", ""),
                        line("Copper wire", "8544", "1", "1,000.50", "1,000.50", "9", "90.05", "90.05", "")));
        assertThat(invoice.issues()).isEmpty();
        assertThat(invoice.values().invoiceDate()).isEqualTo(LocalDate.of(2026, 11, 5));
        assertThat(invoice.values().financialYear()).isEqualTo("2026-27");
        assertThat(invoice.values().placeOfSupply()).isEqualTo("32");
        assertThat(invoice.values().amounts().total()).isEqualTo("1416.60");
        assertThat(invoice.values().amounts().taxableValue()).isEqualTo("1200.50");
        assertThat(invoice.values().amounts().cgst()).isEqualTo("108.05");
        assertThat(invoice.values().amounts().igst()).isEqualTo("0.00");
        assertThat(invoice.values().lines().getFirst().gstRate()).isEqualByComparingTo("18");
    }

    @Test
    void ignoresATaxTheInvoiceNeverMentions() {
        ExtractedInvoice invoice = InvoiceAssembler.assemble(OTHER_STATE,
                header("Sample Shop", "29CCCCC0000C1ZG", "B-2", "05/11/2026", "", "253.39", "45.61", "45.61", "45.61",
                        "-0.40", "298.60"),
                List.of(line("Cable", "8544", "1", "253.39", "253.39", "18%", "45.61", "", "45.61")));
        assertThat(invoice.issues()).isEmpty();
        assertThat(invoice.values().amounts().cgst()).isEqualTo("0.00");
        assertThat(invoice.values().amounts().sgst()).isEqualTo("0.00");
        assertThat(invoice.values().amounts().igst()).isEqualTo("45.61");
        assertThat(invoice.values().amounts().roundOff()).isEqualTo("-0.40");
        assertThat(invoice.values().lines().getFirst().cgst()).isNull();
        assertThat(invoice.values().lines().getFirst().gstRate()).isEqualByComparingTo("18");
    }

    @Test
    void movesTheOnlyTaxToItsOwnField() {
        ExtractedInvoice invoice = InvoiceAssembler.assemble(OTHER_STATE,
                header("Sample Shop", "29CCCCC0000C1ZG", "B-2", "05/11/2026", "", "253.39", "45.61", "", "",
                        "-0.40", "298.60"),
                List.of(line("Cable", "8544", "1", "253.39", "253.39", "18", "45.61", "", "")));
        assertThat(invoice.values().amounts().cgst()).isEqualTo("0.00");
        assertThat(invoice.values().amounts().igst()).isEqualTo("45.61");
        assertThat(invoice.values().lines().getFirst().igst()).isEqualTo("45.61");
    }

    @Test
    void rejectsEveryInventedValue() {
        ExtractedInvoice invoice = InvoiceAssembler.assemble(OTHER_STATE,
                header("Other Shop", "32BBBBB0000B1Z2", "B-3", "06/11/2026", "", "253.40", "", "", "45.61", "",
                        "299.00"),
                List.of(line("Cable", "8544", "1", "253.39", "999.99", "18", "", "", "45.61")));
        assertThat(invoice.values().supplierName()).isNull();
        assertThat(invoice.values().supplierGstin()).isNull();
        assertThat(invoice.values().invoiceNumber()).isNull();
        assertThat(invoice.values().invoiceDate()).isNull();
        assertThat(invoice.values().amounts().total()).isNull();
        assertThat(invoice.values().amounts().taxableValue()).isNull();
        assertThat(invoice.issues()).allMatch(issue -> issue.rule() == Rule.NOT_IN_DOCUMENT)
                .extracting(Issue::field)
                .containsExactlyInAnyOrder("supplierName", "supplierGstin", "invoiceNumber", "invoiceDate",
                        "taxableValue", "total", "lines[1].taxableValue");
    }

    @Test
    void skipsRowsWithoutAmounts() {
        ExtractedInvoice invoice = InvoiceAssembler.assemble(OTHER_STATE,
                header("", "", "", "", "", "", "", "", "", "", ""),
                List.of(line("Only a heading", "", "", "", "", "", "", "", "")));
        assertThat(invoice.values().lines()).isEmpty();
        assertThat(invoice.issues()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"Rs. 1,23,456.50 | 123456.50", "Rs.560.50 | 560.50", "-Rs.25.00 | -25.00", "-₹25.00 | -25.00", "₹-25.00 | -25.00",
            "(0.40) | -0.40", "500/- | 500", ".50 | 0.50", "18% | 18"})
    void readsAmounts(String printed, BigDecimal expected) {
        assertThat(PrintedValue.amount(printed)).hasValueSatisfying(
                value -> assertThat(value).isEqualByComparingTo(expected));
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "0.76 5.00", "-"})
    void refusesUnclearAmounts(String printed) {
        assertThat(PrintedValue.amount(printed)).isEmpty();
    }

    @Test
    void doesNotGlueTheCustomerToTheSeller() {
        PdfText pdf = PdfText.ofPages("Sold By :   Billing Address :\nSample Shop   A. Customer\nGSTIN 32BBBBB0000B1Z2");
        assertThat(pdf.containsPhrase("Sample Shop")).isTrue();
        assertThat(pdf.containsPhrase("Sample Shop A. Customer")).isFalse();
        assertThat(pdf.containsPhrase("Sample Sho")).isFalse();
        assertThat(PdfText.ofPages("Sample\nShop Ltd").containsPhrase("sample shop ltd")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Desk calendar 2027", "Desk calendar"})
    void doesNotTakeAnHsnCodeFromTheDescription(String description) {
        PdfText pdf = PdfText.ofPages("TAX INVOICE CGST\n1   Desk calendar 2027   4910   25   84.30   2,107.50");
        ExtractedInvoice invoice = InvoiceAssembler.assemble(pdf, header("", "", "", "", "", "", "", "", "", "", ""),
                List.of(line(description, "2027", "25", "84.30", "2,107.50", "", "", "", "")));
        assertThat(invoice.issues()).singleElement().matches(Issue::isError)
                .extracting(Issue::field).isEqualTo("lines[1].hsnSac");
    }

    @ParameterizedTest
    @CsvSource({"TOTAL:, 0", "Grand Total, 0", "Sub-total, 0", "Five Hundred Sixty Point Five only, 0",
            "Total station tripod, 1", "Read only memory, 1"})
    void dropsTotalsButKeepsItems(String description, int lines) {
        PdfText pdf = PdfText.ofPages("TAX INVOICE CGST\n" + description + "   1   10.00   10.00");
        ExtractedInvoice invoice = InvoiceAssembler.assemble(pdf, header("", "", "", "", "", "", "", "", "", "", ""),
                List.of(line(description, "", "1", "10.00", "10.00", "", "", "", "")));
        assertThat(invoice.values().lines()).hasSize(lines);
    }

    @Test
    void movesTheOnlyTaxToIgstEvenWhenIgstIsZero() {
        PdfText pdf = PdfText.ofPages("TAX INVOICE IGST\nChair   1   100.00   100.00   18   18.00");
        ExtractedInvoice invoice = InvoiceAssembler.assemble(pdf, header("", "", "", "", "", "", "", "", "", "", ""),
                List.of(line("Chair", "", "1", "100.00", "100.00", "18", "18.00", "0.00", "0.00")));
        assertThat(invoice.values().lines().getFirst().igst()).isEqualTo("18.00");
    }

    @Test
    void readsPrintedCopiesOnce() {
        String page = "TAX INVOICE\nInvoice No: A-1\nTotal 10.00\n";
        assertThat(InvoiceReader.withoutCopies(List.of("(ORIGINAL FOR RECIPIENT)\n" + page,
                "(DUPLICATE FOR TRANSPORTER)\n" + page, "(TRIPLICATE FOR SUPPLIER)\n" + page))).hasSize(1);
        assertThat(InvoiceReader.withoutCopies(List.of(page, "Item 34 5.00", "Item 35 6.00"))).hasSize(3);
    }

    private static RawInvoice.Header header(String name, String gstin, String number, String date, String place,
            String taxable, String cgst, String sgst, String igst, String roundOff, String total) {
        return new RawInvoice.Header(name, gstin, "", number, date, place, taxable, cgst, sgst, igst, "", roundOff,
                total);
    }

    private static RawInvoice.Line line(String description, String hsn, String quantity, String rate, String taxable,
            String gstRate, String cgst, String sgst, String igst) {
        return new RawInvoice.Line(description, hsn, quantity, rate, taxable, gstRate, cgst, sgst, igst);
    }
}
