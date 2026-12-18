package com.localinvoice.extraction;

import com.localinvoice.validation.Arithmetic;
import com.localinvoice.validation.InvoiceValues;
import com.localinvoice.validation.InvoiceValues.Amounts;
import com.localinvoice.validation.InvoiceValues.Line;
import com.localinvoice.validation.Issue;
import com.localinvoice.validation.Issue.Rule;
import com.localinvoice.validation.States;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Compares the model's values with what can be found without a model. Where a rule can decide, it
 * picks the value and says so in a warning. Where no rule can, it raises an error for a person.
 */
final class DisagreementResolver {

    private static final BigDecimal ONE_RUPEE = BigDecimal.ONE;

    private static final String NUMBER_CAPTION =
            "(?:\\bINVOICE|(?<!WAY|WAY[ -])\\bBILL)\\s*(?:NUMBER|NO\\b|#)[\\s:.#-]*";
    private static final Pattern DATE_CAPTION = Pattern.compile(
            "\\b(INVOICE|BILL)\\s*(DATE|DT\\b)|(?<![A-Z][ .-])\\bDATED?\\b(?=\\s*:)", Pattern.CASE_INSENSITIVE);

    /** Every rate in use since 2017, so that older invoices fit too. */
    private static final List<BigDecimal> GST_RATES = Stream.of(
            "0.10", "0.25", "1.00", "1.50", "3.00", "5.00", "6.00", "7.50", "12.00", "18.00", "28.00", "40.00")
            .map(BigDecimal::new).toList();
    private static final int MAX_NAME_LENGTH = 200;

    private final PdfText pdf;
    private final PatternScan scan;
    private final String clientGstin;
    private final List<Issue> issues;

    private DisagreementResolver(PdfText pdf, String clientGstin, List<Issue> issues) {
        this.pdf = pdf;
        this.scan = PatternScan.of(pdf.text());
        this.clientGstin = clientGstin;
        this.issues = issues;
    }

    static ExtractedInvoice resolve(PdfText pdf, String clientGstin, ExtractedInvoice read) {
        List<Issue> issues = new ArrayList<>(read.issues());
        DisagreementResolver resolver = new DisagreementResolver(pdf, clientGstin, issues);
        InvoiceValues values = resolver.resolveGstins(read.values());
        values = values.withSupplierName(resolver.checkSupplierName(values.supplierName()));
        values = values.withPlaceOfSupply(resolver.checkPlaceOfSupply(values.placeOfSupply()));
        resolver.checkInvoiceNumber(values);
        resolver.checkInvoiceDate(values);
        values = values.withLines(resolver.placeItemCodes(values.lines()));
        values = values.withLines(resolver.repairOneLine(values.amounts(), values.lines()));
        values = resolver.resolveAmounts(values);
        values = values.withLines(resolver.completeRates(values.lines()));
        return new ExtractedInvoice(values, List.copyOf(issues));
    }

    /** The client is the buyer. If two GSTINs are printed and one is the client's, the other is the supplier's. */
    private InvoiceValues resolveGstins(InvoiceValues values) {
        String supplier = values.supplierGstin();
        if (!scan.gstins().contains(clientGstin)) {
            if (scan.gstins().size() == 1 && scan.invalidGstins().isEmpty()) {
                // A tax invoice must show its supplier's GSTIN, so a single one can only be that.
                return values.withGstins(chooseSupplier(scan.gstins().iterator().next(), supplier), null);
            }
            String buyer = Objects.equals(values.buyerGstin(), supplier) ? null : values.buyerGstin();
            return values.withGstins(supplier, buyer);
        }
        Set<String> others = new TreeSet<>(scan.gstins());
        others.remove(clientGstin);
        if (others.size() == 1 && scan.invalidGstins().isEmpty()) {
            return values.withGstins(chooseSupplier(others.iterator().next(), supplier), clientGstin);
        }
        if (others.size() > 1) {
            issues.add(Issue.error(Rule.SOURCES_DISAGREE, "supplierGstin",
                    "one of " + String.join(", ", others), supplier));
        }
        return values.withGstins(clientGstin.equals(supplier) ? null : supplier, clientGstin);
    }

    private String chooseSupplier(String onlyCandidate, String read) {
        if (!onlyCandidate.equals(read)) {
            dropIssuesAbout("supplierGstin");
            issues.add(Issue.warning(Rule.CORRECTED_BY_RULE, "supplierGstin",
                    onlyCandidate + ", the only GSTIN that can be the supplier's", read));
        }
        return onlyCandidate;
    }

    /**
     * "Sold by" names the seller for certain, while a model can take the address or add the customer.
     * Without it, at least the buyer's name is recognised.
     */
    private String checkSupplierName(String read) {
        Set<String> sellers = Captions.sellers(pdf);
        if (sellers.size() == 1 && sellers.iterator().next().length() <= MAX_NAME_LENGTH) {
            String seller = sellers.iterator().next();
            if (!seller.equalsIgnoreCase(read)) {
                dropIssuesAbout("supplierName");
                issues.add(Issue.warning(Rule.CORRECTED_BY_RULE, "supplierName",
                        seller + ", printed after \"Sold by\"", read));
                return seller;
            }
            return read;
        }
        if (read != null && Captions.buyers(pdf).stream().anyMatch(buyer -> startsWithName(buyer, read))) {
            issues.add(Issue.error(Rule.SOURCES_DISAGREE, "supplierName", "the seller, not the buyer", read));
        }
        return read;
    }

    /** "Demo Traders, Thrissur" starts with the name "Demo Traders", but not with "Demo Trade". */
    private static boolean startsWithName(String text, String name) {
        return text.regionMatches(true, 0, name, 0, name.length())
                && (text.length() == name.length() || !Character.isLetterOrDigit(text.charAt(name.length())));
    }

    /** A model can take the place of delivery, which may be another state. */
    private String checkPlaceOfSupply(String read) {
        Optional<String> printed = Captions.placeOfSupply(pdf);
        if (printed.isEmpty() || printed.get().equals(read)) {
            return read;
        }
        dropIssuesAbout("placeOfSupply");
        issues.add(Issue.warning(Rule.CORRECTED_BY_RULE, "placeOfSupply",
                States.codeAndName(printed.get()) + ", printed after \"Place of supply\"", read));
        return printed.get();
    }

    /** The tax shows the rate, because GST has only a few. */
    private List<Line> completeRates(List<Line> read) {
        List<Line> lines = new ArrayList<>();
        for (Line line : read) {
            Line completed = line;
            if (line.gstRate() == null && line.taxableValue() != null && line.tax() != null && line.tax().signum() > 0) {
                List<BigDecimal> rates = GST_RATES.stream().filter(rate -> Arithmetic.isCloseForLine(
                        Arithmetic.percentOf(rate, line.taxableValue()), line.tax())).toList();
                if (rates.size() == 1) {
                    String field = "lines[" + (lines.size() + 1) + "].gstRate";
                    dropIssuesAbout(field);
                    issues.add(Issue.warning(Rule.CORRECTED_BY_RULE, field,
                            rates.getFirst() + ", the only GST rate that gives the tax " + line.tax(), null));
                    completed = line.withGstRate(rates.getFirst());
                }
            }
            lines.add(completed);
        }
        return lines;
    }

    /** Confirmed when the whole number stands right after a caption such as "Invoice No". */
    private void checkInvoiceNumber(InvoiceValues values) {
        String number = values.invoiceNumber();
        if (number == null) {
            return;
        }
        String printed = wholeNumber(number);
        if (find(NUMBER_CAPTION + printed)) {
            return;
        }
        if (!scan.invoiceNumbers().isEmpty()) {
            issues.add(Issue.error(Rule.SOURCES_DISAGREE, "invoiceNumber",
                    String.join(" or ", scan.invoiceNumbers()) + ", printed after \"Invoice No\"", number));
        } else if (!find("(?<![A-Z0-9/-])" + printed)) {
            issues.add(Issue.error(Rule.SOURCES_DISAGREE, "invoiceNumber", "the whole number, not a part of it", number));
        } else {
            issues.add(Issue.warning(Rule.NOT_CONFIRMED, "invoiceNumber", "a number right after \"Invoice No\"", number));
        }
    }

    /** Allows spaces anywhere, and refuses a match that stops in the middle of a longer number. */
    private static String wholeNumber(String number) {
        StringBuilder pattern = new StringBuilder();
        for (char character : number.replace(" ", "").toCharArray()) {
            pattern.append(Pattern.quote(String.valueOf(character))).append("[ ]*");
        }
        return pattern + "(?![A-Z0-9]|[/-][A-Z0-9])";
    }

    private void checkInvoiceDate(InvoiceValues values) {
        if (values.invoiceDate() == null || scan.dates().size() == 1) {
            return;
        }
        Set<LocalDate> captioned = new TreeSet<>();
        Matcher matcher = DATE_CAPTION.matcher(pdf.text());
        while (matcher.find()) {
            int lineEnd = pdf.text().indexOf('\n', matcher.end());
            String rest = pdf.text().substring(matcher.end(), lineEnd < 0 ? pdf.text().length() : lineEnd);
            captioned.addAll(firstDate(rest));
        }
        if (captioned.contains(values.invoiceDate()) && captioned.size() == 1) {
            return;
        }
        if (captioned.isEmpty()) {
            issues.add(Issue.warning(Rule.NOT_CONFIRMED, "invoiceDate", "a date right after \"Invoice date\"",
                    values.invoiceDate()));
        } else {
            issues.add(Issue.error(Rule.SOURCES_DISAGREE, "invoiceDate",
                    captioned + ", printed after \"Date\"", values.invoiceDate()));
        }
    }

    private static Set<LocalDate> firstDate(String text) {
        for (int length = 6; length <= Math.min(text.length(), 24); length++) {
            Set<LocalDate> dates = PatternScan.of(text.substring(0, length)).dates();
            boolean complete = length == text.length() || !Character.isLetterOrDigit(text.charAt(length));
            if (!dates.isEmpty() && complete) {
                return dates;
            }
        }
        return Set.of();
    }

    /**
     * Some invoices print the code outside the table, where a model misses it. It belongs to the only
     * item without one. When that is not clear, a person has to decide, because the code goes into
     * the GST return.
     */
    private List<Line> placeItemCodes(List<Line> lines) {
        Set<String> unused = Captions.itemCodes(pdf);
        List<Integer> withoutCode = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).hsnSac() == null) {
                withoutCode.add(i);
            } else {
                unused.remove(lines.get(i).hsnSac());
            }
        }
        if (unused.isEmpty() || lines.isEmpty()) {
            return lines;
        }
        String codes = String.join(", ", unused);
        if (unused.size() > 1 || withoutCode.size() != 1) {
            issues.add(Issue.error(Rule.SOURCES_DISAGREE, "lines",
                    "an item with the printed HSN or SAC code " + codes, null));
            return lines;
        }
        int index = withoutCode.getFirst();
        String field = "lines[" + (index + 1) + "].hsnSac";
        dropIssuesAbout(field);
        issues.add(Issue.warning(Rule.CORRECTED_BY_RULE, field, codes + ", the only printed code without an item", null));
        List<Line> completed = new ArrayList<>(lines);
        completed.set(index, lines.get(index).withHsnSac(codes));
        return completed;
    }

    /**
     * When the invoice's own totals agree and only one item can be wrong, the other items show what it
     * must be. Its GST rate and the printed text have to confirm the result.
     */
    private List<Line> repairOneLine(Amounts amounts, List<Line> read) {
        if (amounts.sumBeforeRounding() == null || amounts.total() == null || !Arithmetic.totalFits(amounts)
                || read.isEmpty() || Arithmetic.linesFit(amounts, read) && read.stream().noneMatch(Line::isIncomplete)) {
            return read;
        }
        List<Line> lines = read.stream().map(DisagreementResolver::zeroIfUntaxed).toList();
        List<List<Line>> repaired = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            List<Line> others = new ArrayList<>(lines);
            Line line = others.remove(i);
            if (others.stream().anyMatch(Line::isIncomplete)) {
                continue;
            }
            Line right = line.withAmounts(
                    amounts.taxableValue().subtract(sumOrZero(others, Line::taxableValue)),
                    sameAsBefore(line.cgst(), amounts.cgst().subtract(sumOrZero(others, Line::cgst))),
                    sameAsBefore(line.sgst(), amounts.sgst().subtract(sumOrZero(others, Line::sgst))),
                    sameAsBefore(line.igst(), amounts.igst().subtract(sumOrZero(others, Line::igst))));
            if (isConfirmed(right)) {
                others.add(i, right);
                repaired.add(others);
            }
        }
        if (repaired.size() != 1) {
            return read;
        }
        for (int i = 0; i < read.size(); i++) {
            String prefix = "lines[" + (i + 1) + "].";
            Line before = read.get(i);
            Line after = repaired.getFirst().get(i);
            report(prefix + "taxableValue", before.taxableValue(), after.taxableValue());
            report(prefix + "cgst", zeroIfNull(before.cgst()), zeroIfNull(after.cgst()));
            report(prefix + "sgst", zeroIfNull(before.sgst()), zeroIfNull(after.sgst()));
            report(prefix + "igst", zeroIfNull(before.igst()), zeroIfNull(after.igst()));
        }
        return repaired.getFirst();
    }

    private boolean isConfirmed(Line line) {
        for (BigDecimal amount : new BigDecimal[] {line.taxableValue(), line.cgst(), line.sgst(), line.igst()}) {
            if (amount != null && (amount.signum() < 0 || amount.signum() > 0 && !pdf.containsAmount(amount))) {
                return false;
            }
        }
        return line.taxableValue().signum() > 0 && line.gstRate() != null && line.tax() != null
                && Arithmetic.isCloseForLine(Arithmetic.percentOf(line.gstRate(), line.taxableValue()), line.tax());
    }

    /** A kind of tax that the invoice does not list stays empty. */
    private static BigDecimal sameAsBefore(BigDecimal before, BigDecimal after) {
        return before == null && after.signum() == 0 ? null : after;
    }

    private static BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO.setScale(2) : value;
    }

    /** Tries the lines as read first, then with fully discounted lines set to zero. */
    private InvoiceValues resolveAmounts(InvoiceValues values) {
        Optional<Amounts> amounts = findFittingAmounts(values.amounts(), values.lines());
        if (amounts.isPresent()) {
            return accept(values, amounts.get(), values.lines());
        }
        List<Line> withFreeLines = values.lines().stream().map(DisagreementResolver::zeroIfUntaxed).toList();
        if (withFreeLines.equals(values.lines())) {
            return values;
        }
        return findFittingAmounts(values.amounts(), withFreeLines)
                .map(fitting -> accept(values, fitting, withFreeLines))
                .orElse(values);
    }

    /**
     * Online sellers print free delivery as "33.90 -33.90 0.00". A line with a GST rate but no tax
     * has no taxable value, whatever price stands beside it.
     */
    private static Line zeroIfUntaxed(Line line) {
        boolean untaxed = line.gstRate() != null && line.gstRate().signum() > 0
                && line.tax() != null && line.tax().signum() == 0;
        return untaxed && line.taxableValue() != null && line.taxableValue().signum() != 0
                ? line.withTaxableValue(BigDecimal.ZERO.setScale(2)) : line;
    }

    /** Arithmetic decides, but only when exactly one set of totals agrees with itself and the lines. */
    private Optional<Amounts> findFittingAmounts(Amounts read, List<Line> lines) {
        if (fits(read, lines) && !hasUnstatedRounding(read)) {
            return Optional.of(read);
        }
        Set<Amounts> fitting = new LinkedHashSet<>();
        for (Amounts candidate : candidates(read, lines)) {
            if (fits(candidate, lines)) {
                fitting.add(candidate);
            }
        }
        fitting.remove(read);
        if (fitting.size() == 1) {
            return Optional.of(fitting.iterator().next());
        }
        return fits(read, lines) ? Optional.of(read) : Optional.empty();
    }

    private static boolean fits(Amounts amounts, List<Line> lines) {
        return Arithmetic.totalFits(amounts) && Arithmetic.linesFit(amounts, lines);
    }

    private InvoiceValues accept(InvoiceValues values, Amounts corrected, List<Line> lines) {
        Amounts read = values.amounts();
        report("taxableValue", read.taxableValue(), corrected.taxableValue());
        report("cgst", read.cgst(), corrected.cgst());
        report("sgst", read.sgst(), corrected.sgst());
        report("igst", read.igst(), corrected.igst());
        report("roundOff", read.roundOff(), corrected.roundOff());
        report("total", read.total(), corrected.total());
        for (int i = 0; i < lines.size(); i++) {
            report("lines[" + (i + 1) + "].taxableValue", values.lines().get(i).taxableValue(),
                    lines.get(i).taxableValue());
        }
        return values.withAmounts(corrected).withLines(lines);
    }

    private List<Amounts> candidates(Amounts read, List<Line> lines) {
        List<Amounts> candidates = new ArrayList<>();
        BigDecimal lineValue = InvoiceValues.sumOf(lines, Line::taxableValue);
        Amounts withValue = lineValue == null ? read : read.withTaxableValue(lineValue);
        candidates.add(withValue);
        if (InvoiceValues.sumOf(lines, Line::tax) != null) {
            BigDecimal cgst = sumOrZero(lines, Line::cgst);
            BigDecimal sgst = sumOrZero(lines, Line::sgst);
            BigDecimal igst = sumOrZero(lines, Line::igst);
            candidates.add(read.withTaxes(cgst, sgst, igst));
            candidates.add(withValue.withTaxes(cgst, sgst, igst));
        }
        for (Amounts candidate : List.copyOf(candidates)) {
            addRoundOff(candidate, candidates);
        }
        addRoundOff(read, candidates);
        addPrintedTotals(read, candidates);
        return candidates;
    }

    /** Uses the difference as the round-off only when exactly that difference is printed. */
    private void addRoundOff(Amounts amounts, List<Amounts> candidates) {
        BigDecimal sum = amounts.sumBeforeRounding();
        if (sum == null || amounts.total() == null) {
            return;
        }
        BigDecimal difference = amounts.total().subtract(sum);
        if (difference.signum() != 0 && difference.abs().compareTo(ONE_RUPEE) < 0 && pdf.containsAmount(difference)) {
            candidates.add(amounts.withRoundOff(difference));
        }
    }

    /**
     * Only a larger total is considered, and only when tax is known. Otherwise a missed tax would
     * turn the value before tax into the total.
     */
    private void addPrintedTotals(Amounts read, List<Amounts> candidates) {
        BigDecimal sum = read.sumBeforeRounding();
        if (sum == null || sum.compareTo(read.taxableValue()) <= 0) {
            return;
        }
        for (BigDecimal printed : scan.amounts()) {
            if (read.total() == null || printed.compareTo(read.total()) > 0) {
                candidates.add(read.withTotal(printed.setScale(2)));
            }
        }
    }

    private boolean hasUnstatedRounding(Amounts amounts) {
        BigDecimal difference = amounts.total().subtract(amounts.sumBeforeRounding());
        return amounts.roundOff().signum() == 0 && difference.signum() != 0 && pdf.containsAmount(difference);
    }

    private static BigDecimal sumOrZero(List<Line> lines, Function<Line, BigDecimal> field) {
        BigDecimal sum = BigDecimal.ZERO.setScale(2);
        for (Line line : lines) {
            BigDecimal value = field.apply(line);
            sum = value == null ? sum : sum.add(value);
        }
        return sum;
    }

    private void report(String field, BigDecimal read, BigDecimal corrected) {
        if (Objects.equals(read, corrected) || (read != null && corrected != null && read.compareTo(corrected) == 0)) {
            return;
        }
        dropIssuesAbout(field);
        issues.add(Issue.warning(Rule.CORRECTED_BY_RULE, field,
                corrected + ", the only value that makes the totals agree", read));
    }

    /** The rejected value no longer matters once a rule has found the right one. */
    private void dropIssuesAbout(String field) {
        issues.removeIf(issue -> issue.field().equals(field));
    }

    private boolean find(String regex) {
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE).matcher(pdf.text().toUpperCase(Locale.ENGLISH)).find();
    }
}
