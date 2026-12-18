package com.localinvoice.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.localinvoice.evaluation.Comparison.Check;
import com.localinvoice.evaluation.Score.Share;
import com.localinvoice.validation.InvoiceValues;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ComparisonTest {

    private static final InvoiceLabel.Line CHAIR = label("Office chair, mesh back", "9401", "100.00");
    private static final InvoiceLabel.Line DESK = label("Desk", "9403", "200.00");
    private static final InvoiceLabel.Line LAMP = label("Lamp", "9405", "300.00");

    @Test
    void acceptsTheSameValuesWrittenDifferently() {
        InvoiceLabel label = invoice("A/1 2", "100", "18.0", null, List.of(CHAIR));
        InvoiceValues found = values("a/12", "100.00", "18.00", "0.00",
                List.of(found("OFFICE CHAIR mesh back", "9401", "100")));
        assertThat(wrong(label, found)).isEmpty();
    }

    @Test
    void findsEveryWrongField() {
        InvoiceLabel label = invoice("A1", "100", "18", null, List.of(CHAIR));
        InvoiceValues found = values("A7", null, "0", "18", List.of(found("Office chair, mesh back", null, "100.01")));
        assertThat(wrong(label, found)).containsExactly("invoiceNumber", "taxableValue", "cgst", "igst",
                "item hsnSac", "item taxableValue");
    }

    @Test
    void missedItemDoesNotSpoilTheLaterOnes() {
        List<Check> checks = Comparison.compare(invoice("A1", "1", "0", null, List.of(CHAIR, DESK, LAMP)),
                values("A1", "1", "0", null, List.of(found("Office chair, mesh back", "9401", "100"),
                        found("Lamp", "9405", "300"))));
        List<Check> wrong = checks.stream().filter(check -> !check.correct()).toList();
        assertThat(wrong).hasSize(9).allMatch(check -> check.field().equals("missed item") && check.lineNumber() == 2);
        assertThat(checks).hasSize(13 + 27);
    }

    @Test
    void inventedItemCountsAgainstTheModel() {
        List<Check> checks = Comparison.compare(invoice("A1", "1", "0", null, List.of(CHAIR)),
                values("A1", "1", "0", null, List.of(found("Office chair, mesh back", "9401", "100"),
                        found("TOTAL", null, "100"))));
        assertThat(checks).filteredOn(check -> !check.correct()).hasSize(9)
                .allMatch(check -> check.field().equals("invented item"));
    }

    @ParameterizedTest
    @CsvSource({"Sample Shop Pvt. Ltd., SAMPLE SHOP PVT LTD, true", "Sample Shop, Sample Shop A. Customer, false",
            "Cable 1.5 m, Cable 2.5 m, false", "a b c d e, a b c d x, true", "a b c d e, a b c x y, false",
            "Shop, , false", ", , true"})
    void comparesNamesByTheirWords(String expected, String found, boolean correct) {
        Check check = Comparison.compare(named(expected), new InvoiceValues(null, found, null, null, null, null,
                new InvoiceValues.Amounts(null, null, null, null, null, null, null), List.of())).get(1);
        assertThat(check.field()).isEqualTo("supplierName");
        assertThat(check.correct()).isEqualTo(correct);
    }

    /** Known values of the one-sided 95% Clopper-Pearson limit. */
    @ParameterizedTest
    @CsvSource({"0, 10, 0.2589", "0, 50, 0.0582", "0, 149, 0.0199", "1, 50, 0.0914", "5, 5, 1", "0, 0, 1"})
    void saysHowHighTheRateCanBe(long errors, long invoices, double highest) {
        assertThat(Score.highestLikelyRate(new Share(errors, invoices))).isCloseTo(highest, within(0.0002));
    }

    private static List<String> wrong(InvoiceLabel label, InvoiceValues found) {
        return Comparison.compare(label, found).stream().filter(check -> !check.correct()).map(Check::field).toList();
    }

    private static InvoiceLabel named(String supplier) {
        return new InvoiceLabel(true, null, null, supplier, null, null, null, null, null, null, null, null, null,
                null, null, List.of());
    }

    private static InvoiceLabel invoice(String number, String taxable, String cgst, String igst,
            List<InvoiceLabel.Line> lines) {
        return new InvoiceLabel(true, null, "32BBBBB0000B1Z2", "Sample", null, number, LocalDate.of(2026, 12, 1),
                "32", amount(taxable), amount(cgst), null, amount(igst), null, null, amount("118"), lines);
    }

    private static InvoiceValues values(String number, String taxable, String cgst, String igst,
            List<InvoiceValues.Line> lines) {
        return new InvoiceValues("32BBBBB0000B1Z2", "Sample", null, number, LocalDate.of(2026, 12, 1), "32",
                new InvoiceValues.Amounts(amount(taxable), amount(cgst), null, amount(igst), null, null,
                        amount("118.00")), lines);
    }

    private static InvoiceLabel.Line label(String description, String hsn, String taxable) {
        return new InvoiceLabel.Line(description, hsn, amount("1"), null, amount(taxable), amount("18"), null, null,
                null, null);
    }

    private static InvoiceValues.Line found(String description, String hsn, String taxable) {
        return new InvoiceValues.Line(description, hsn, amount("1.000"), null, amount(taxable), amount("18.00"),
                amount("0.00"), null, null);
    }

    private static BigDecimal amount(String value) {
        return value == null ? null : new BigDecimal(value);
    }
}
