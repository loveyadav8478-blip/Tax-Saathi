package com.localinvoice.extraction;

import com.localinvoice.validation.InvoiceValues;
import com.localinvoice.validation.InvoiceValues.Amounts;
import com.localinvoice.validation.InvoiceValues.Line;
import com.localinvoice.validation.Issue;
import com.localinvoice.validation.Issue.Rule;
import com.localinvoice.validation.Issue.Severity;
import com.localinvoice.validation.States;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Turns the model's answer into typed values. A value that is not printed in the document is
 * rejected, which is the main defence against an invented answer.
 */
final class InvoiceAssembler {

    private static final Pattern TOTAL_ROW = Pattern.compile(
            "(?i)((grand|sub|net|invoice)[ -]*)?total\\s*(amount|value)?\\s*:?"
                    + "|.*\\b(hundred|thousand|lakh|crore|rupees)\\b.*\\bonly\\W*");
    private static final BigDecimal LARGEST_AMOUNT = new BigDecimal("999999999999.99");
    private static final BigDecimal TAX_TOLERANCE = new BigDecimal("0.05");
    private static final BigDecimal TWO = BigDecimal.valueOf(2);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final int MAX_NAME_LENGTH = 200;
    private static final int MAX_NUMBER_LENGTH = 50;
    private static final int MAX_DESCRIPTION_LENGTH = 500;

    private final PdfText pdf;
    private final PatternScan scan;
    private final boolean mentionsCgst;
    private final boolean mentionsSgst;
    private final boolean mentionsIgst;
    private final List<Issue> issues = new ArrayList<>();

    private InvoiceAssembler(PdfText pdf) {
        this.pdf = pdf;
        this.scan = PatternScan.of(pdf.text());
        this.mentionsCgst = mentions("CGST|CENTRAL\\s+(GST|TAX)");
        this.mentionsSgst = mentions("SGST|UTGST|STATE\\s+(GST|TAX)");
        this.mentionsIgst = mentions("IGST|INTEGRATED\\s+(GST|TAX)");
    }

    static ExtractedInvoice assemble(PdfText pdf, RawInvoice.Header header, List<RawInvoice.Line> rawLines) {
        InvoiceAssembler assembler = new InvoiceAssembler(pdf);
        List<Line> lines = assembler.readLines(rawLines);
        return assembler.readHeader(header, lines);
    }

    private ExtractedInvoice readHeader(RawInvoice.Header raw, List<Line> lines) {
        String supplierGstin = readGstin("supplierGstin", raw.supplierGstin());
        String supplierName = readText("supplierName", raw.supplierName(), MAX_NAME_LENGTH, Severity.ERROR);
        String invoiceNumber = readText("invoiceNumber", raw.invoiceNumber(), MAX_NUMBER_LENGTH, Severity.ERROR);
        LocalDate invoiceDate = readDate("invoiceDate", raw.invoiceDate());
        String placeOfSupply = readPlace("placeOfSupply", raw.placeOfSupply());
        BigDecimal total = readMoney("total", raw.total(), Severity.ERROR);

        BigDecimal taxable = orSumOfLines(readMoney("taxableValue", raw.taxableValue(), Severity.ERROR),
                lines, Line::taxableValue);
        BigDecimal cgst = readHeaderTax("cgst", raw.cgst(), mentionsCgst, lines, Line::cgst);
        BigDecimal sgst = readHeaderTax("sgst", raw.sgst(), mentionsSgst, lines, Line::sgst);
        BigDecimal igst = readHeaderTax("igst", onlyTax(raw.igst(), raw.cgst(), raw.sgst()), mentionsIgst, lines, Line::igst);
        BigDecimal cess = mentions("\\bCESS\\b") ? zeroIfNull(readMoney("cess", raw.cess(), Severity.ERROR)) : zero();
        BigDecimal roundOff = mentions("ROUND(ED|ING)?[\\s-]*OFF|ROUNDING|\\bR/O\\b")
                ? zeroIfNull(readMoney("roundOff", raw.roundOff(), Severity.ERROR)) : zero();

        InvoiceValues values = new InvoiceValues(supplierGstin, supplierName, readBuyerGstin(raw.buyerGstin()),
                invoiceNumber, invoiceDate, placeOfSupply,
                new Amounts(taxable, cgst, sgst, igst, cess, roundOff, total), lines);
        return new ExtractedInvoice(values, List.copyOf(issues));
    }

    /** No issue when it is wrong, because the client's own GSTIN decides who the buyer is. */
    private String readBuyerGstin(String raw) {
        String gstin = raw == null ? "" : raw.toUpperCase(Locale.ENGLISH).replaceAll("[^0-9A-Z]", "");
        return scan.gstins().contains(gstin) ? gstin : null;
    }

    /**
     * A tax that the document never mentions is zero, whatever the model says. Small models like to
     * repeat a single IGST column as CGST too.
     */
    private BigDecimal readHeaderTax(String field, String raw, boolean mentioned, List<Line> lines,
            Function<Line, BigDecimal> lineTax) {
        if (!mentioned) {
            return zero();
        }
        return zeroIfNull(orSumOfLines(readMoney(field, raw, Severity.ERROR), lines, lineTax));
    }

    private List<Line> readLines(List<RawInvoice.Line> rawLines) {
        List<Line> lines = new ArrayList<>();
        for (RawInvoice.Line raw : rawLines) {
            if (hasNoAmounts(raw) || isTotalRow(raw)) {
                continue; // A heading, a wrapped description or a total, not an item.
            }
            String prefix = "lines[" + (lines.size() + 1) + "].";
            lines.add(withoutTaxInTaxableValue(prefix, readLine(prefix, raw)));
        }
        return withSameMeaningOfRates(rawLines, lines);
    }

    /** "TOTAL:" and "Five Hundred Sixty only" stand under the items and look like one to the model. */
    private static boolean isTotalRow(RawInvoice.Line raw) {
        return raw.description() != null && TOTAL_ROW.matcher(raw.description().strip()).matches();
    }

    /**
     * The model often takes the amount with tax (560.50) for the one before tax (475.00). It is
     * corrected only when the printed rate explains the tax on the lower amount, and that is printed too.
     */
    private Line withoutTaxInTaxableValue(String prefix, Line line) {
        if (line.taxableValue() == null || line.gstRate() == null || line.tax() == null || line.tax().signum() <= 0
                || explains(line.gstRate(), line.taxableValue(), line.tax())) {
            return line;
        }
        BigDecimal beforeTax = line.taxableValue().subtract(line.tax());
        BigDecimal rate = fullGstRate(line.gstRate(), beforeTax, line.tax());
        if (!explains(rate, beforeTax, line.tax()) || !pdf.containsAmount(beforeTax)) {
            return line;
        }
        issues.add(new Issue(Rule.CORRECTED_BY_RULE, Severity.WARNING, prefix + "taxableValue",
                beforeTax.toPlainString(), line.taxableValue().toPlainString()));
        return line.withTaxableValue(beforeTax).withGstRate(rate);
    }

    /** A free line has no tax to show whether 9 means 18. If it does on another line, it does here too. */
    private static List<Line> withSameMeaningOfRates(List<RawInvoice.Line> rawLines, List<Line> lines) {
        Set<BigDecimal> halves = new TreeSet<>();
        for (RawInvoice.Line raw : rawLines) {
            PrintedValue.amount(raw.gstRate() == null ? "" : raw.gstRate()).ifPresent(halves::add);
        }
        halves.removeIf(half -> lines.stream().noneMatch(line -> line.gstRate() != null && line.tax() != null
                && line.tax().signum() > 0 && line.gstRate().compareTo(half.multiply(TWO)) == 0));
        return lines.stream()
                .map(line -> line.gstRate() != null && line.tax() != null && line.tax().signum() == 0
                        && halves.contains(line.gstRate()) ? line.withGstRate(line.gstRate().multiply(TWO)) : line)
                .toList();
    }

    private Line readLine(String prefix, RawInvoice.Line raw) {
        BigDecimal taxable = readMoney(prefix + "taxableValue", raw.taxableValue(), Severity.ERROR);
        BigDecimal cgst = mentionsCgst ? readMoney(prefix + "cgst", raw.cgst(), Severity.ERROR) : null;
        BigDecimal sgst = mentionsSgst ? readMoney(prefix + "sgst", raw.sgst(), Severity.ERROR) : null;
        BigDecimal igst = mentionsIgst
                ? readMoney(prefix + "igst", onlyTax(raw.igst(), raw.cgst(), raw.sgst()), Severity.ERROR) : null;
        BigDecimal tax = zeroIfNull(cgst).add(zeroIfNull(sgst)).add(zeroIfNull(igst));
        return new Line(
                readDescription(prefix + "description", raw.description()),
                readHsn(prefix + "hsnSac", raw.hsn(), raw.description()),
                readNumber(prefix + "quantity", raw.quantity(), 3),
                withoutSign(readNumber(prefix + "rate", raw.rate(), 4)),
                taxable,
                fullGstRate(readNumber(prefix + "gstRate", raw.gstRate(), 2), taxable, tax),
                cgst, sgst, igst);
    }

    /** A price is never negative. The minus comes from a discount printed beside it. */
    private static BigDecimal withoutSign(BigDecimal price) {
        return price == null ? null : price.abs();
    }

    /** When IGST is the only tax on the invoice, an amount in another tax field can only be IGST. */
    private String onlyTax(String igst, String cgst, String sgst) {
        if (!isBlankOrZero(igst) || mentionsCgst || mentionsSgst) {
            return igst;
        }
        if (!isBlankOrZero(cgst)) {
            return cgst;
        }
        return isBlankOrZero(sgst) ? igst : sgst;
    }

    private static boolean isBlankOrZero(String value) {
        return isBlank(value) || PrintedValue.amount(value).filter(amount -> amount.signum() == 0).isPresent();
    }

    private static boolean hasNoAmounts(RawInvoice.Line raw) {
        return isBlank(raw.taxableValue()) && isBlank(raw.rate()) && isBlank(raw.quantity())
                && isBlank(raw.cgst()) && isBlank(raw.sgst()) && isBlank(raw.igst());
    }

    /** Invoices often print 9% twice for CGST and SGST. The line's own tax shows whether 18 is meant. */
    private static BigDecimal fullGstRate(BigDecimal rate, BigDecimal taxable, BigDecimal tax) {
        if (rate == null || taxable == null || explains(rate, taxable, tax)) {
            return rate;
        }
        BigDecimal doubled = rate.multiply(TWO);
        return explains(doubled, taxable, tax) ? doubled : rate;
    }

    private static boolean explains(BigDecimal rate, BigDecimal taxable, BigDecimal tax) {
        BigDecimal expected = taxable.multiply(rate).divide(HUNDRED, 2, RoundingMode.HALF_UP);
        return expected.subtract(tax).abs().compareTo(TAX_TOLERANCE) <= 0;
    }

    private String readGstin(String field, String raw) {
        if (isBlank(raw)) {
            return null;
        }
        String gstin = raw.toUpperCase(Locale.ENGLISH).replaceAll("[^0-9A-Z]", "");
        if (scan.gstins().contains(gstin) || scan.invalidGstins().contains(gstin)) {
            return gstin;
        }
        reject(Rule.NOT_IN_DOCUMENT, Severity.ERROR, field, raw);
        return null;
    }

    private String readText(String field, String raw, int maxLength, Severity severity) {
        if (isBlank(raw)) {
            return null;
        }
        String text = raw.strip().replaceAll("\\s+", " ");
        if (text.length() > maxLength) {
            reject(Rule.UNREADABLE_VALUE, severity, field, raw);
            return null;
        }
        if (!pdf.containsPhrase(text)) {
            reject(Rule.NOT_IN_DOCUMENT, severity, field, raw);
            return null;
        }
        return text;
    }

    /** A long description wraps between columns, so only its words are looked up. */
    private String readDescription(String field, String raw) {
        if (isBlank(raw)) {
            return null;
        }
        String text = raw.strip().replaceAll("\\s+", " ");
        for (String word : text.split(" ")) {
            if (!pdf.containsText(word)) {
                reject(Rule.NOT_IN_DOCUMENT, Severity.WARNING, field, word);
                break;
            }
        }
        return text.length() > MAX_DESCRIPTION_LENGTH ? text.substring(0, MAX_DESCRIPTION_LENGTH) : text;
    }

    /** "Desk calendar 2027" holds four digits that look like an HSN code but are not one. */
    private String readHsn(String field, String raw, String description) {
        if (isBlank(raw)) {
            return null;
        }
        String digits = raw.replaceAll("[^0-9]", "");
        if (digits.length() < 2 || digits.length() > 8 || !pdf.containsText(digits)) {
            reject(Rule.NOT_IN_DOCUMENT, Severity.ERROR, field, raw);
            return null;
        }
        if (description != null && (description.matches("(?s).*\\b" + digits + "\\b.*")
                || pdf.endsDescription(description, digits))) {
            reject(Rule.UNREADABLE_VALUE, Severity.ERROR, field, raw);
            return null;
        }
        return digits;
    }

    private LocalDate readDate(String field, String raw) {
        if (isBlank(raw)) {
            return null;
        }
        Optional<LocalDate> date = PrintedValue.date(raw);
        if (date.isEmpty()) {
            reject(Rule.UNREADABLE_VALUE, Severity.ERROR, field, raw);
            return null;
        }
        if (!scan.dates().contains(date.get())) {
            reject(Rule.NOT_IN_DOCUMENT, Severity.ERROR, field, raw);
            return null;
        }
        return date.get();
    }

    private String readPlace(String field, String raw) {
        if (isBlank(raw)) {
            return null;
        }
        Optional<String> code = States.codeOf(raw);
        if (code.isEmpty()) {
            reject(Rule.UNREADABLE_VALUE, Severity.WARNING, field, raw);
        } else if (!pdf.containsText(raw)) {
            reject(Rule.NOT_IN_DOCUMENT, Severity.WARNING, field, raw);
            return null;
        }
        return code.orElse(null);
    }

    private BigDecimal readMoney(String field, String raw, Severity severity) {
        return readPrinted(field, raw, 2, severity);
    }

    private BigDecimal readNumber(String field, String raw, int decimals) {
        return readPrinted(field, raw, decimals, Severity.ERROR);
    }

    private BigDecimal readPrinted(String field, String raw, int decimals, Severity severity) {
        if (isBlank(raw)) {
            return null;
        }
        Optional<BigDecimal> value = PrintedValue.amount(raw);
        if (value.isEmpty() || value.get().abs().compareTo(LARGEST_AMOUNT) > 0) {
            reject(Rule.UNREADABLE_VALUE, severity, field, raw);
            return null;
        }
        // Models write 0 for "nothing here", so an unprinted zero is harmless.
        if (value.get().signum() != 0 && !pdf.containsAmount(value.get())) {
            reject(Rule.NOT_IN_DOCUMENT, severity, field, raw);
            return null;
        }
        return value.get().setScale(decimals, RoundingMode.HALF_UP);
    }

    /** Adds up the lines when the invoice prints no total of its own. */
    private static BigDecimal orSumOfLines(BigDecimal printed, List<Line> lines, Function<Line, BigDecimal> field) {
        return printed != null ? printed : InvoiceValues.sumOf(lines, field);
    }

    private void reject(Rule rule, Severity severity, String field, String raw) {
        String expected = rule == Rule.NOT_IN_DOCUMENT ? "a value printed on the invoice" : "a readable value";
        issues.add(new Issue(rule, severity, field, expected, raw));
    }

    private boolean mentions(String regex) {
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE).matcher(pdf.text()).find();
    }

    private static boolean isBlank(String raw) {
        return raw == null || raw.isBlank() || raw.strip().matches("[-–—]+|(?i:null|none|n/?a|nil)");
    }

    private static BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? zero() : value;
    }

    private static BigDecimal zero() {
        return BigDecimal.ZERO.setScale(2);
    }
}
