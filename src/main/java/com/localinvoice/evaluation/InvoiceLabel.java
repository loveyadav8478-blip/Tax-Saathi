package com.localinvoice.evaluation;

import com.localinvoice.intake.UnsupportedReason;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** The correct answer for one invoice, typed by a person. See docs/labelling-guide.md. */
public record InvoiceLabel(
        Boolean supported,
        UnsupportedReason unsupportedReason,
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
        List<Line> lines) {

    public record Line(
            String description,
            String hsnSac,
            BigDecimal quantity,
            BigDecimal rate,
            BigDecimal taxableValue,
            BigDecimal gstRate,
            BigDecimal cgst,
            BigDecimal sgst,
            BigDecimal igst,
            BigDecimal cess) {
    }
}
