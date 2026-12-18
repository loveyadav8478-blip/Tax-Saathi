package com.localinvoice.review;

import com.localinvoice.validation.InvoiceValues;
import com.localinvoice.validation.InvoiceValues.Line;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;

/**
 * Compares two versions of an invoice field by field. A field path looks like "total" or
 * "lines[3].hsnSac", the same as in validation_issue.
 */
final class FieldChanges {

    record Change(String field, String before, String after) {
    }

    private FieldChanges() {
    }

    static List<Change> between(InvoiceValues before, SortedMap<Integer, Line> beforeLines, InvoiceValues after,
            SortedMap<Integer, Line> afterLines) {
        Map<String, String> old = flatten(before, beforeLines);
        Map<String, String> now = flatten(after, afterLines);
        Set<String> fields = new LinkedHashSet<>(old.keySet());
        fields.addAll(now.keySet());
        List<Change> changes = new ArrayList<>();
        for (String field : fields) {
            if (!Objects.equals(old.get(field), now.get(field))) {
                changes.add(new Change(field, old.get(field), now.get(field)));
            }
        }
        return changes;
    }

    private static Map<String, String> flatten(InvoiceValues invoice, SortedMap<Integer, Line> lines) {
        Map<String, String> fields = new LinkedHashMap<>();
        put(fields, "supplierGstin", invoice.supplierGstin());
        put(fields, "supplierName", invoice.supplierName());
        put(fields, "buyerGstin", invoice.buyerGstin());
        put(fields, "invoiceNumber", invoice.invoiceNumber());
        put(fields, "invoiceDate", invoice.invoiceDate());
        put(fields, "placeOfSupply", invoice.placeOfSupply());
        put(fields, "taxableValue", invoice.amounts().taxableValue());
        put(fields, "cgst", invoice.amounts().cgst());
        put(fields, "sgst", invoice.amounts().sgst());
        put(fields, "igst", invoice.amounts().igst());
        put(fields, "cess", invoice.amounts().cess());
        put(fields, "roundOff", invoice.amounts().roundOff());
        put(fields, "total", invoice.amounts().total());
        lines.forEach((number, line) -> {
            String prefix = "lines[" + number + "].";
            put(fields, prefix + "description", line.description());
            put(fields, prefix + "hsnSac", line.hsnSac());
            put(fields, prefix + "quantity", line.quantity());
            put(fields, prefix + "rate", line.rate());
            put(fields, prefix + "taxableValue", line.taxableValue());
            put(fields, prefix + "gstRate", line.gstRate());
            put(fields, prefix + "cgst", line.cgst());
            put(fields, prefix + "sgst", line.sgst());
            put(fields, prefix + "igst", line.igst());
        });
        return fields;
    }

    /** Numbers are written without trailing zeros, so 18 and 18.00 are no change. */
    private static void put(Map<String, String> fields, String name, Object value) {
        if (value instanceof BigDecimal number) {
            fields.put(name, number.stripTrailingZeros().toPlainString());
        } else if (value != null) {
            fields.put(name, value.toString());
        }
    }
}
