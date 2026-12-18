package com.localinvoice.evaluation;

import com.localinvoice.evaluation.Finding.Severity;
import com.localinvoice.extraction.PdfText;
import com.localinvoice.intake.UnsupportedReason;
import com.localinvoice.validation.Gstin;
import com.localinvoice.validation.States;
import java.awt.Desktop;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Asks for the values of an invoice one by one and writes the label. The person still reads every
 * value from the PDF. The form suggests none, so the labels stay independent of the app.
 */
public final class LabelForm {

    private static final List<UnsupportedReason> REASONS = List.of(UnsupportedReason.BILL_OF_SUPPLY,
            UnsupportedReason.CREDIT_OR_DEBIT_NOTE, UnsupportedReason.SCANNED, UnsupportedReason.MULTIPLE_INVOICES,
            UnsupportedReason.REVERSE_CHARGE, UnsupportedReason.UNREGISTERED_SUPPLIER, UnsupportedReason.IMPORT,
            UnsupportedReason.PASSWORD_PROTECTED);
    private static final Pattern DATE = Pattern.compile("([0-9]{1,2})[-/. ]([0-9]{1,2})[-/. ]([0-9]{4})");
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN)
            .build();

    private enum Tax {
        CGST_AND_SGST,
        IGST,
        NONE
    }

    /** The person typed "stop", or the input ended. */
    private static final class Stopped extends RuntimeException {
    }

    private final Path folder;
    private final BufferedReader in;
    private final PrintStream out;

    LabelForm(Path folder, BufferedReader in, PrintStream out) {
        this.folder = folder;
        this.in = in;
        this.out = out;
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 1 || args.length > 2 || !Files.isDirectory(Path.of(args[0], "pdfs"))) {
            System.err.println("Usage: fill-labels FOLDER [NAME]. The folder needs a pdfs folder.");
            System.exit(2);
        }
        LabelForm form = new LabelForm(Path.of(args[0]), new BufferedReader(new InputStreamReader(System.in)),
                System.out);
        boolean done = args.length == 2 ? form.fill(List.of(args[1])) : form.fill(form.unfinished());
        System.exit(done ? 0 : 1);
    }

    /** Files without a label, and those whose label has an error. Finished labels are left alone. */
    List<String> unfinished() throws IOException {
        List<String> names = new ArrayList<>();
        for (String name : LabelChecker.namesIn(folder.resolve("pdfs"), ".pdf")) {
            if (!isFinished(name)) {
                names.add(name);
            }
        }
        return names;
    }

    private boolean isFinished(String name) throws IOException {
        Path file = labelFile(name);
        if (Files.notExists(file)) {
            return false;
        }
        try {
            return !hasErrors(LabelRules.check(LabelChecker.readLabel(file), readPdf(name), LocalDate.now()));
        } catch (JacksonException e) {
            return false;
        }
    }

    /** Returns false when the person stopped early. Everything saved so far stays. */
    boolean fill(List<String> names) throws IOException {
        if (names.isEmpty()) {
            out.println("Every PDF already has a finished label.");
            return true;
        }
        out.println(names.size() + " to label: " + String.join(", ", names));
        out.println("Type what the PDF shows. Press Enter when something is not printed. Type stop to end.");
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            Path pdf = folder.resolve("pdfs").resolve(name + ".pdf");
            if (Files.notExists(pdf)) {
                out.println("There is no " + pdf);
                return false;
            }
            out.println();
            out.println("=== " + name + " (" + (i + 1) + " of " + names.size() + ") ===");
            open(pdf);
            try {
                fillOne(name);
            } catch (Stopped e) {
                out.println();
                out.println("Stopped. " + name + " was not saved. Run the same command to go on from here.");
                return false;
            }
        }
        out.println();
        out.println("Done. Check everything once more with check-labels.");
        return true;
    }

    private void fillOne(String name) throws IOException {
        while (true) {
            InvoiceLabel label = askYesNo("Is it a tax invoice that charges or lists GST?", true)
                    ? askInvoice() : unsupported(askReason());
            List<Finding> findings = LabelRules.check(label, readPdf(name), LocalDate.now());
            out.println();
            if (findings.isEmpty()) {
                out.println("  Everything fits together.");
            }
            for (Finding finding : findings) {
                out.println("  " + (finding.severity() == Severity.ERROR ? "PROBLEM" : "Look again") + "  "
                        + finding.field() + ": " + finding.message());
            }
            if (askYesNo("Save this label? (n starts it again)", !hasErrors(findings))) {
                Files.createDirectories(folder.resolve("labels"));
                Files.writeString(labelFile(name), JSON.writeValueAsString(label) + "\n");
                out.println("  Saved " + name + ".");
                return;
            }
        }
    }

    private InvoiceLabel askInvoice() throws IOException {
        String supplier = ask("Seller's name (after \"Sold by\", or at the top)", true, Function.identity(), "");
        String gstin = askGstin("Seller's GSTIN", true);
        String buyer = askGstin("Buyer's GSTIN (Enter if there is none)", false);
        String number = ask("Invoice number (not the order number)", true, Function.identity(), "");
        LocalDate date = ask("Invoice date, such as 17/06/2026", true, LabelForm::parseDate,
                "Type day, month and year, such as 17/06/2026.");
        String place = ask("Place of supply (not delivery), such as Kerala or 32", false,
                text -> States.codeOf(text).orElse(null), "That is not an Indian state or its code.");
        Tax tax = askTax();

        List<InvoiceLabel.Line> lines = new ArrayList<>();
        do {
            lines.add(askLine(lines.size() + 1, tax));
        } while (askYesNo("Is there another item? Shipping and fees with their own line count too", false));

        out.println("Now the amounts of the whole invoice.");
        BigDecimal taxable = ask("Total before tax (Enter adds up the items)", false, LabelForm::parseAmount,
                "Type a number.");
        if (taxable == null) {
            taxable = lines.stream().map(InvoiceLabel.Line::taxableValue).reduce(BigDecimal.ZERO, BigDecimal::add);
            out.println("  The items add up to " + taxable.toPlainString() + ".");
        }
        BigDecimal cgst = tax == Tax.CGST_AND_SGST ? askAmount("Total CGST", true) : BigDecimal.ZERO;
        BigDecimal sgst = tax == Tax.CGST_AND_SGST ? askAmount("Total SGST or UTGST", true) : BigDecimal.ZERO;
        BigDecimal igst = tax == Tax.IGST ? askAmount("Total IGST", true) : BigDecimal.ZERO;
        BigDecimal cess = zeroIfNull(askAmount("Cess (Enter if there is none)", false));
        BigDecimal roundOff = zeroIfNull(askAmount("Round off, with a minus if it lowers the total (Enter if none)",
                false));
        BigDecimal total = askAmount("Invoice total", true);
        return new InvoiceLabel(true, null, gstin, supplier, buyer, number, date, place, taxable, cgst, sgst, igst,
                cess, roundOff, total, lines);
    }

    private InvoiceLabel.Line askLine(int number, Tax tax) throws IOException {
        out.println("Item " + number);
        String description = ask("  Description", true, Function.identity(), "");
        String hsn = ask("  HSN or SAC code (digits). Some print it below the table", false,
                text -> text.matches("[0-9]{2,8}") ? text : null, "Type 2 to 8 digits.");
        BigDecimal quantity = askAmount("  Quantity", false);
        BigDecimal rate = askAmount("  Unit price", false);
        BigDecimal taxable = askAmount("  Amount before tax, after any discount (0 if free)", true);
        BigDecimal gstRate = ask("  GST %, such as 18 (9 + 9 is 18)", false,
                text -> parseAmount(text.replace("%", "")), "Type a number.");
        BigDecimal cgst = tax == Tax.CGST_AND_SGST ? askAmount("  CGST amount", false) : null;
        BigDecimal sgst = tax == Tax.CGST_AND_SGST ? askAmount("  SGST amount", false) : null;
        BigDecimal igst = tax == Tax.IGST ? askAmount("  IGST amount", false) : null;
        return new InvoiceLabel.Line(description, hsn, quantity, rate, taxable, gstRate, cgst, sgst, igst, null);
    }

    private Tax askTax() throws IOException {
        out.println("Which tax does it list?  1 = IGST   2 = CGST and SGST   3 = none");
        int choice = askChoice(3);
        return choice == 1 ? Tax.IGST : choice == 2 ? Tax.CGST_AND_SGST : Tax.NONE;
    }

    private UnsupportedReason askReason() throws IOException {
        out.println("What is it?");
        for (int i = 0; i < REASONS.size(); i++) {
            out.println("  " + (i + 1) + " = " + REASONS.get(i).name().toLowerCase(Locale.ENGLISH).replace('_', ' '));
        }
        return REASONS.get(askChoice(REASONS.size()) - 1);
    }

    private int askChoice(int highest) throws IOException {
        return ask("Number", true, text -> text.matches("[0-9]") && Integer.parseInt(text) >= 1
                && Integer.parseInt(text) <= highest ? Integer.valueOf(text) : null,
                "Type a number from 1 to " + highest + ".");
    }

    private boolean askYesNo(String question, boolean suggested) throws IOException {
        Boolean answer = ask(question + (suggested ? " [Y/n]" : " [y/N]"), false, text -> switch (
                text.toLowerCase(Locale.ENGLISH)) {
            case "y", "yes" -> true;
            case "n", "no" -> false;
            default -> null;
        }, "Type y or n.");
        return answer == null ? suggested : answer;
    }

    private String askGstin(String question, boolean required) throws IOException {
        String gstin = ask(question, required, text -> {
            String compact = text.replaceAll("\\s", "").toUpperCase(Locale.ENGLISH);
            return compact.length() == Gstin.LENGTH ? compact : null;
        }, "A GSTIN has 15 letters and digits.");
        if (gstin != null && !Gstin.isValid(gstin)
                && !askYesNo("  Its check character does not fit, so one character may be wrong. Is it exactly this?", false)) {
            return askGstin(question, required);
        }
        return gstin;
    }

    private BigDecimal askAmount(String question, boolean required) throws IOException {
        return ask(question, required, LabelForm::parseAmount, "Type a number, such as 1234.50.");
    }

    /** Asks until the answer makes sense. Returns null when nothing is typed and that is allowed. */
    private <T> T ask(String question, boolean required, Function<String, T> parse, String hint) throws IOException {
        while (true) {
            out.print(question + ": ");
            out.flush();
            String line = in.readLine();
            if (line == null || line.strip().equalsIgnoreCase("stop")) {
                throw new Stopped();
            }
            String text = line.strip();
            if (text.isEmpty()) {
                if (!required) {
                    return null;
                }
                out.println("  This one is needed.");
                continue;
            }
            T value = parse.apply(text);
            if (value != null) {
                return value;
            }
            out.println("  " + hint);
        }
    }

    /** Accepts "₹1,23,456.50". The sign may arrive garbled, so everything before the number is dropped. */
    private static BigDecimal parseAmount(String text) {
        Matcher number = Pattern.compile("^(?:Rs\\.?|INR|[^0-9A-Za-z.-])*\\s*(-?)\\s*(?:Rs\\.?|[^0-9A-Za-z.-])*\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)$",
                Pattern.CASE_INSENSITIVE).matcher(text);
        return number.matches() ? new BigDecimal(number.group(1) + number.group(2).replace(",", "")) : null;
    }

    private static LocalDate parseDate(String text) {
        Matcher date = DATE.matcher(text);
        if (!date.matches()) {
            return null;
        }
        try {
            return LocalDate.of(Integer.parseInt(date.group(3)), Integer.parseInt(date.group(2)),
                    Integer.parseInt(date.group(1)));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static InvoiceLabel unsupported(UnsupportedReason reason) {
        return new InvoiceLabel(false, reason, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null);
    }

    private static BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static boolean hasErrors(List<Finding> findings) {
        return findings.stream().anyMatch(finding -> finding.severity() == Severity.ERROR);
    }

    private PdfText readPdf(String name) throws IOException {
        return PdfText.read(Files.readAllBytes(folder.resolve("pdfs").resolve(name + ".pdf")));
    }

    private Path labelFile(String name) {
        return folder.resolve("labels").resolve(name + ".json");
    }

    private void open(Path pdf) {
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(pdf.toFile());
                return;
            }
        } catch (IOException | UnsupportedOperationException | IllegalArgumentException e) {
            // Falls through to the message below.
        }
        out.println("Open this file yourself: " + pdf);
    }
}
