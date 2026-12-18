package com.localinvoice.extraction;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns values as printed on an invoice into typed ones. Empty means the text is not readable as that type. */
final class PrintedValue {

    private static final Pattern CURRENCY = Pattern.compile("RS\\.?|INR|₹", Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMBER = Pattern.compile("[0-9][0-9,]*(?:\\.[0-9]+)?|\\.[0-9]+");

    private PrintedValue() {
    }

    /** Reads "Rs. 1,23,456.50", "-₹25.00", "(0.40)" and "500/-". Two different numbers are ambiguous. */
    static Optional<BigDecimal> amount(String printed) {
        // "Rs.560.50" must not be read as .560 and .50.
        String text = CURRENCY.matcher(printed).replaceAll(" ");
        Matcher matcher = NUMBER.matcher(text);
        if (!matcher.find()) {
            return Optional.empty();
        }
        BigDecimal value = new BigDecimal(matcher.group().replace(",", ""));
        String before = text.substring(0, matcher.start());
        if (matcher.find()) {
            return Optional.empty();
        }
        boolean negative = before.contains("-") || before.contains("(");
        return Optional.of(negative ? value.negate() : value);
    }

    static Optional<LocalDate> date(String printed) {
        Set<LocalDate> dates = PatternScan.of(printed).dates();
        return dates.size() == 1 ? Optional.of(dates.iterator().next()) : Optional.empty();
    }
}
