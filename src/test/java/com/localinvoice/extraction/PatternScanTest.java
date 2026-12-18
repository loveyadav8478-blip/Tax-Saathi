package com.localinvoice.extraction;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PatternScanTest {

    private static final String GSTIN = "32AAAAA0000A1ZB";

    @ParameterizedTest
    @ValueSource(strings = {"GSTIN: 32AAAAA0000A1ZB", "GSTIN32AAAAA0000A1ZB", "GSTIN 32 AAAAA 0000 A 1 Z B",
            "(32AAAAA0000A1ZB)", "32AAAAA0000A1ZB/Kerala"})
    void findsGstinHoweverItIsPrinted(String text) {
        assertThat(PatternScan.of(text).gstins()).containsExactly(GSTIN);
        assertThat(PatternScan.of(text).invalidGstins()).isEmpty();
    }

    @Test
    void keepsGstinWithWrongChecksumApart() {
        PatternScan scan = PatternScan.of("GSTIN 32AAAAA0000A1ZX");
        assertThat(scan.gstins()).isEmpty();
        assertThat(scan.invalidGstins()).containsExactly("32AAAAA0000A1ZX");
    }

    @ParameterizedTest
    @ValueSource(strings = {"05/11/2026", "5/11/26", "05-11-2026", "05.11.2026", "2026-11-05", "05-Nov-2026",
            "5 November 2026", "05 Nov 26", "5th Nov, 2026", "Nov 5, 2026", "November 05, 2026", "5-NOV-26",
            "05/11/2026, 22:11:37", "Dt.05/11/2026"})
    void readsIndianDatesDayFirst(String text) {
        assertThat(PatternScan.of(text).dates()).containsExactly(LocalDate.of(2026, 11, 5));
    }

    @ParameterizedTest
    @ValueSource(strings = {"45/13/2026", "123-4567890-1234567", "10099999000011", "31/02/2026", "HSN 8544 12"})
    void ignoresDigitsThatAreNotDates(String text) {
        assertThat(PatternScan.of(text).dates()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Total 1,40,314.00 | 140314.00",
            "Rs. 500 | 500",
            "Rs.500/- | 500",
            "₹560.50 | 560.50",
            "-₹25.00 | 25.00",
            "₹-25.00 | 25.00",
            "INR 1,234.5 | 1234.5",
            "(0.40) | 0.40",
            "12,000 | 12000",
            "475.00, | 475.00",
            "Pay 99.00. | 99.00"})
    void readsAmounts(String text, BigDecimal expected) {
        assertThat(PatternScan.of(text).amounts()).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"9.00%", "18 %", "05.11.2026", "11.09.26", "Qty 12", "600001", "B0ABCD1234",
            "version 1.2.3", "SBE/26-27/0142"})
    void ignoresNumbersThatAreNotMoney(String text) {
        assertThat(PatternScan.of(text).amounts()).isEmpty();
    }

    /** Java once carried ".09" from the rejected date over to the lone 1, giving 1.09. */
    @Test
    void doesNotMixDigitsFromADateIntoTheNextNumber() {
        assertThat(PatternScan.of("Invoice Date : 11.09.2026\n1 Desk lamp Rs. 5").amounts())
                .containsExactly(new BigDecimal("5"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Invoice No: SBE/26-27/0142 Date: 05/11/2026 | SBE/26-27/0142",
            "Invoice Number : SHP1-20455 | SHP1-20455",
            "INVOICE NO. 4410 | 4410",
            "Invoice # EDS-2026-00871 | EDS-2026-00871"})
    void findsInvoiceNumber(String text, String expected) {
        assertThat(PatternScan.of(text).invoiceNumbers()).containsExactly(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Invoice No Date", "Invoice No: 05/11/2026", "Invoice Number\n4410", "Invoice Details : TN-1",
            "Invoice note 1234"})
    void doesNotInventInvoiceNumbers(String text) {
        assertThat(PatternScan.of(text).invoiceNumbers()).isEmpty();
    }
}
