package com.localinvoice.export;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Everything in one month's workbook.
 *
 * @param omitted files of the month that are not in the register, so nothing is missing without a word
 */
record PurchaseRegister(String clientName, String clientGstin, String period, List<Invoice> invoices,
        List<Item> items, List<Omitted> omitted) {

    /**
     * @param exportedBefore whether an earlier export already had it, so staff do not enter it twice
     */
    record Invoice(
            LocalDate invoiceDate,
            String invoiceNumber,
            String supplierName,
            String supplierGstin,
            String placeOfSupply,
            BigDecimal taxableValue,
            BigDecimal igst,
            BigDecimal cgst,
            BigDecimal sgst,
            BigDecimal cess,
            BigDecimal roundOff,
            BigDecimal total,
            String filename,
            boolean exportedBefore) {
    }

    record Item(
            LocalDate invoiceDate,
            String invoiceNumber,
            String supplierName,
            String supplierGstin,
            String description,
            String hsnSac,
            BigDecimal quantity,
            BigDecimal rate,
            BigDecimal taxableValue,
            BigDecimal gstRate,
            BigDecimal igst,
            BigDecimal cgst,
            BigDecimal sgst) {
    }

    record Omitted(String filename, String reason) {
    }
}
