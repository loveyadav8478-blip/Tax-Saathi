package com.localinvoice.extraction;

import com.localinvoice.intake.UnsupportedReason;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Recognises readable documents that the MVP must not treat as a tax invoice.
 *
 * <p>Ordinary invoices mention credit notes and reverse charge in their small print, so a keyword
 * counts only in the title area or as a "Yes" answer.
 */
public final class DocumentTypeCheck {

    private static final int TITLE_LINES = 12;
    private static final int MAX_TITLE_LENGTH = 80;

    private static final Pattern CREDIT_OR_DEBIT_NOTE = ignoringCase("\\b(CREDIT|DEBIT)\\s+(NOTE|MEMO)\\b");
    private static final Pattern NOTE_NUMBER = ignoringCase("\\b(CREDIT|DEBIT)\\s+NOTE\\s*(NO\\b|NUMBER|#)");
    private static final Pattern BILL_OF_SUPPLY = ignoringCase("\\bBILL\\s+OF\\s+SUPPLY\\b");
    private static final Pattern BILL_OF_ENTRY = ignoringCase("\\bBILL\\s+OF\\s+ENTRY\\b");
    private static final Pattern INVOICE = ignoringCase("\\bINVOICE\\b");
    private static final Pattern GST_TAX = ignoringCase("\\b(CGST|SGST|UTGST|IGST)\\b");
    private static final Pattern REVERSE_CHARGE_YES = ignoringCase(
            "\\bREVERSE\\s+CHARGE(\\s+(BASIS|MECHANISM|APPLICABLE))*"
                    + "\\s*(\\(?\\s*Y(ES)?\\s*/\\s*NO?\\s*\\)?)?\\s*[?:\\-–]*\\s*Y(ES)?\\b(?!\\s*/)");
    private static final Pattern FIRST_PAGE_MARK = ignoringCase("\\bPAGE\\s*:?\\s*(NO\\.?\\s*:?\\s*)?1\\s*(OF|/)\\s*[0-9]+");

    private DocumentTypeCheck() {
    }

    /** Empty when nothing speaks against reading the document as one tax invoice. */
    public static Optional<UnsupportedReason> findProblem(PdfText pdf) {
        String text = pdf.text();
        List<String> titles = titleLines(pdf);
        if (holdsSeveralInvoices(pdf)) {
            return Optional.of(UnsupportedReason.MULTIPLE_INVOICES);
        }
        if (isCreditOrDebitNote(titles, text)) {
            return Optional.of(UnsupportedReason.CREDIT_OR_DEBIT_NOTE);
        }
        if (REVERSE_CHARGE_YES.matcher(text).find()) {
            return Optional.of(UnsupportedReason.REVERSE_CHARGE);
        }
        if (isBillOfSupply(titles, text)) {
            return Optional.of(UnsupportedReason.BILL_OF_SUPPLY);
        }
        if (anyMatch(titles, BILL_OF_ENTRY)) {
            return Optional.of(UnsupportedReason.IMPORT);
        }
        PatternScan scan = PatternScan.of(text);
        if (scan.gstins().isEmpty() && scan.invalidGstins().isEmpty()) {
            return Optional.of(UnsupportedReason.UNREGISTERED_SUPPLIER);
        }
        return Optional.empty();
    }

    /**
     * True when two pages carry different invoice numbers or name different businesses, or when
     * several pages each call themselves page 1. Printed copies of one invoice repeat its number, so they do not count.
     */
    public static boolean holdsSeveralInvoices(PdfText pdf) {
        List<Set<String>> numbersByPage = new ArrayList<>();
        for (String page : pdf.pages()) {
            numbersByPage.add(PatternScan.of(page).invoiceNumbers());
        }
        for (int first = 0; first < numbersByPage.size(); first++) {
            for (int second = first + 1; second < numbersByPage.size(); second++) {
                Set<String> a = numbersByPage.get(first);
                Set<String> b = numbersByPage.get(second);
                boolean bothNumbered = !a.isEmpty() && !b.isEmpty();
                boolean bothFirstPages = FIRST_PAGE_MARK.matcher(pdf.pages().get(first)).find()
                        && FIRST_PAGE_MARK.matcher(pdf.pages().get(second)).find();
                if ((bothNumbered || bothFirstPages) && Collections.disjoint(a, b)) {
                    return true;
                }
                // The pages of one invoice name the same supplier, or none at all.
                Set<String> businesses = PatternScan.of(pdf.pages().get(first)).gstins();
                Set<String> others = PatternScan.of(pdf.pages().get(second)).gstins();
                if (!businesses.isEmpty() && !others.isEmpty() && Collections.disjoint(businesses, others)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isCreditOrDebitNote(List<String> titles, String text) {
        for (String title : titles) {
            if (CREDIT_OR_DEBIT_NOTE.matcher(title).find() && !INVOICE.matcher(title).find()) {
                return true;
            }
        }
        return NOTE_NUMBER.matcher(text).find();
    }

    /** Some sellers title every invoice "Tax Invoice/Bill of Supply/Cash Memo". Those that charge GST are fine. */
    private static boolean isBillOfSupply(List<String> titles, String text) {
        if (!anyMatch(titles, BILL_OF_SUPPLY)) {
            return false;
        }
        boolean alsoCalledInvoice = anyMatch(titles, INVOICE);
        boolean chargesGst = GST_TAX.matcher(text).find();
        return !alsoCalledInvoice || !chargesGst;
    }

    private static boolean anyMatch(List<String> lines, Pattern pattern) {
        for (String line : lines) {
            if (pattern.matcher(line).find()) {
                return true;
            }
        }
        return false;
    }

    /** Short lines at the top of the first page. Long ones are sentences, not titles. */
    private static List<String> titleLines(PdfText pdf) {
        return pdf.pages().getFirst().lines()
                .map(String::strip)
                .filter(line -> !line.isEmpty())
                .limit(TITLE_LINES)
                .filter(line -> line.length() <= MAX_TITLE_LENGTH)
                .toList();
    }

    private static Pattern ignoringCase(String regex) {
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
    }
}
