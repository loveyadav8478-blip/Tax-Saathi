package com.localinvoice.evaluation;

import static com.localinvoice.evaluation.Finding.error;
import static com.localinvoice.evaluation.Finding.warning;

import com.localinvoice.evaluation.InvoiceLabel.Line;
import com.localinvoice.extraction.DocumentTypeCheck;
import com.localinvoice.extraction.PatternScan;
import com.localinvoice.extraction.PdfText;
import com.localinvoice.validation.States;
import com.localinvoice.extraction.Captions;
import com.localinvoice.intake.UnsupportedReason;
import com.localinvoice.validation.Gstin;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Finds typing mistakes in one label by checking its arithmetic and comparing it with the PDF. */
final class LabelRules {

    private static final LocalDate GST_START = LocalDate.of(2017, 7, 1);
    private static final BigDecimal TOTAL_TOLERANCE = BigDecimal.ONE;
    private static final BigDecimal LINE_TOLERANCE = new BigDecimal("0.05");

    private final InvoiceLabel label;
    private final PdfText pdf;
    private final LocalDate today;
    private final List<Finding> findings = new ArrayList<>();

    private LabelRules(InvoiceLabel label, PdfText pdf, LocalDate today) {
        this.label = label;
        this.pdf = pdf;
        this.today = today;
    }

    static List<Finding> check(InvoiceLabel label, PdfText pdf, LocalDate today) {
        LabelRules rules = new LabelRules(label, pdf, today);
        rules.checkAll();
        return rules.findings;
    }

    private void checkAll() {
        if (label.supported() == null) {
            findings.add(error("supported", "must be true or false"));
            return;
        }
        if (!label.supported()) {
            checkUnsupported();
            return;
        }
        if (label.unsupportedReason() != null) {
            findings.add(error("unsupportedReason", "must be null when supported is true"));
        }
        if (pdf.passwordProtected()) {
            findings.add(error("supported", "the PDF needs a password, so set supported to false"));
            return;
        }
        if (!pdf.hasTextLayer()) {
            findings.add(error("supported", "the PDF is a scan with no text, so set supported to false"));
            return;
        }
        checkRequiredFields();
        checkGstins();
        checkDate();
        checkTaxTypes();
        checkHeaderTotal();
        checkLines();
        checkAppWouldAccept();
        checkValuesAppearInPdf();
    }

    private void checkUnsupported() {
        if (label.unsupportedReason() == null) {
            findings.add(error("unsupportedReason", "is required when supported is false"));
        }
        if (label.unsupportedReason() == UnsupportedReason.SCANNED && pdf.hasTextLayer()
                && !pdf.passwordProtected()) {
            findings.add(warning("unsupportedReason", "says SCANNED, but the PDF has readable text"));
        }
    }

    private void checkRequiredFields() {
        require("supplierGstin", label.supplierGstin());
        require("supplierName", label.supplierName());
        require("invoiceNumber", label.invoiceNumber());
        require("invoiceDate", label.invoiceDate());
        require("taxableValue", label.taxableValue());
        require("cgst", label.cgst());
        require("sgst", label.sgst());
        require("igst", label.igst());
        require("cess", label.cess());
        require("roundOff", label.roundOff());
        require("total", label.total());
        if (label.lines() == null || label.lines().isEmpty()) {
            findings.add(error("lines", "needs at least one line item"));
        }
    }

    private void require(String field, Object value) {
        if (value == null || value.toString().isBlank()) {
            findings.add(error(field, "is missing"));
        }
    }

    private void checkGstins() {
        checkGstin("supplierGstin", label.supplierGstin());
        checkGstin("buyerGstin", label.buyerGstin());
        if (label.supplierGstin() != null && label.supplierGstin().equals(label.buyerGstin())) {
            findings.add(error("buyerGstin", "is the same as supplierGstin"));
        }
    }

    private void checkGstin(String field, String gstin) {
        if (gstin != null && !Gstin.isValid(gstin)) {
            findings.add(error(field, gstin + " is not a valid GSTIN, so a character is probably wrong"));
        }
    }

    private void checkDate() {
        LocalDate date = label.invoiceDate();
        if (date == null) {
            return;
        }
        if (date.isAfter(today)) {
            findings.add(error("invoiceDate", date + " is in the future"));
        }
        if (date.isBefore(GST_START)) {
            findings.add(error("invoiceDate", date + " is before GST began"));
        }
    }

    private void checkTaxTypes() {
        if (label.cgst() == null || label.sgst() == null || label.igst() == null) {
            return;
        }
        if (!isClose(label.cgst(), label.sgst(), LINE_TOLERANCE)) {
            findings.add(error("sgst", "should equal cgst: " + label.cgst() + " and " + label.sgst()));
        }
        boolean hasCgst = label.cgst().signum() != 0;
        boolean hasIgst = label.igst().signum() != 0;
        if (hasCgst && hasIgst) {
            findings.add(error("igst", "an invoice has either CGST and SGST, or IGST, never both"));
        }
        checkPlaceOfSupply(hasCgst, hasIgst);
    }

    private void checkPlaceOfSupply(boolean hasCgst, boolean hasIgst) {
        String place = label.placeOfSupply();
        if (place == null) {
            return;
        }
        if (!place.matches("[0-9]{2}")) {
            findings.add(error("placeOfSupply", "must be a two-digit state code, such as \"32\" for Kerala"));
            return;
        }
        if (!Gstin.isValid(label.supplierGstin())) {
            return;
        }
        boolean sameState = place.equals(Gstin.stateCode(label.supplierGstin()));
        if (sameState && hasIgst) {
            findings.add(warning("igst", "is charged although supplier and place of supply share a state"));
        }
        if (!sameState && hasCgst) {
            findings.add(warning("cgst", "is charged although supplier and place of supply differ by state"));
        }
    }

    private void checkHeaderTotal() {
        BigDecimal[] parts = {label.taxableValue(), label.cgst(), label.sgst(), label.igst(),
                label.cess(), label.roundOff()};
        BigDecimal expected = BigDecimal.ZERO;
        for (BigDecimal part : parts) {
            if (part == null) {
                return;
            }
            expected = expected.add(part);
        }
        if (label.total() != null && !isClose(expected, label.total(), TOTAL_TOLERANCE)) {
            findings.add(error("total", "is " + label.total() + ", but taxable value, taxes and round-off add up to "
                    + expected));
        }
    }

    private void checkLines() {
        if (label.lines() == null || label.lines().isEmpty()) {
            return;
        }
        BigDecimal sum = BigDecimal.ZERO;
        boolean everyLineHasValue = true;
        for (int i = 0; i < label.lines().size(); i++) {
            Line line = label.lines().get(i);
            String name = "lines[" + (i + 1) + "]";
            if (line == null) {
                findings.add(error(name, "is empty"));
                everyLineHasValue = false;
                continue;
            }
            require(name + ".description", line.description());
            require(name + ".taxableValue", line.taxableValue());
            checkLineTax(name, line);
            if (line.hsnSac() != null && !line.hsnSac().matches("[0-9]{2,8}")) {
                findings.add(error(name + ".hsnSac", "must be 2 to 8 digits"));
            }
            if (line.taxableValue() == null) {
                everyLineHasValue = false;
            } else {
                sum = sum.add(line.taxableValue());
            }
        }
        if (everyLineHasValue && label.taxableValue() != null
                && !isClose(sum, label.taxableValue(), TOTAL_TOLERANCE)) {
            findings.add(error("lines", "add up to " + sum + ", but taxableValue is " + label.taxableValue()));
        }
    }

    /** Runs only when the invoice prints tax per line. */
    private void checkLineTax(String name, Line line) {
        if (line.taxableValue() == null || line.gstRate() == null) {
            return;
        }
        if (line.cgst() == null && line.sgst() == null && line.igst() == null) {
            return;
        }
        BigDecimal actual = zeroIfNull(line.cgst()).add(zeroIfNull(line.sgst())).add(zeroIfNull(line.igst()));
        BigDecimal expected = line.taxableValue().multiply(line.gstRate())
                .divide(new BigDecimal(100), 2, RoundingMode.HALF_UP);
        if (!isClose(expected, actual, LINE_TOLERANCE)) {
            findings.add(error(name + ".gstRate", line.gstRate() + "% of " + line.taxableValue() + " is " + expected
                    + ", but the line's tax is " + actual));
        }
    }

    /** A disagreement means either the label or the app's own check is wrong. */
    private void checkAppWouldAccept() {
        if (DocumentTypeCheck.holdsSeveralInvoices(pdf)) {
            findings.add(warning("file", "seems to hold several invoices: "
                    + String.join(", ", PatternScan.of(pdf.text()).invoiceNumbers()) + ". Split it with --split"));
            return;
        }
        DocumentTypeCheck.findProblem(pdf).ifPresent(problem -> findings.add(
                warning("supported", "is true, but the app would refuse this file as " + problem)));
    }

    private void checkValuesAppearInPdf() {
        if (isForAnotherPdf()) {
            findings.add(error("file", "the label does not match this PDF: its supplier GSTIN, "
                    + "invoice number and total are all missing from the text"));
            return;
        }
        warnIfTextMissing("supplierGstin", label.supplierGstin());
        warnIfTextMissing("supplierName", label.supplierName());
        warnIfTextMissing("buyerGstin", label.buyerGstin());
        warnIfTextMissing("invoiceNumber", label.invoiceNumber());
        if (label.invoiceDate() != null && !pdf.containsDate(label.invoiceDate())) {
            warnNotInPdf("invoiceDate", label.invoiceDate());
        }
        if (!isSumOfLines(label.taxableValue())) {
            warnIfAmountMissing("taxableValue", label.taxableValue());
        }
        warnIfAmountMissing("cgst", label.cgst());
        warnIfAmountMissing("sgst", label.sgst());
        warnIfAmountMissing("igst", label.igst());
        warnIfAmountMissing("cess", label.cess());
        warnIfAmountMissing("roundOff", label.roundOff());
        warnIfAmountMissing("total", label.total());
        Captions.placeOfSupply(pdf).filter(place -> !place.equals(label.placeOfSupply())).ifPresent(place ->
                findings.add(warning("placeOfSupply", "the PDF prints " + States.codeAndName(place)
                        + " after \"Place of supply\". The place of delivery can be another state")));
        if (label.lines() == null) {
            return;
        }
        for (String code : Captions.itemCodes(pdf)) {
            if (label.lines().stream().noneMatch(line -> line != null && code.equals(line.hsnSac()))) {
                findings.add(warning("lines", "the PDF prints the HSN or SAC code " + code + ", but no item has it"));
            }
        }
        for (int i = 0; i < label.lines().size(); i++) {
            Line line = label.lines().get(i);
            if (line == null) {
                continue;
            }
            String name = "lines[" + (i + 1) + "]";
            warnIfTextMissing(name + ".hsnSac", line.hsnSac());
            warnIfAmountMissing(name + ".quantity", line.quantity());
            warnIfAmountMissing(name + ".rate", line.rate());
            warnIfAmountMissing(name + ".taxableValue", line.taxableValue());
        }
    }

    private boolean isForAnotherPdf() {
        if (label.supplierGstin() == null || label.invoiceNumber() == null || label.total() == null) {
            return false;
        }
        return !pdf.containsText(label.supplierGstin())
                && !pdf.containsText(label.invoiceNumber())
                && !pdf.containsAmount(label.total());
    }

    /** Many online sellers print no total before tax, so the label holds the sum of the lines. */
    private boolean isSumOfLines(BigDecimal value) {
        if (value == null || label.lines() == null) {
            return false;
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (Line line : label.lines()) {
            if (line != null && line.taxableValue() != null) {
                sum = sum.add(line.taxableValue());
            }
        }
        return sum.compareTo(value) == 0;
    }

    private void warnIfTextMissing(String field, String value) {
        if (value != null && !value.isBlank() && !pdf.containsText(value)) {
            warnNotInPdf(field, value);
        }
    }

    private void warnIfAmountMissing(String field, BigDecimal value) {
        if (value != null && value.signum() != 0 && !pdf.containsAmount(value)) {
            warnNotInPdf(field, value);
        }
    }

    private void warnNotInPdf(String field, Object value) {
        findings.add(warning(field, value + " was not found in the PDF text"));
    }

    private static boolean isClose(BigDecimal first, BigDecimal second, BigDecimal tolerance) {
        return first.subtract(second).abs().compareTo(tolerance) <= 0;
    }

    private static BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
