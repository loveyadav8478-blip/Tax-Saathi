package com.localinvoice.validation;

import static org.assertj.core.api.Assertions.assertThat;

import com.localinvoice.validation.InvoiceValues.Amounts;
import com.localinvoice.validation.InvoiceValues.Line;
import com.localinvoice.validation.Issue.Rule;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Starts from a correct invoice and breaks one thing at a time. */
class GstRulesTest {

    private static final String CLIENT = "32AAAAA0000A1ZB";
    private static final String KERALA_SUPPLIER = "32BBBBB0000B1Z2";
    private static final String KARNATAKA_SUPPLIER = "29CCCCC0000C1ZG";
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    private static final List<Line> LOCAL_LINES = List.of(
            line("2", "100.00", "200.00", "18", "18.00", "18.00", null),
            line("1", "1000.50", "1000.50", "18", "90.05", "90.05", null));
    private static final Amounts LOCAL_AMOUNTS =
            amounts("1200.50", "108.05", "108.05", "0", "0", "0", "1416.60");
    private static final InvoiceValues LOCAL = invoice(KERALA_SUPPLIER, CLIENT, "2026-11-05", "32", LOCAL_AMOUNTS,
            LOCAL_LINES);

    @Test
    void acceptsCorrectInvoices() {
        assertThat(check(LOCAL)).isEmpty();
        assertThat(check(invoice(KARNATAKA_SUPPLIER, CLIENT, "2026-11-05", "32",
                amounts("1200.50", "0", "0", "216.09", "0", "0.41", "1417.00"),
                List.of(line("2", "100.00", "200.00", "18", null, null, "36.00"),
                        line("1", "1000.50", "1000.50", "18", null, null, "180.09"))))).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "1200.50, 108.05, 108.05, 0, 0, 0, 1416.06",
            "1200.50, 108.05, 108.05, 0, 0, 0, 1461.60",
            "1200.50, 108.05, 108.05, 0, 5.00, 0, 1416.60",
            "1200.50, 108.05, 108.05, 0, 0, -0.40, 1417.00"})
    void catchesWrongTotals(String taxable, String cgst, String sgst, String igst, String cess, String roundOff,
            String total) {
        Amounts wrong = amounts(taxable, cgst, sgst, igst, cess, roundOff, total);
        assertThat(rules(check(LOCAL.withAmounts(wrong)))).contains(Rule.TOTAL_ARITHMETIC);
    }

    @Test
    void acceptsATotalRoundedWithoutSayingSo() {
        assertThat(check(LOCAL.withAmounts(LOCAL_AMOUNTS.withTotal(new BigDecimal("1417.00"))))).isEmpty();
    }

    @Test
    void catchesASkippedItem() {
        assertThat(rules(check(withLines(LOCAL_LINES.subList(0, 1))))).containsOnly(Rule.LINES_ARITHMETIC);
    }

    @Test
    void catchesWrongItemValues() {
        assertThat(rules(check(withLines(List.of(LOCAL_LINES.get(1),
                line("2", "100.00", "200.00", "12", "18.00", "18.00", null)))))).containsExactly(Rule.LINE_TAX);
        assertThat(rules(check(withLines(List.of(LOCAL_LINES.get(1),
                line("3", "100.00", "200.00", "18", "18.00", "18.00", null)))))).containsExactly(Rule.LINE_AMOUNT);
        // The Amazon shipping row: 33.90 was read, but a discount makes it 0.
        assertThat(rules(check(withLines(List.of(LOCAL_LINES.get(0), LOCAL_LINES.get(1),
                line("1", "33.90", "33.90", "18", "0.00", "0.00", null))))))
                .contains(Rule.LINE_TAX, Rule.LINES_ARITHMETIC);
    }

    @Test
    void acceptsAPrintedDiscountAndATaxInclusiveRate() {
        List<Line> lines = List.of(line("2", "110.00", "200.00", "18", "18.00", "18.00", null),
                line("1", "1180.60", "1000.50", "18", "90.05", "90.05", null));
        GstRules.Context discountPrinted = new GstRules.Context(CLIENT, YearMonth.of(2026, 12), TODAY,
                amount -> amount.compareTo(new BigDecimal("20")) == 0);
        assertThat(GstRules.check(withLines(lines), discountPrinted, Set.of())).isEmpty();
        assertThat(rules(check(withLines(lines)))).containsExactly(Rule.LINE_AMOUNT);
    }

    @Test
    void usesRatesWhenItemsPrintNoTax() {
        List<Line> rates = List.of(line("2", "100.00", "200.00", "18", null, null, null),
                line("1", "1000.50", "1000.50", "18", null, null, null));
        assertThat(check(withLines(rates))).isEmpty();
        List<Line> wrongRate = List.of(rates.get(0), line("1", "1000.50", "1000.50", "12", null, null, null));
        assertThat(rules(check(withLines(wrongRate)))).containsExactly(Rule.LINES_ARITHMETIC);
    }

    /** A model that misses the tax and takes the value before tax as the total must not look clean. */
    @Test
    void neverAcceptsMissingTaxWithoutARate() {
        Amounts noTax = amounts("1200.50", "0", "0", "0", "0", "0", "1200.50");
        List<Line> lines = List.of(line("1", "1200.50", "1200.50", null, null, null, null));
        InvoiceValues missed = invoice(KERALA_SUPPLIER, CLIENT, "2026-11-05", "32", noTax, lines);
        assertThat(check(missed)).anyMatch(Issue::isError);
        List<Line> exempt = List.of(line("1", "1200.50", "1200.50", "0", null, null, null));
        assertThat(check(invoice(KERALA_SUPPLIER, CLIENT, "2026-11-05", "32", noTax, exempt))).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"100.00, 116.10, 0", "108.05, 108.05, 216.10"})
    void catchesImpossibleTaxTypes(String cgst, String sgst, String igst) {
        assertThat(rules(check(LOCAL.withAmounts(amounts("1200.50", cgst, sgst, igst, "0", "0", "1416.60")))))
                .contains(Rule.TAX_TYPE);
    }

    @ParameterizedTest
    @CsvSource({KERALA_SUPPLIER + ", 33", KARNATAKA_SUPPLIER + ", 32", KARNATAKA_SUPPLIER + ","})
    void catchesLocalTaxOnAnInterstateSale(String supplier, String place) {
        InvoiceValues wrong = invoice(supplier, CLIENT, "2026-11-05", place, LOCAL_AMOUNTS, LOCAL_LINES);
        assertThat(errors(check(wrong))).containsExactly(Rule.TAX_TYPE);
    }

    @ParameterizedTest
    @CsvSource({"2026-12-19", "2026-03-31", "2017-06-30"})
    void catchesUnlikelyDates(String date) {
        InvoiceValues wrong = invoice(KERALA_SUPPLIER, CLIENT, date, "32", LOCAL_AMOUNTS, LOCAL_LINES);
        assertThat(rules(check(wrong))).containsExactly(Rule.INVOICE_DATE);
    }

    @Test
    void catchesWrongParties() {
        assertThat(rules(check(LOCAL.withGstins("32BBBBB0000B1Z3", CLIENT)))).containsExactly(Rule.GSTIN_CHECKSUM);
        assertThat(rules(check(LOCAL.withGstins(KERALA_SUPPLIER, null)))).containsExactly(Rule.BUYER_IS_NOT_CLIENT);
        assertThat(rules(check(LOCAL.withGstins(CLIENT, CLIENT)))).containsExactly(Rule.BUYER_IS_NOT_CLIENT);
    }

    @Test
    void reportsEveryMissingFieldOnce() {
        InvoiceValues empty = new InvoiceValues(null, null, CLIENT, null, null, null,
                new Amounts(null, null, null, null, null, null, null), List.of());
        assertThat(GstRules.check(empty, context(), Set.of("total"))).filteredOn(Issue::isError)
                .extracting(Issue::field)
                .containsExactly("supplierGstin", "supplierName", "invoiceNumber", "invoiceDate", "taxableValue",
                        "cgst", "sgst", "igst", "lines");
    }

    private static List<Issue> check(InvoiceValues invoice) {
        return GstRules.check(invoice, context(), Set.of());
    }

    private static GstRules.Context context() {
        return new GstRules.Context(CLIENT, YearMonth.of(2026, 12), TODAY, amount -> false);
    }

    private static List<Rule> rules(List<Issue> issues) {
        return issues.stream().map(Issue::rule).toList();
    }

    private static List<Rule> errors(List<Issue> issues) {
        return issues.stream().filter(Issue::isError).map(Issue::rule).toList();
    }

    private static InvoiceValues withLines(List<Line> lines) {
        return invoice(KERALA_SUPPLIER, CLIENT, "2026-11-05", "32", LOCAL_AMOUNTS, lines);
    }

    private static InvoiceValues invoice(String supplier, String buyer, String date, String place, Amounts amounts,
            List<Line> lines) {
        return new InvoiceValues(supplier, "Shop", buyer, "A-17", LocalDate.parse(date), place, amounts, lines);
    }

    private static Amounts amounts(String... values) {
        return new Amounts(number(values[0]), number(values[1]), number(values[2]), number(values[3]),
                number(values[4]), number(values[5]), number(values[6]));
    }

    private static Line line(String quantity, String rate, String taxable, String gstRate, String cgst, String sgst,
            String igst) {
        return new Line("Item", "8544", number(quantity), number(rate), number(taxable), number(gstRate), number(cgst),
                number(sgst), number(igst));
    }

    private static BigDecimal number(String value) {
        return value == null ? null : new BigDecimal(value);
    }
}
