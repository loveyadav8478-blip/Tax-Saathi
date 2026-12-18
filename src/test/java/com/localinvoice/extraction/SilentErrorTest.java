package com.localinvoice.extraction;

import static org.assertj.core.api.Assertions.assertThat;

import com.localinvoice.validation.GstRules;
import com.localinvoice.validation.InvoiceValues;
import com.localinvoice.validation.Issue;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The promise of the app: a wrong GST value is corrected or sent to a person, never marked clean.
 * Each test gives one wrong answer that a model could give, with everything else right.
 */
class SilentErrorTest {

    private static final String CLIENT = "32AAAAA0000A1ZB";

    /** Goods from Karnataka, supplied in Kerala and delivered in Tamil Nadu. IGST fits both states. */
    private static final PdfText PDF = PdfText.ofPages("""
            TAX INVOICE
            Sample Traders
            GSTIN: 29CCCCC0000C1ZG   Invoice No: ST-77
            Invoice Date: 05/11/2026
            Bill to: Demo Traders, Thrissur
            GSTIN: 32AAAAA0000A1ZB
            Place of supply: KERALA
            Place of delivery: TAMIL NADU
            1   Chair   9401   2   500.00   1,000.00   18%   IGST   180.00
            Taxable value   1,000.00
            IGST   180.00
            Total   1,180.00
            """);

    private String name = "Sample Traders";
    private String number = "ST-77";
    private String date = "05/11/2026";
    private String place = "Kerala";
    private String taxable = "1,000.00";
    private String igst = "180.00";
    private String total = "1,180.00";
    private String hsn = "9401";
    private String quantity = "2";
    private String rate = "500.00";
    private String gstRate = "18";
    private String lineTax = "180.00";

    @Test
    void rightAnswerIsClean() {
        assertThat(errors(read())).isEmpty();
    }

    @Test
    void placeOfDeliveryIsNotThePlaceOfSupply() {
        place = "Tamil Nadu";
        ExtractedInvoice invoice = read();
        assertThat(invoice.values().placeOfSupply()).isEqualTo("32");
    }

    @Test
    void missingPlaceOfSupplyIsTakenFromItsCaption() {
        place = "";
        assertThat(read().values().placeOfSupply()).isEqualTo("32");
    }

    @Test
    void missingGstRateFollowsFromTheTax() {
        gstRate = "";
        assertThat(read().values().lines().getFirst().gstRate()).isEqualByComparingTo("18");
    }

    @ParameterizedTest
    @CsvSource({"Demo Traders", "DEMO TRADERS", "'Demo Traders, Thrissur'"})
    void buyerIsNotTheSupplier(String buyer) {
        name = buyer;
        assertThat(errors(read())).contains("supplierName");
    }

    /** One wrong value at a time, each printed somewhere on the invoice. */
    @ParameterizedTest
    @CsvSource({"number, 9401", "taxable, 180.00", "igst, 1000.00", "total, '1,000.00'", "quantity, 18",
            "rate, '1,000.00'", "gstRate, 2", "lineTax, 500.00"})
    void everyOtherWrongValueIsCorrectedOrReported(String field, String wrong) {
        ExtractedInvoice right = read();
        switch (field) {
            case "number" -> number = wrong;
            case "taxable" -> taxable = wrong;
            case "igst" -> igst = wrong;
            case "total" -> total = wrong;
            case "quantity" -> quantity = wrong;
            case "rate" -> rate = wrong;
            case "gstRate" -> gstRate = wrong;
            default -> lineTax = wrong;
        }
        ExtractedInvoice invoice = read();
        boolean corrected = invoice.values().equals(right.values());
        assertThat(corrected || !errors(invoice).isEmpty()).as(field + " = " + wrong + " is marked clean").isTrue();
    }

    private ExtractedInvoice read() {
        RawInvoice.Header header = new RawInvoice.Header(name, "29CCCCC0000C1ZG", CLIENT, number, date, place, taxable,
                "", "", igst, "", "", total);
        RawInvoice.Line line = new RawInvoice.Line("Chair", hsn, quantity, rate, "1,000.00", gstRate, "", "", lineTax);
        return DisagreementResolver.resolve(PDF, CLIENT, InvoiceAssembler.assemble(PDF, header, List.of(line)));
    }

    private static List<String> errors(ExtractedInvoice invoice) {
        InvoiceValues values = invoice.values();
        List<Issue> issues = new ArrayList<>(invoice.issues());
        issues.addAll(GstRules.check(values, new GstRules.Context(CLIENT, YearMonth.of(2026, 11),
                LocalDate.of(2026, 12, 1), PDF::containsAmount), Set.of()));
        return issues.stream().filter(Issue::isError).map(Issue::field).toList();
    }
}
