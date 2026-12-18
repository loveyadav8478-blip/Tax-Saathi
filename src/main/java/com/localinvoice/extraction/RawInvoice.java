package com.localinvoice.extraction;

import java.util.List;

/**
 * The model's answer, with every value as printed on the invoice. Java code, not the model, turns
 * "05/11/2026" into a date and "1,23,456.50" into a number. An empty string means "not printed".
 */
final class RawInvoice {

    private RawInvoice() {
    }

    record Header(
            String supplierName,
            String supplierGstin,
            String buyerGstin,
            String invoiceNumber,
            String invoiceDate,
            String placeOfSupply,
            String taxableValue,
            String cgst,
            String sgst,
            String igst,
            String cess,
            String roundOff,
            String total) {
    }

    record Line(
            String description,
            String hsn,
            String quantity,
            String rate,
            String taxableValue,
            String gstRate,
            String cgst,
            String sgst,
            String igst) {
    }

    record Page(List<Line> lines) {
    }
}
