package com.localinvoice.intake;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * @param errorCount problems that keep the invoice from being clean
 * @param invoiceId the extracted invoice, or null when there is none
 * @param gst the sum of CGST, SGST and IGST, or null when one is unknown
 * @param lastError why the latest processing attempt failed, or null
 */
public record DocumentView(
        long id,
        String filename,
        DocumentStatus status,
        Integer pageCount,
        String unsupportedReason,
        String lastError,
        Long invoiceId,
        String supplierName,
        String invoiceNumber,
        LocalDate invoiceDate,
        BigDecimal gst,
        BigDecimal total,
        int errorCount,
        int warningCount,
        OffsetDateTime createdAt) {
}
