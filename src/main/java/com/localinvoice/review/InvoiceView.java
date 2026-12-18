package com.localinvoice.review;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record InvoiceView(Invoice invoice, List<Line> lines, List<Issue> issues,
        List<Correction> corrections, Run run) {

    public record Invoice(
            long id,
            long documentId,
            String supplierGstin,
            String supplierName,
            String buyerGstin,
            String invoiceNumber,
            LocalDate invoiceDate,
            String placeOfSupply,
            BigDecimal taxableValue,
            BigDecimal cgst,
            BigDecimal sgst,
            BigDecimal igst,
            BigDecimal cess,
            BigDecimal roundOff,
            BigDecimal total,
            String financialYear,
            String status,
            int version) {
    }

    public record Line(
            int lineNumber,
            String description,
            String hsnSac,
            BigDecimal quantity,
            BigDecimal rate,
            BigDecimal taxableValue,
            BigDecimal gstRate,
            BigDecimal cgst,
            BigDecimal sgst,
            BigDecimal igst) {
    }

    /**
     * @param canBeConfirmed whether a person can settle it by comparing the value with the PDF
     */
    public record Issue(long id, String ruleCode, String severity, String field, String expected, String actual,
            boolean canBeConfirmed) {
    }

    /** The latest change to a field, beside the value before any person touched it. */
    public record Correction(String field, String aiValue, String correctedValue) {
    }

    /** The model run that produced the values. */
    public record Run(String modelName, String promptVersion, long durationMs) {
    }
}
