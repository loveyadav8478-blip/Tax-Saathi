package com.localinvoice.extraction;

import static org.assertj.core.api.Assertions.assertThat;

import com.localinvoice.validation.InvoiceValues;
import com.localinvoice.validation.InvoiceValues.Amounts;
import com.localinvoice.validation.InvoiceValues.Line;
import com.localinvoice.validation.Issue;
import com.localinvoice.validation.Issue.Rule;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DisagreementResolverTest {

    private static final String CLIENT = "32AAAAA0000A1ZB";
    private static final String SUPPLIER = "29CCCCC0000C1ZG";
    private static final PdfText PDF = PdfText.ofPages("""
            TAX INVOICE
            Order Date: 01/11/2026 Invoice No: B-2/26 Invoice Date: 05/11/2026
            Seller GSTIN 29CCCCC0000C1ZG Buyer GSTIN 32AAAAA0000A1ZB
            Cable 1 253.39 253.39 18% 45.61
            Taxable 253.39 IGST 45.61 Round off -0.40 Total 298.60
            """);
    private static final Amounts RIGHT = amounts("253.39", "45.61", "-0.40", "298.60");

    @Test
    void leavesCorrectValuesAlone() {
        ExtractedInvoice result = resolve(PDF, SUPPLIER, "B-2/26", "2026-11-05", RIGHT);
        assertThat(result.issues()).isEmpty();
        assertThat(result.values().amounts()).isEqualTo(RIGHT);
        assertThat(result.values().buyerGstin()).isEqualTo(CLIENT);
    }

    @ParameterizedTest
    @CsvSource({CLIENT, ","})
    void takesTheOtherGstinAsTheSupplier(String read) {
        ExtractedInvoice result = resolve(PDF, read, "B-2/26", "2026-11-05", RIGHT);
        assertThat(result.values().supplierGstin()).isEqualTo(SUPPLIER);
        assertThat(result.issues()).extracting(Issue::rule).containsExactly(Rule.CORRECTED_BY_RULE);
    }

    @Test
    void doesNotChooseBetweenSeveralSuppliers() {
        PdfText pdf = PdfText.ofPages(PDF.text() + "Transporter GSTIN 32BBBBB0000B1Z2");
        ExtractedInvoice result = resolve(pdf, SUPPLIER, "B-2/26", "2026-11-05", RIGHT);
        assertThat(result.issues()).singleElement().satisfies(issue -> {
            assertThat(issue.isError()).isTrue();
            assertThat(issue.field()).isEqualTo("supplierGstin");
        });
    }

    @ParameterizedTest
    @CsvSource({"253.39, 45.61, 0.40, 298.60", "253.39, 45.61, 0, 298.60", "45.61, 45.61, -0.40, 298.60",
            ", 45.61, -0.40, 298.60", "253.39, 0, -0.40, 298.60", "253.39, 45.61, -0.40, 45.61",
            "253.39, 45.61, -0.40,"})
    void letsArithmeticCorrectOneWrongAmount(String taxable, String igst, String roundOff, String total) {
        ExtractedInvoice result = resolve(PDF, SUPPLIER, "B-2/26", "2026-11-05",
                amounts(taxable, igst, roundOff, total));
        assertThat(result.values().amounts()).usingRecursiveComparison().isEqualTo(RIGHT);
        assertThat(result.issues()).hasSize(1).allMatch(issue -> issue.rule() == Rule.CORRECTED_BY_RULE);
    }

    /** With the tax missing everywhere, 253.39 adds up as a total. It must not replace the real one. */
    @Test
    void neverLowersTheTotalToTheValueBeforeTax() {
        Line withoutTax = new Line("Cable", null, null, null, number("253.39"), null, null, null, null);
        Amounts missedTax = amounts("253.39", "0", "0", "298.60");
        InvoiceValues values = new InvoiceValues(SUPPLIER, "Shop", CLIENT, "B-2/26", LocalDate.of(2026, 11, 5), "32",
                missedTax, List.of(withoutTax));
        ExtractedInvoice result = DisagreementResolver.resolve(PDF, CLIENT, new ExtractedInvoice(values, List.of()));
        assertThat(result.values().amounts()).isEqualTo(missedTax);
    }

    /** Answers Phi-4 Mini really gave for an invoice with this layout and free delivery. */
    @ParameterizedTest
    @CsvSource({"475.00, 33.90", "560.50, 0.00"})
    void repairsAMarketplaceInvoice(String lampValue, String shippingValue) {
        PdfText pdf = PdfText.ofPages("""
                Tax Invoice/Bill of Supply/Cash Memo
                Sold By :   Billing Address :
                Sample Shop   A. Customer
                GST Registration No: 32BBBBB0000B1Z2   Invoice Number : SHP1-20455
                Order Date: 10.09.2026   Invoice Date : 11.09.2026
                1   Desk lamp   Rs.500.00 -Rs.25.00   1   Rs.475.00   9%   CGST   Rs.42.75   Rs.560.50
                9%   SGST   Rs.42.75
                Shipping Charges   Rs.33.90 -Rs.33.90   Rs.0.00   9%   CGST   Rs.0.00   Rs.0.00
                9%   SGST   Rs.0.00
                TOTAL:   Rs.85.50   Rs.560.50
                """);
        RawInvoice.Header header = new RawInvoice.Header("Sample Shop", "", "", "SHP1-20455", "11.09.2026", "",
                "475.00", "", "42.75", "", "", "", "560.50");
        List<RawInvoice.Line> lines = List.of(
                new RawInvoice.Line("Desk lamp", "", "1", "475.00", lampValue, "9", "42.75", "42.75", "0.00"),
                new RawInvoice.Line("Shipping Charges", "", "1", "33.90", shippingValue, "9", "0.00", "0.00", "0.00"),
                new RawInvoice.Line("TOTAL:", "", "1", "85.50", "560.50", "9", "42.75", "42.75", "0.00"));
        ExtractedInvoice result = DisagreementResolver.resolve(pdf, CLIENT,
                InvoiceAssembler.assemble(pdf, header, lines));
        assertThat(result.issues()).noneMatch(Issue::isError);
        assertThat(result.values().supplierGstin()).isEqualTo("32BBBBB0000B1Z2");
        assertThat(result.values().amounts().taxableValue()).isEqualTo("475.00");
        assertThat(result.values().amounts().cgst()).isEqualTo("42.75");
        assertThat(result.values().lines()).hasSize(2);
        assertThat(result.values().lines().get(1).taxableValue()).isEqualTo("0.00");
        assertThat(result.values().lines().get(1).gstRate()).isEqualByComparingTo("18");
    }

    @ParameterizedTest
    @CsvSource({"Sold By :   Billing Address :, Sample Shop   A. Customer",
            "Terms, Sold by: Sample Shop", "Sold by: Sample Shop   Page 1, Street 5"})
    void takesTheNameAfterSoldBy(String firstLine, String secondLine) {
        PdfText pdf = PdfText.ofPages(firstLine + "\n" + secondLine + "\nStreet 5, Kochi\n" + PDF.text());
        for (String read : new String[] {"Sample Shop A. Customer", "Street 5, Kochi", null}) {
            ExtractedInvoice result = DisagreementResolver.resolve(pdf, CLIENT, new ExtractedInvoice(
                    resolve(PDF, SUPPLIER, "B-2/26", "2026-11-05", RIGHT).values().withSupplierName(read), List.of()));
            assertThat(result.values().supplierName()).isEqualTo("Sample Shop");
        }
    }

    /** Layout of a Meesho invoice: the model took the discount for the taxable value. */
    @Test
    void repairsTheOnlyItemFromTheTotals() {
        PdfText pdf = PdfText.ofPages("""
                Tax Invoice
                Invoice Number A-7 Invoice Date 12-10-2026
                1   Book   490199   1   Rs.130.00 Rs.20.00   Rs.110.00   IGST @0.0% :Rs.0.00   Rs.110.00
                Sold by: SAMPLE SELLER
                Road 1, Delhi, 32BBBBB0000B1Z2
                """);
        RawInvoice.Header header = new RawInvoice.Header("SAMPLE SELLER", "32BBBBB0000B1Z2", "", "A-7", "12-10-2026",
                "", "110.00", "", "", "0.00", "", "", "110.00");
        ExtractedInvoice result = DisagreementResolver.resolve(pdf, CLIENT, InvoiceAssembler.assemble(pdf, header,
                List.of(new RawInvoice.Line("Book", "490199", "1", "130.00", "20.00", "0.0", "", "", "110.00"))));
        assertThat(result.values().lines().getFirst().taxableValue()).isEqualTo("110.00");
        assertThat(result.values().lines().getFirst().igst()).isEqualTo("0.00");
        assertThat(result.issues()).noneMatch(Issue::isError);
    }

    @Test
    void givesACodeFromTheFootnoteToTheOnlyItemWithoutOne() {
        ExtractedInvoice result = readItems("(1) Service Accounting Code: 998319", item(null));
        assertThat(result.values().lines().getFirst().hsnSac()).isEqualTo("998319");
        assertThat(result.issues()).filteredOn(issue -> issue.field().equals("lines[1].hsnSac"))
                .singleElement().matches(issue -> !issue.isError());
    }

    @Test
    void asksAPersonWhenAPrintedCodeHasNoClearItem() {
        assertThat(readItems("HSN:8517", item(null), item(null)).issues()).anyMatch(
                issue -> issue.isError() && issue.field().equals("lines"));
        assertThat(readItems("HSN:8517", item("9999")).issues()).anyMatch(
                issue -> issue.isError() && issue.field().equals("lines"));
        assertThat(readItems("HSN:8517", item("8517"), item(null)).issues()).noneMatch(
                issue -> issue.field().startsWith("lines"));
    }

    private static ExtractedInvoice readItems(String text, Line... lines) {
        InvoiceValues read = new InvoiceValues(null, "S", null, null, null, null, amounts("1.00", "0.00", "0.00", "1.00"),
                List.of(lines));
        return DisagreementResolver.resolve(PdfText.ofPages(text), CLIENT, new ExtractedInvoice(read, List.of()));
    }

    private static Line item(String code) {
        return new Line("x", code, null, null, null, null, null, null, null);
    }

    /** Two items could each be the wrong one, so nothing is changed. */
    @Test
    void doesNotGuessWhichOfTwoItemsIsWrong() {
        PdfText pdf = PdfText.ofPages("IGST 10.00 20.00 40.00 50.00 60.00 0.00 GSTIN 32BBBBB0000B1Z2");
        Amounts amounts = amounts("60.00", "0.00", "0.00", "60.00");
        List<Line> lines = List.of(untaxed("10.00"), untaxed("10.00"));
        InvoiceValues read = new InvoiceValues("32BBBBB0000B1Z2", "S", null, null, null, null, amounts, lines);
        assertThat(DisagreementResolver.resolve(pdf, CLIENT, new ExtractedInvoice(read, List.of())).values().lines())
                .isEqualTo(lines);
    }

    private static Line untaxed(String value) {
        return new Line("x", null, null, null, new BigDecimal(value), BigDecimal.ZERO, null, null, null);
    }

    @ParameterizedTest
    @CsvSource({"B-2", "2/26", "26"})
    void catchesPartOfAnInvoiceNumber(String number) {
        ExtractedInvoice result = resolve(PDF, SUPPLIER, number, "2026-11-05", RIGHT);
        assertThat(result.issues()).singleElement().matches(Issue::isError)
                .extracting(Issue::field).isEqualTo("invoiceNumber");
    }

    @Test
    void catchesTheOrderDate() {
        ExtractedInvoice result = resolve(PDF, SUPPLIER, "B-2/26", "2026-11-01", RIGHT);
        assertThat(result.issues()).singleElement().matches(Issue::isError)
                .extracting(Issue::field).isEqualTo("invoiceDate");
    }

    /** Tally prints the captions on one line and the values on the next. */
    @Test
    void onlyNotesValuesThatHaveNoCaptionBesideThem() {
        PdfText pdf = PdfText.ofPages(PDF.text().replace("Invoice No: B-2/26 Invoice Date: 05/11/2026",
                "Invoice No. Dated\nB-2/26 5-Nov-26"));
        ExtractedInvoice result = resolve(pdf, SUPPLIER, "B-2/26", "2026-11-05", RIGHT);
        assertThat(result.issues()).hasSize(2).noneMatch(Issue::isError);
    }

    private static ExtractedInvoice resolve(PdfText pdf, String supplier, String number, String date, Amounts amounts) {
        Line line = new Line("Cable", null, number("1"), number("253.39"), number("253.39"), number("18"), null, null,
                number("45.61"));
        InvoiceValues values = new InvoiceValues(supplier, "Shop", null, number, LocalDate.parse(date), "32", amounts,
                List.of(line));
        return DisagreementResolver.resolve(pdf, CLIENT, new ExtractedInvoice(values, List.of()));
    }

    private static Amounts amounts(String taxable, String igst, String roundOff, String total) {
        BigDecimal zero = new BigDecimal("0.00");
        return new Amounts(number(taxable), zero, zero, number(igst), zero, number(roundOff), number(total));
    }

    private static BigDecimal number(String value) {
        return value == null ? null : new BigDecimal(value);
    }
}
