package com.localinvoice.review;

import com.localinvoice.validation.Gstin;
import com.localinvoice.validation.InvoiceValues;
import com.localinvoice.validation.States;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Everything on the review screen when the person saves. A null value means the invoice does not
 * print it.
 *
 * @param version       the version the screen was showing, so an old tab cannot overwrite newer work
 * @param checkedIssues doubts about the reading that the person has compared with the PDF
 */
public record InvoiceEdit(Integer version, Fields invoice, List<LineEdit> lines, List<Long> checkedIssues) {

    private static final int MAX_LINES = 1000;
    private static final int MAX_WHOLE_DIGITS = 11;

    public record Fields(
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
            BigDecimal total) {
    }

    /**
     * @param lineNumber the number of an existing item, or null for a new one
     */
    public record LineEdit(
            Integer lineNumber,
            String description,
            String hsnSac,
            BigDecimal quantity,
            BigDecimal rate,
            BigDecimal taxableValue,
            BigDecimal gstRate,
            BigDecimal cgst,
            BigDecimal sgst,
            BigDecimal igst) {

        InvoiceValues.Line toLine(String name) {
            String hsn = text(name + " HSN", hsnSac, 8);
            if (hsn != null && !hsn.matches("[0-9]{2,8}")) {
                throw badRequest(name + " HSN must have 2 to 8 digits.");
            }
            BigDecimal percent = number(name + " GST %", gstRate, 2);
            if (percent != null && (percent.signum() < 0 || percent.compareTo(BigDecimal.valueOf(100)) > 0)) {
                throw badRequest(name + " GST % must be between 0 and 100.");
            }
            return new InvoiceValues.Line(text(name + " description", description, 500), hsn,
                    number(name + " quantity", quantity, 3), number(name + " rate", rate, 4),
                    number(name + " taxable value", taxableValue, 2), percent, number(name + " CGST", cgst, 2),
                    number(name + " SGST", sgst, 2), number(name + " IGST", igst, 2));
        }
    }

    void requireComplete() {
        if (version == null || invoice == null || lines == null || lines.contains(null)) {
            throw badRequest("The request needs version, invoice and lines.");
        }
        if (lines.size() > MAX_LINES) {
            throw badRequest("An invoice can have at most " + MAX_LINES + " items.");
        }
    }

    InvoiceValues toValues(List<InvoiceValues.Line> checkedLines) {
        String printedPlace = text("Place of supply", invoice.placeOfSupply(), 50);
        String place = printedPlace == null ? null : States.codeOf(printedPlace)
                .orElseThrow(() -> badRequest("Place of supply must be a state code, such as 32."));
        return new InvoiceValues(gstin("Supplier GSTIN", invoice.supplierGstin()),
                text("Supplier", invoice.supplierName(), 200), gstin("Buyer GSTIN", invoice.buyerGstin()),
                text("Invoice number", invoice.invoiceNumber(), 50), invoice.invoiceDate(), place,
                new InvoiceValues.Amounts(number("Taxable value", invoice.taxableValue(), 2),
                        number("CGST", invoice.cgst(), 2), number("SGST", invoice.sgst(), 2),
                        number("IGST", invoice.igst(), 2), number("Cess", invoice.cess(), 2),
                        number("Round off", invoice.roundOff(), 2), number("Total", invoice.total(), 2)),
                checkedLines);
    }

    /** A wrong check character is left to the rules, because a supplier can print one. */
    private static String gstin(String name, String value) {
        String gstin = value == null ? null : value.replaceAll("\\s", "").toUpperCase(Locale.ENGLISH);
        if (gstin == null || gstin.isEmpty()) {
            return null;
        }
        if (gstin.length() != Gstin.LENGTH) {
            throw badRequest(name + " must have " + Gstin.LENGTH + " characters, but has " + gstin.length() + ".");
        }
        return gstin;
    }

    private static String text(String name, String value, int maxLength) {
        String text = value == null ? "" : value.strip();
        if (text.length() > maxLength) {
            throw badRequest(name + " can have at most " + maxLength + " characters.");
        }
        return text.isEmpty() ? null : text;
    }

    private static BigDecimal number(String name, BigDecimal value, int decimals) {
        if (value == null) {
            return null;
        }
        BigDecimal exact = value.stripTrailingZeros();
        if (exact.scale() > decimals) {
            throw badRequest(name + " can have at most " + decimals + " decimals.");
        }
        if ((long) exact.precision() - exact.scale() > MAX_WHOLE_DIGITS - Math.max(0, decimals - 2)) {
            throw badRequest(name + " is too large.");
        }
        return exact.setScale(decimals, RoundingMode.UNNECESSARY);
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
