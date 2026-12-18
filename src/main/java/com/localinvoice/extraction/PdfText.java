package com.localinvoice.extraction;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;

/** The text of a PDF, page by page, with lookups that ignore formatting differences. */
public final class PdfText {

    /** Fewer letters and digits per page than this means the pages are images. */
    private static final int MIN_CHARACTERS_PER_PAGE = 50;

    private static final Pattern NUMBER = Pattern.compile("[0-9][0-9,]*(\\.[0-9]+)?");

    private static final List<String> DATE_PATTERNS = List.of(
            "dd/MM/yyyy", "d/M/yyyy", "dd-MM-yyyy", "d-M-yyyy", "dd.MM.yyyy", "yyyy-MM-dd",
            "dd/MM/yy", "dd-MM-yy", "dd.MM.yy",
            "dd MMM yyyy", "d MMM yyyy", "dd-MMM-yyyy", "d-MMM-yyyy", "dd-MMM-yy", "d-MMM-yy",
            "dd MMMM yyyy", "d MMMM yyyy", "MMM d, yyyy", "MMM dd, yyyy", "MMMM d, yyyy",
            "MMMM dd, yyyy", "d MMM, yyyy", "dd MMM, yyyy", "d MMMM, yyyy");

    private final boolean passwordProtected;
    private final List<String> pages;
    private final String compactText;
    private final Set<BigDecimal> numbers;

    private PdfText(boolean passwordProtected, List<String> pages) {
        this.passwordProtected = passwordProtected;
        this.pages = List.copyOf(pages);
        this.compactText = compact(text());
        this.numbers = findNumbers(text());
    }

    /** Throws when the content is not a readable PDF. A password is reported, not thrown. */
    public static PdfText read(byte[] content) throws IOException {
        try (PDDocument document = Loader.loadPDF(content)) {
            PDFTextStripper stripper = new ColumnAwareStripper();
            List<String> pages = new ArrayList<>();
            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                pages.add(stripper.getText(document));
            }
            return new PdfText(false, pages);
        } catch (InvalidPasswordException e) {
            return new PdfText(true, List.of());
        }
    }

    static PdfText ofPages(String... pages) {
        return new PdfText(false, List.of(pages));
    }

    public boolean passwordProtected() {
        return passwordProtected;
    }

    public List<String> pages() {
        return pages;
    }

    public int pageCount() {
        return pages.size();
    }

    public String text() {
        return String.join("\n", pages);
    }

    public boolean hasTextLayer() {
        int characterCount = text().replaceAll("[^\\p{L}\\p{N}]", "").length();
        return characterCount >= (long) MIN_CHARACTERS_PER_PAGE * pageCount();
    }

    public boolean containsText(String value) {
        return compactText.contains(compact(value));
    }

    /** True when the words stand together, not on two sides of a gap between columns. */
    public boolean containsPhrase(String value) {
        return findsPhrase(value, "(?![\\p{L}\\p{N}])");
    }

    /** True for "Desk calendar 2027   4910": the first number ends the description, the second is the HSN code. */
    boolean endsDescription(String description, String digits) {
        return findsPhrase(description + " " + digits, "\\s+(?:[0-9]{4}|[0-9]{6}|[0-9]{8})(?![\\p{L}\\p{N}.,/-])");
    }

    private boolean findsPhrase(String value, String whatFollows) {
        String words = Arrays.stream(value.strip().split("\\s+"))
                .map(Pattern::quote)
                .collect(Collectors.joining("(?: {1,2}|\\s*\\n\\s*)"));
        return Pattern.compile("(?<![\\p{L}\\p{N}])" + words + whatFollows,
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text()).find();
    }

    /** Ignores the sign, because discounts and round-offs are printed in many ways. */
    public boolean containsAmount(BigDecimal value) {
        return numbers.contains(value.abs());
    }

    public boolean containsDate(LocalDate date) {
        for (String pattern : DATE_PATTERNS) {
            String printed = date.format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH));
            if (containsText(printed)) {
                return true;
            }
        }
        return false;
    }

    private static String compact(String text) {
        return text.replaceAll("[\\s\\u00A0]+", "").toUpperCase(Locale.ENGLISH);
    }

    /** A TreeSet compares by value, so 1180 and 1180.00 count as the same number. */
    private static Set<BigDecimal> findNumbers(String text) {
        Set<BigDecimal> found = new TreeSet<>();
        Matcher matcher = NUMBER.matcher(text);
        while (matcher.find()) {
            found.add(new BigDecimal(matcher.group().replace(",", "")));
        }
        return found;
    }
}
