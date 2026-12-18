package com.localinvoice.validation;

import static com.localinvoice.validation.Issue.error;
import static com.localinvoice.validation.Issue.warning;

import com.localinvoice.validation.Issue.Rule;
import com.localinvoice.validation.InvoiceValues.Amounts;
import com.localinvoice.validation.InvoiceValues.Line;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Every check that needs only the invoice's own values and its place in the books. All rules run,
 * so a reviewer sees every problem at once. When a rule cannot be sure, it flags and never fixes.
 */
public final class GstRules {

    private static final LocalDate GST_START = LocalDate.of(2017, 7, 1);

    /**
     * @param amountIsPrinted whether a number appears in the document, used to recognise a discount
     */
    public record Context(String clientGstin, YearMonth period, LocalDate today, Predicate<BigDecimal> amountIsPrinted) {
    }

    private final InvoiceValues invoice;
    private final Context context;
    private final Set<String> alreadyReported;
    private final List<Issue> issues = new ArrayList<>();

    private GstRules(InvoiceValues invoice, Context context, Set<String> alreadyReported) {
        this.invoice = invoice;
        this.context = context;
        this.alreadyReported = alreadyReported;
    }

    /**
     * @param alreadyReported fields with a known problem, which are not also reported as missing
     */
    public static List<Issue> check(InvoiceValues invoice, Context context, Set<String> alreadyReported) {
        GstRules rules = new GstRules(invoice, context, alreadyReported);
        rules.checkRequiredFields();
        rules.checkGstins();
        rules.checkDate();
        rules.checkTotals();
        rules.checkTaxType();
        rules.checkLines();
        return rules.issues;
    }

    private void checkRequiredFields() {
        Amounts amounts = invoice.amounts();
        require("supplierGstin", invoice.supplierGstin());
        require("supplierName", invoice.supplierName());
        require("invoiceNumber", invoice.invoiceNumber());
        require("invoiceDate", invoice.invoiceDate());
        require("taxableValue", amounts.taxableValue());
        require("cgst", amounts.cgst());
        require("sgst", amounts.sgst());
        require("igst", amounts.igst());
        require("total", amounts.total());
        if (invoice.lines().isEmpty()) {
            issues.add(error(Rule.MISSING_VALUE, "lines", "at least one item", null));
        }
        if (invoice.placeOfSupply() == null && !alreadyReported.contains("placeOfSupply")) {
            issues.add(warning(Rule.MISSING_VALUE, "placeOfSupply", "a value", null));
        }
    }

    private void require(String field, Object value) {
        if (value == null && !alreadyReported.contains(field)) {
            issues.add(error(Rule.MISSING_VALUE, field, "a value", null));
        }
    }

    private void checkGstins() {
        String supplier = invoice.supplierGstin();
        if (supplier != null && !Gstin.isValid(supplier)) {
            issues.add(error(Rule.GSTIN_CHECKSUM, "supplierGstin", "a GSTIN with a correct check character", supplier));
        }
        if (context.clientGstin().equals(supplier)) {
            issues.add(error(Rule.BUYER_IS_NOT_CLIENT, "supplierGstin",
                    "another business, because " + supplier + " is the client", supplier));
        }
        if (!context.clientGstin().equals(invoice.buyerGstin())) {
            issues.add(error(Rule.BUYER_IS_NOT_CLIENT, "buyerGstin", "the client's GSTIN " + context.clientGstin(),
                    invoice.buyerGstin() == null ? "none" : invoice.buyerGstin()));
        }
    }

    private void checkDate() {
        LocalDate date = invoice.invoiceDate();
        if (date == null) {
            return;
        }
        if (date.isAfter(context.today())) {
            issues.add(error(Rule.INVOICE_DATE, "invoiceDate", "a date that is not in the future", date));
            return;
        }
        if (date.isBefore(GST_START)) {
            issues.add(error(Rule.INVOICE_DATE, "invoiceDate", "a date after GST began", date));
            return;
        }
        String expectedYear = FinancialYear.of(context.period());
        if (!expectedYear.equals(invoice.financialYear())) {
            issues.add(error(Rule.INVOICE_DATE, "invoiceDate", "a date in the financial year " + expectedYear, date));
        }
    }

    private void checkTotals() {
        Amounts amounts = invoice.amounts();
        BigDecimal sum = amounts.sumBeforeRounding();
        if (sum != null && amounts.total() != null) {
            if (amounts.total().signum() <= 0) {
                issues.add(error(Rule.TOTAL_ARITHMETIC, "total", "more than zero", amounts.total()));
            } else if (!Arithmetic.totalFits(amounts)) {
                BigDecimal rounded = amounts.roundOff() == null ? sum : sum.add(amounts.roundOff());
                issues.add(error(Rule.TOTAL_ARITHMETIC, "total",
                        rounded + ", the sum of taxable value, taxes, cess and round-off", amounts.total()));
            }
        }
        compareWithLines("taxableValue", amounts.taxableValue(), InvoiceValues.sumOf(invoice.lines(), Line::taxableValue));
        compareWithLines("cgst", amounts.cgst(), InvoiceValues.sumOf(invoice.lines(), Line::cgst));
        compareWithLines("sgst", amounts.sgst(), InvoiceValues.sumOf(invoice.lines(), Line::sgst));
        compareWithLines("igst", amounts.igst(), InvoiceValues.sumOf(invoice.lines(), Line::igst));
        checkTaxFromRates();
    }

    private void compareWithLines(String field, BigDecimal stated, BigDecimal sumOfLines) {
        if (stated == null || sumOfLines == null) {
            return;
        }
        if (!Arithmetic.sumFits(sumOfLines, stated, invoice.lines().size())) {
            issues.add(error(Rule.LINES_ARITHMETIC, field, sumOfLines + ", the sum of the items", stated));
        }
    }

    /** Covers invoices that print a rate on each line but the tax only as a total. */
    private void checkTaxFromRates() {
        if (InvoiceValues.sumOf(invoice.lines(), Line::tax) != null) {
            return;
        }
        Amounts amounts = invoice.amounts();
        if (invoice.lines().isEmpty() || amounts.cgst() == null || amounts.sgst() == null || amounts.igst() == null) {
            return;
        }
        BigDecimal stated = amounts.cgst().add(amounts.sgst()).add(amounts.igst());
        BigDecimal expected = InvoiceValues.sumOf(invoice.lines(), line ->
                line.gstRate() == null || line.taxableValue() == null
                        ? null : Arithmetic.percentOf(line.gstRate(), line.taxableValue()));
        if (expected == null && stated.signum() == 0) {
            issues.add(error(Rule.TAX_UNEXPLAINED, "tax", "a GST rate that shows why no tax is charged", stated));
        } else if (expected == null) {
            issues.add(warning(Rule.TAX_UNEXPLAINED, "lines", "a GST rate or tax amount on every item", null));
        } else if (!Arithmetic.sumFits(expected, stated, invoice.lines().size())) {
            issues.add(error(Rule.LINES_ARITHMETIC, "tax", expected + ", the tax on the items at their rates", stated));
        }
    }

    private void checkTaxType() {
        Amounts amounts = invoice.amounts();
        if (amounts.cgst() == null || amounts.sgst() == null || amounts.igst() == null) {
            return;
        }
        if (!Arithmetic.isNearlyEqual(amounts.cgst(), amounts.sgst())) {
            issues.add(error(Rule.TAX_TYPE, "sgst", amounts.cgst() + ", the same as CGST", amounts.sgst()));
        }
        boolean hasCgst = amounts.cgst().signum() != 0 || amounts.sgst().signum() != 0;
        boolean hasIgst = amounts.igst().signum() != 0;
        if (hasCgst && hasIgst) {
            issues.add(error(Rule.TAX_TYPE, "igst", "either CGST with SGST, or IGST, but not both", amounts.igst()));
            return;
        }
        checkTaxTypeAgainstStates(hasCgst, hasIgst);
    }

    /** Without a printed place of supply, the goods normally go to the client's own state. */
    private void checkTaxTypeAgainstStates(boolean hasCgst, boolean hasIgst) {
        if (!Gstin.isValid(invoice.supplierGstin())) {
            return;
        }
        String supplierState = Gstin.stateCode(invoice.supplierGstin());
        String place = invoice.placeOfSupply();
        if (place == null) {
            if (!context.clientGstin().equals(invoice.buyerGstin())) {
                return;
            }
            place = Gstin.stateCode(context.clientGstin());
        }
        boolean sameState = supplierState.equals(place);
        if (sameState && hasIgst) {
            issues.add(error(Rule.TAX_TYPE, "igst", "CGST and SGST, because supplier and place of supply are both in state "
                    + place, invoice.amounts().igst()));
        }
        if (!sameState && hasCgst) {
            issues.add(error(Rule.TAX_TYPE, "cgst", "IGST, because the supplier is in state " + supplierState
                    + " and the place of supply is " + place, invoice.amounts().cgst()));
        }
    }

    private void checkLines() {
        for (int i = 0; i < invoice.lines().size(); i++) {
            Line line = invoice.lines().get(i);
            String prefix = "lines[" + (i + 1) + "].";
            if (line.taxableValue() == null) {
                require(prefix + "taxableValue", null);
                continue;
            }
            checkLineTax(prefix, line);
            checkLineAmount(prefix, line);
        }
    }

    private void checkLineTax(String prefix, Line line) {
        if (line.gstRate() == null && line.tax() != null && line.tax().signum() > 0) {
            require(prefix + "gstRate", null);
        }
        if (line.gstRate() == null || line.tax() == null) {
            return;
        }
        BigDecimal expected = Arithmetic.percentOf(line.gstRate(), line.taxableValue());
        if (!Arithmetic.isCloseForLine(expected, line.tax())) {
            issues.add(error(Rule.LINE_TAX, prefix + "tax",
                    expected + ", which is " + plain(line.gstRate()) + "% of " + line.taxableValue(), line.tax()));
        }
    }

    /**
     * Quantity times rate should give the line's value. Two differences are normal: a printed
     * discount, and a rate that already includes tax.
     */
    private void checkLineAmount(String prefix, Line line) {
        if (line.quantity() == null || line.rate() == null) {
            return;
        }
        BigDecimal gross = line.quantity().multiply(line.rate()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal value = line.taxableValue();
        BigDecimal discount = gross.subtract(value);
        boolean explained = Arithmetic.isCloseForLine(gross, value)
                || (line.tax() != null && Arithmetic.isCloseForLine(gross, value.add(line.tax())))
                || (discount.signum() > 0 && context.amountIsPrinted().test(discount) && !isKnownAmount(line, discount));
        if (!explained) {
            issues.add(error(Rule.LINE_AMOUNT, prefix + "taxableValue",
                    gross + ", which is " + plain(line.quantity()) + " x " + plain(line.rate()), value));
        }
    }

    /** A number that already has another meaning here does not prove that a discount was given. */
    private boolean isKnownAmount(Line line, BigDecimal amount) {
        return Stream.of(line.taxableValue(), line.tax(), invoice.amounts().taxableValue(), invoice.amounts().total())
                .anyMatch(known -> known != null && known.compareTo(amount) == 0);
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
}
