package com.localinvoice.extraction;

import com.localinvoice.validation.Gstin;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds every value with a recognisable shape. It does not decide what a value means: the model's
 * answers are checked against this pool later.
 *
 * @param gstins        GSTINs with a correct checksum
 * @param invalidGstins text shaped like a GSTIN whose checksum is wrong
 * @param amounts       positive values; signs are printed too inconsistently to trust
 */
public record PatternScan(
        Set<String> gstins,
        Set<String> invalidGstins,
        Set<String> invoiceNumbers,
        Set<LocalDate> dates,
        NavigableSet<BigDecimal> amounts) {

    private static final String GSTIN_SHAPE = "[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][0-9A-Z][A-Z][0-9A-Z]";
    private static final Pattern GSTIN = Pattern.compile("(?<![0-9A-Z])" + GSTIN_SHAPE + "(?![0-9A-Z])");

    /** Text can be glued to a caption or split by spaces. These count only if the checksum is right. */
    private static final Pattern LOOSE_GSTIN = Pattern.compile(
            "(?=([0-9]{2} ?[A-Z]{5} ?[0-9]{4} ?[A-Z] ?[0-9A-Z] ?[A-Z] ?[0-9A-Z]))");

    /** The number must contain a digit and sit on the caption's line, so headings do not match. */
    private static final Pattern INVOICE_NUMBER = Pattern.compile(
            "\\bINVOICE[ \\t]*(?:NUMBER|NO\\b\\.?|#)[ \\t]*[:\\-]?[ \\t]*"
                    + "((?=[A-Z/\\-]*[0-9])[A-Z0-9][A-Z0-9/\\-]{2,})",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern DAY_FIRST_DATE =
            Pattern.compile("(?<![0-9])(?<![0-9][./-])([0-9]{1,2})([/.-])([0-9]{1,2})\\2([0-9]{4}|[0-9]{2})(?![0-9]|[/.-][0-9])");
    private static final Pattern ISO_DATE =
            Pattern.compile("(?<![0-9])(?<![0-9][./-])([0-9]{4})-([0-9]{2})-([0-9]{2})(?![0-9]|[/.-][0-9])");
    private static final String MONTH = "(JAN|FEB|MAR|APR|MAY|JUN|JUL|AUG|SEP|OCT|NOV|DEC)[A-Z]{0,6}";
    private static final Pattern DAY_MONTH_NAME_DATE = Pattern.compile(
            "(?<![0-9])([0-9]{1,2})(?:ST|ND|RD|TH)?[ \\-/.]{0,2}" + MONTH + "[ \\-/.,']{0,2}([0-9]{4}|[0-9]{2})(?![0-9])",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern MONTH_NAME_FIRST_DATE = Pattern.compile(
            "\\b" + MONTH + "[ .]{1,2}([0-9]{1,2})(?:ST|ND|RD|TH)?,? ([0-9]{4})(?![0-9])",
            Pattern.CASE_INSENSITIVE);
    private static final Map<String, Integer> MONTH_NUMBERS = Map.ofEntries(
            Map.entry("JAN", 1), Map.entry("FEB", 2), Map.entry("MAR", 3), Map.entry("APR", 4),
            Map.entry("MAY", 5), Map.entry("JUN", 6), Map.entry("JUL", 7), Map.entry("AUG", 8),
            Map.entry("SEP", 9), Map.entry("OCT", 10), Map.entry("NOV", 11), Map.entry("DEC", 12));

    /**
     * Digits with optional commas and up to two decimals, but not part of a date, code or percentage.
     *
     * <p>Only the whole match and the one mandatory group are safe to read. Java can leave an
     * optional group holding text from an earlier, rejected position.
     */
    private static final Pattern AMOUNT = Pattern.compile(
            "(?<![0-9A-Z.,/])(?:₹|RS\\.?|INR)?\\s?-?(?<![0-9]-)"
                    + "((?:[0-9]{1,3}(?:,[0-9]{2,3})++|[0-9]++)(?:\\.[0-9]{1,2}+)?+)"
                    + "(?![0-9A-Z]|[.,/\\-][0-9]|\\s?%)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CURRENCY = Pattern.compile("^(₹|RS|INR)", Pattern.CASE_INSENSITIVE);
    private static final Pattern MONEY_NUMBER = Pattern.compile(".*,.*|.*\\.[0-9]{2}");

    public static PatternScan of(String text) {
        Set<String> valid = new TreeSet<>();
        Set<String> invalid = new TreeSet<>();
        findGstins(text, valid, invalid);
        return new PatternScan(valid, invalid, findInvoiceNumbers(text), findDates(text), findAmounts(text));
    }

    private static void findGstins(String text, Set<String> valid, Set<String> invalid) {
        for (Matcher matcher = GSTIN.matcher(text); matcher.find(); ) {
            if (Gstin.isValid(matcher.group())) {
                valid.add(matcher.group());
            } else {
                invalid.add(matcher.group());
            }
        }
        for (Matcher matcher = LOOSE_GSTIN.matcher(text); matcher.find(); ) {
            String candidate = matcher.group(1).replace(" ", "");
            if (Gstin.isValid(candidate)) {
                valid.add(candidate);
            }
        }
    }

    private static Set<String> findInvoiceNumbers(String text) {
        Set<String> found = new TreeSet<>();
        for (Matcher matcher = INVOICE_NUMBER.matcher(text); matcher.find(); ) {
            String number = matcher.group(1).toUpperCase(Locale.ENGLISH);
            if (findDates(number).isEmpty()) {
                found.add(number);
            }
        }
        return found;
    }

    private static Set<LocalDate> findDates(String text) {
        Set<LocalDate> found = new TreeSet<>();
        for (Matcher matcher = DAY_FIRST_DATE.matcher(text); matcher.find(); ) {
            addDate(found, matcher.group(4), Integer.parseInt(matcher.group(3)), matcher.group(1));
        }
        for (Matcher matcher = ISO_DATE.matcher(text); matcher.find(); ) {
            addDate(found, matcher.group(1), Integer.parseInt(matcher.group(2)), matcher.group(3));
        }
        for (Matcher matcher = DAY_MONTH_NAME_DATE.matcher(text); matcher.find(); ) {
            addDate(found, matcher.group(3), monthNumber(matcher.group(2)), matcher.group(1));
        }
        for (Matcher matcher = MONTH_NAME_FIRST_DATE.matcher(text); matcher.find(); ) {
            addDate(found, matcher.group(3), monthNumber(matcher.group(1)), matcher.group(2));
        }
        return found;
    }

    private static int monthNumber(String name) {
        return MONTH_NUMBERS.get(name.toUpperCase(Locale.ENGLISH));
    }

    private static void addDate(Set<LocalDate> found, String year, int month, String day) {
        int fullYear = year.length() == 2 ? 2000 + Integer.parseInt(year) : Integer.parseInt(year);
        try {
            found.add(LocalDate.of(fullYear, month, Integer.parseInt(day)));
        } catch (DateTimeException e) {
            // Digits such as 45/13/2026 only look like a date.
        }
    }

    /** A bare whole number could be a quantity or a code, so it needs a currency, comma or decimals. */
    private static NavigableSet<BigDecimal> findAmounts(String text) {
        NavigableSet<BigDecimal> found = new TreeSet<>();
        for (Matcher matcher = AMOUNT.matcher(text); matcher.find(); ) {
            String number = matcher.group(1);
            if (CURRENCY.matcher(matcher.group()).find() || MONEY_NUMBER.matcher(number).matches()) {
                found.add(new BigDecimal(number.replace(",", "")));
            }
        }
        return found;
    }

    /** Largest first, because totals matter most to a reader. */
    public List<BigDecimal> amountsLargestFirst() {
        return List.copyOf(amounts.descendingSet());
    }
}
