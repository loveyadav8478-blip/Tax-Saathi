package com.localinvoice.evaluation;

import com.localinvoice.validation.InvoiceValues;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Compares what the app read with the label, field by field. */
final class Comparison {

    /**
     * @param field      a name such as "total", the same for every invoice
     * @param lineNumber the item on the label, or null for a field of the whole invoice
     */
    record Check(String field, Integer lineNumber, String expected, String found, boolean correct) {
    }

    static final String ITEM_DESCRIPTION = "item description";

    private static final int FIELDS_PER_LINE = 9;
    private static final double ENOUGH_COMMON_WORDS = 0.8;

    private Comparison() {
    }

    static List<Check> compare(InvoiceLabel label, InvoiceValues found) {
        List<Check> checks = new ArrayList<>();
        InvoiceValues.Amounts amounts = found.amounts();
        checks.add(exact("supplierGstin", null, label.supplierGstin(), found.supplierGstin()));
        checks.add(sameWords("supplierName", null, label.supplierName(), found.supplierName()));
        checks.add(exact("buyerGstin", null, label.buyerGstin(), found.buyerGstin()));
        checks.add(exact("invoiceNumber", null, withoutSpaces(label.invoiceNumber()),
                withoutSpaces(found.invoiceNumber())));
        checks.add(exact("invoiceDate", null, label.invoiceDate(), found.invoiceDate()));
        checks.add(exact("placeOfSupply", null, label.placeOfSupply(), found.placeOfSupply()));
        checks.add(number("taxableValue", null, label.taxableValue(), amounts.taxableValue()));
        checks.add(tax("cgst", null, label.cgst(), amounts.cgst()));
        checks.add(tax("sgst", null, label.sgst(), amounts.sgst()));
        checks.add(tax("igst", null, label.igst(), amounts.igst()));
        checks.add(tax("cess", null, label.cess(), amounts.cess()));
        checks.add(tax("roundOff", null, label.roundOff(), amounts.roundOff()));
        checks.add(number("total", null, label.total(), amounts.total()));
        checks.addAll(compareLines(label.lines() == null ? List.of() : label.lines(), found.lines()));
        return checks;
    }

    /** When the app read nothing at all, every field counts as wrong. */
    static List<Check> nothingRead(InvoiceLabel label) {
        InvoiceValues nothing = new InvoiceValues(null, null, null, null, null, null,
                new InvoiceValues.Amounts(null, null, null, null, null, null, null), List.of());
        return compare(label, nothing).stream()
                .map(check -> new Check(check.field(), check.lineNumber(), check.expected(), null, false)).toList();
    }

    /**
     * Pairs the items so that as few fields as possible are wrong. One missed item then costs only
     * its own fields and does not make every later item wrong too.
     */
    private static List<Check> compareLines(List<InvoiceLabel.Line> labels, List<InvoiceValues.Line> found) {
        int[][] wrong = new int[labels.size() + 1][found.size() + 1];
        for (int i = labels.size(); i >= 0; i--) {
            for (int j = found.size(); j >= 0; j--) {
                if (i == labels.size()) {
                    wrong[i][j] = (found.size() - j) * FIELDS_PER_LINE;
                } else if (j == found.size()) {
                    wrong[i][j] = (labels.size() - i) * FIELDS_PER_LINE;
                } else {
                    int paired = wrong[i + 1][j + 1] + countWrong(compareLine(i + 1, labels.get(i), found.get(j)));
                    int skipped = Math.min(wrong[i + 1][j], wrong[i][j + 1]) + FIELDS_PER_LINE;
                    wrong[i][j] = Math.min(paired, skipped);
                }
            }
        }
        List<Check> checks = new ArrayList<>();
        int i = 0;
        int j = 0;
        while (i < labels.size() || j < found.size()) {
            boolean canPair = i < labels.size() && j < found.size();
            List<Check> paired = canPair ? compareLine(i + 1, labels.get(i), found.get(j)) : List.of();
            if (canPair && wrong[i][j] == wrong[i + 1][j + 1] + countWrong(paired)) {
                checks.addAll(paired);
                i++;
                j++;
            } else if (i < labels.size() && wrong[i][j] == wrong[i + 1][j] + FIELDS_PER_LINE) {
                checks.addAll(allWrong(i + 1, "missed item", labels.get(i).description(), null));
                i++;
            } else {
                checks.addAll(allWrong(i, "invented item", null, found.get(j).description()));
                j++;
            }
        }
        return checks;
    }

    private static List<Check> compareLine(int number, InvoiceLabel.Line label, InvoiceValues.Line found) {
        return List.of(
                sameWords(ITEM_DESCRIPTION, number, label.description(), found.description()),
                exact("item hsnSac", number, label.hsnSac(), found.hsnSac()),
                number("item quantity", number, orOne(label.quantity()), orOne(found.quantity())),
                number("item rate", number, label.rate(), found.rate()),
                number("item taxableValue", number, label.taxableValue(), found.taxableValue()),
                number("item gstRate", number, label.gstRate(), found.gstRate()),
                tax("item cgst", number, label.cgst(), found.cgst()),
                tax("item sgst", number, label.sgst(), found.sgst()),
                tax("item igst", number, label.igst(), found.igst()));
    }

    /** Fees and delivery often print no quantity. People and models then write 1 or nothing, which says the same. */
    private static BigDecimal orOne(BigDecimal quantity) {
        return quantity == null ? BigDecimal.ONE : quantity;
    }

    private static List<Check> allWrong(int number, String field, String expected, String found) {
        Check check = new Check(field, number, expected, found, false);
        return Collections.nCopies(FIELDS_PER_LINE, check);
    }

    private static int countWrong(List<Check> checks) {
        return (int) checks.stream().filter(check -> !check.correct()).count();
    }

    private static Check exact(String field, Integer line, Object expected, Object found) {
        return new Check(field, line, text(expected), text(found), Objects.equals(expected, found));
    }

    private static Check number(String field, Integer line, BigDecimal expected, BigDecimal found) {
        boolean correct = expected == null || found == null ? expected == found : expected.compareTo(found) == 0;
        return new Check(field, line, text(expected), text(found), correct);
    }

    /** "No tax" can be written as nothing or as 0.00. Both mean the same. */
    private static Check tax(String field, Integer line, BigDecimal expected, BigDecimal found) {
        return number(field, line, expected == null ? BigDecimal.ZERO : expected,
                found == null ? BigDecimal.ZERO : found);
    }

    /**
     * Long names wrap and mix with product codes in the PDF, so a fifth of the words may differ.
     * Capitals and punctuation do not count.
     */
    private static Check sameWords(String field, Integer line, String expected, String found) {
        Map<String, Integer> expectedWords = words(expected);
        Map<String, Integer> foundWords = words(found);
        int common = 0;
        for (Map.Entry<String, Integer> word : expectedWords.entrySet()) {
            common += Math.min(word.getValue(), foundWords.getOrDefault(word.getKey(), 0));
        }
        int longer = Math.max(count(expectedWords), count(foundWords));
        boolean correct = longer == 0 || common >= ENOUGH_COMMON_WORDS * longer;
        return new Check(field, line, expected, found, correct);
    }

    private static Map<String, Integer> words(String text) {
        Map<String, Integer> words = new LinkedHashMap<>();
        String plain = text == null ? "" : text.toLowerCase(Locale.ENGLISH)
                .replaceAll("\\.(?![0-9])|[^\\p{L}\\p{N}.]", " ").replaceAll("\\s+", " ").strip();
        if (!plain.isEmpty()) {
            Arrays.stream(plain.split(" ")).forEach(word -> words.merge(word, 1, Integer::sum));
        }
        return words;
    }

    private static int count(Map<String, Integer> words) {
        return words.values().stream().mapToInt(Integer::intValue).sum();
    }

    private static String withoutSpaces(String value) {
        return value == null ? null : value.replaceAll("\\s", "").toUpperCase(Locale.ENGLISH);
    }

    private static String text(Object value) {
        return value instanceof BigDecimal number ? number.toPlainString() : value == null ? null : value.toString();
    }
}
