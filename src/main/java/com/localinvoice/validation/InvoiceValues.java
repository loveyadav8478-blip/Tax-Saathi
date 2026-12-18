package com.localinvoice.validation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.function.Function;

/** The typed fields of one invoice, whoever supplied them. A null value is unknown. */
public record InvoiceValues(
        String supplierGstin,
        String supplierName,
        String buyerGstin,
        String invoiceNumber,
        LocalDate invoiceDate,
        String placeOfSupply,
        Amounts amounts,
        List<Line> lines) {

    /** The totals of the whole invoice. */
    public record Amounts(
            BigDecimal taxableValue,
            BigDecimal cgst,
            BigDecimal sgst,
            BigDecimal igst,
            BigDecimal cess,
            BigDecimal roundOff,
            BigDecimal total) {

        /** Everything that makes up the total except the round-off, or null when a part is unknown. */
        public BigDecimal sumBeforeRounding() {
            BigDecimal sum = BigDecimal.ZERO;
            for (BigDecimal part : new BigDecimal[] {taxableValue, cgst, sgst, igst, cess}) {
                if (part == null) {
                    return null;
                }
                sum = sum.add(part);
            }
            return sum;
        }

        public Amounts withTaxableValue(BigDecimal value) {
            return new Amounts(value, cgst, sgst, igst, cess, roundOff, total);
        }

        public Amounts withTaxes(BigDecimal newCgst, BigDecimal newSgst, BigDecimal newIgst) {
            return new Amounts(taxableValue, newCgst, newSgst, newIgst, cess, roundOff, total);
        }

        public Amounts withRoundOff(BigDecimal value) {
            return new Amounts(taxableValue, cgst, sgst, igst, cess, value, total);
        }

        public Amounts withTotal(BigDecimal value) {
            return new Amounts(taxableValue, cgst, sgst, igst, cess, roundOff, value);
        }
    }

    public record Line(
            String description,
            String hsnSac,
            BigDecimal quantity,
            BigDecimal rate,
            BigDecimal taxableValue,
            BigDecimal gstRate,
            BigDecimal cgst,
            BigDecimal sgst,
            BigDecimal igst) {

        public Line withTaxableValue(BigDecimal value) {
            return new Line(description, hsnSac, quantity, rate, value, gstRate, cgst, sgst, igst);
        }

        public Line withHsnSac(String code) {
            return new Line(description, code, quantity, rate, taxableValue, gstRate, cgst, sgst, igst);
        }

        public Line withAmounts(BigDecimal value, BigDecimal newCgst, BigDecimal newSgst, BigDecimal newIgst) {
            return new Line(description, hsnSac, quantity, rate, value, gstRate, newCgst, newSgst, newIgst);
        }

        /** Without its value, an item cannot be added up. */
        public boolean isIncomplete() {
            return taxableValue == null;
        }

        public Line withGstRate(BigDecimal value) {
            return new Line(description, hsnSac, quantity, rate, taxableValue, value, cgst, sgst, igst);
        }

        /** Null when the invoice prints no tax for this line. */
        public BigDecimal tax() {
            if (cgst == null && sgst == null && igst == null) {
                return null;
            }
            BigDecimal tax = BigDecimal.ZERO;
            for (BigDecimal part : new BigDecimal[] {cgst, sgst, igst}) {
                if (part != null) {
                    tax = tax.add(part);
                }
            }
            return tax;
        }
    }

    /** Adds one field over all lines. One unknown line makes the sum unknown, so the result is null. */
    public static BigDecimal sumOf(List<Line> lines, Function<Line, BigDecimal> field) {
        if (lines.isEmpty()) {
            return null;
        }
        BigDecimal sum = BigDecimal.ZERO.setScale(2);
        for (Line line : lines) {
            BigDecimal value = field.apply(line);
            if (value == null) {
                return null;
            }
            sum = sum.add(value);
        }
        return sum;
    }

    public String financialYear() {
        return invoiceDate == null ? null : FinancialYear.of(YearMonth.from(invoiceDate));
    }

    public InvoiceValues withPlaceOfSupply(String stateCode) {
        return new InvoiceValues(supplierGstin, supplierName, buyerGstin, invoiceNumber, invoiceDate, stateCode,
                amounts, lines);
    }

    public InvoiceValues withSupplierName(String name) {
        return new InvoiceValues(supplierGstin, name, buyerGstin, invoiceNumber, invoiceDate, placeOfSupply,
                amounts, lines);
    }

    public InvoiceValues withGstins(String newSupplier, String newBuyer) {
        return new InvoiceValues(newSupplier, supplierName, newBuyer, invoiceNumber, invoiceDate, placeOfSupply,
                amounts, lines);
    }

    public InvoiceValues withLines(List<Line> newLines) {
        return new InvoiceValues(supplierGstin, supplierName, buyerGstin, invoiceNumber, invoiceDate, placeOfSupply,
                amounts, newLines);
    }

    public InvoiceValues withAmounts(Amounts newAmounts) {
        return new InvoiceValues(supplierGstin, supplierName, buyerGstin, invoiceNumber, invoiceDate, placeOfSupply,
                newAmounts, lines);
    }
}
