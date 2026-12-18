package com.localinvoice.validation;

import com.localinvoice.validation.InvoiceValues.Amounts;
import com.localinvoice.validation.InvoiceValues.Line;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** How closely GST amounts must agree. Suppliers round each line, so exact equality is too strict. */
public final class Arithmetic {

    private static final BigDecimal ONE_RUPEE = BigDecimal.ONE;
    private static final BigDecimal SMALL_DIFFERENCE = new BigDecimal("0.10");
    private static final BigDecimal PER_LINE = new BigDecimal("0.05");
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private Arithmetic() {
    }

    /**
     * Value, taxes, cess and round-off must make up the total. A whole rupee of difference is
     * allowed only when the total is rounded and no round-off is stated. Otherwise a round-off with
     * the wrong sign would pass.
     */
    public static boolean totalFits(Amounts amounts) {
        BigDecimal sum = amounts.sumBeforeRounding();
        if (sum == null || amounts.total() == null || amounts.roundOff() == null) {
            return false;
        }
        boolean silentlyRounded = amounts.roundOff().signum() == 0 && isWhole(amounts.total());
        return isClose(sum.add(amounts.roundOff()), amounts.total(), silentlyRounded ? ONE_RUPEE : SMALL_DIFFERENCE);
    }

    /** A sum over many lines may drift by a few paise per line, but never by more than a rupee. */
    public static boolean sumFits(BigDecimal sumOfLines, BigDecimal stated, int lineCount) {
        BigDecimal tolerance = PER_LINE.multiply(BigDecimal.valueOf(lineCount)).max(SMALL_DIFFERENCE).min(ONE_RUPEE);
        return isClose(sumOfLines, stated, tolerance);
    }

    /** True when every total agrees with the lines, as far as the lines state it. */
    public static boolean linesFit(Amounts amounts, List<Line> lines) {
        return agrees(InvoiceValues.sumOf(lines, Line::taxableValue), amounts.taxableValue(), lines.size())
                && taxesFit(amounts, lines);
    }

    private static boolean taxesFit(Amounts amounts, List<Line> lines) {
        BigDecimal lineTax = InvoiceValues.sumOf(lines, Line::tax);
        if (lineTax == null) {
            return true;
        }
        if (amounts.cgst() == null || amounts.sgst() == null || amounts.igst() == null) {
            return false;
        }
        return sumFits(lineTax, amounts.cgst().add(amounts.sgst()).add(amounts.igst()), lines.size());
    }

    private static boolean agrees(BigDecimal sumOfLines, BigDecimal stated, int lineCount) {
        return sumOfLines != null && stated != null && sumFits(sumOfLines, stated, lineCount);
    }

    public static BigDecimal percentOf(BigDecimal rate, BigDecimal value) {
        return value.multiply(rate).divide(HUNDRED, 2, RoundingMode.HALF_UP);
    }

    public static boolean isCloseForLine(BigDecimal first, BigDecimal second) {
        return isClose(first, second, PER_LINE);
    }

    public static boolean isNearlyEqual(BigDecimal first, BigDecimal second) {
        return isClose(first, second, SMALL_DIFFERENCE);
    }

    private static boolean isClose(BigDecimal first, BigDecimal second, BigDecimal tolerance) {
        return first.subtract(second).abs().compareTo(tolerance) <= 0;
    }

    private static boolean isWhole(BigDecimal value) {
        return value.stripTrailingZeros().scale() <= 0;
    }
}
