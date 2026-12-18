package com.localinvoice.extraction;

import com.localinvoice.validation.States;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Values whose meaning is certain, because a caption with a colon stands right before them. */
public final class Captions {

    /** Also the footnote "Service Accounting Code: 998319". A table heading has no colon. */
    private static final Pattern ITEM_CODE = Pattern.compile(
            "\\b(?:HSN|SAC|SERVICE ACCOUNTING)(?:\\s*/\\s*SAC)?(?:\\s+CODE)?\\s*:\\s*([0-9]{4,8})(?![0-9])",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PLACE_OF_SUPPLY = Pattern.compile(
            "\\bPLACE OF SUPPLY\\s*:\\s*(.+?)(?= {3}|$)", Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);

    private static final Pattern SELLER = Pattern.compile("\\bSOLD\\s+BY\\s*:", Pattern.CASE_INSENSITIVE);
    private static final Pattern BUYER = Pattern.compile(
            "(?:(?<=^)|(?<= {3}))[ ]*(?:BILL(?:ED)?\\s+TO|SHIP(?:PED)?\\s+TO|BUYER|CONSIGNEE|CUSTOMER)(?:\\s*\\([^)\\n]*\\))?\\s*:",
            Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);

    private Captions() {
    }

    static Set<String> sellers(PdfText pdf) {
        return namesAfter(SELLER, pdf);
    }

    static Set<String> buyers(PdfText pdf) {
        return namesAfter(BUYER, pdf);
    }

    /** The name stands beside the caption or, when that cell is empty, at the start of the next line. */
    private static Set<String> namesAfter(Pattern caption, PdfText pdf) {
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        Matcher matcher = caption.matcher(pdf.text());
        while (matcher.find()) {
            String rest = pdf.text().substring(matcher.end());
            String beside = firstCell(rest);
            boolean startsLine = pdf.text().lastIndexOf('\n', matcher.start()) == matcher.start() - 1;
            String name = !beside.isEmpty() || !startsLine ? beside
                    : firstCell(rest.lines().skip(1).findFirst().orElse(""));
            if (name.matches("(?s).*\\p{L}{2}.*") && !name.contains(":")) {
                names.add(name);
            }
        }
        return names;
    }

    /** The text up to the end of the line or the next column. */
    private static String firstCell(String text) {
        return text.lines().findFirst().orElse("").replaceFirst(" {3,}.*$", "").strip();
    }

    /** HSN and SAC codes. */
    public static Set<String> itemCodes(PdfText pdf) {
        Set<String> codes = new TreeSet<>();
        Matcher matcher = ITEM_CODE.matcher(pdf.text());
        while (matcher.find()) {
            codes.add(matcher.group(1));
        }
        return codes;
    }

    /** The state code, or empty when the invoice names no place or several. */
    public static Optional<String> placeOfSupply(PdfText pdf) {
        Set<String> places = new TreeSet<>();
        Matcher matcher = PLACE_OF_SUPPLY.matcher(pdf.text());
        while (matcher.find()) {
            States.codeOf(matcher.group(1).strip()).ifPresent(places::add);
        }
        return places.size() == 1 ? Optional.of(places.iterator().next()) : Optional.empty();
    }
}
