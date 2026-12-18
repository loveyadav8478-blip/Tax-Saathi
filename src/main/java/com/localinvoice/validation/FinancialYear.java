package com.localinvoice.validation;

import java.time.YearMonth;

/** The GST financial year runs from April to March, so December 2026 is in "2026-27". */
public final class FinancialYear {

    private FinancialYear() {
    }

    public static String of(YearMonth month) {
        int startYear = month.getMonthValue() >= 4 ? month.getYear() : month.getYear() - 1;
        return String.format("%d-%02d", startYear, (startYear + 1) % 100);
    }
}
