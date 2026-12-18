package com.localinvoice.evaluation;

import com.localinvoice.evaluation.Finding.Severity;
import com.localinvoice.extraction.PdfText;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.multipdf.Splitter;
import org.apache.pdfbox.pdmodel.PDDocument;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Command-line check of a labelled invoice set. Everything stays on this machine.
 *
 * <p>The folder holds pdfs/NAME.pdf and labels/NAME.json.
 */
public final class LabelChecker {

    private static final String CREATE_MISSING = "--create-missing";
    private static final String SPLIT = "--split";

    private static final String BLANK_LABEL = """
            {
              "supported": true,
              "unsupportedReason": null,
              "supplierGstin": null,
              "supplierName": null,
              "buyerGstin": null,
              "invoiceNumber": null,
              "invoiceDate": null,
              "placeOfSupply": null,
              "taxableValue": null,
              "cgst": 0,
              "sgst": 0,
              "igst": 0,
              "cess": 0,
              "roundOff": 0,
              "total": null,
              "lines": [
                {
                  "description": null,
                  "hsnSac": null,
                  "quantity": null,
                  "rate": null,
                  "taxableValue": null,
                  "gstRate": null,
                  "cgst": null,
                  "sgst": null,
                  "igst": null,
                  "cess": null
                }
              ]
            }
            """;

    /** Unknown field names are rejected, so a misspelt field cannot be silently ignored. */
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private final Path pdfFolder;
    private final Path labelFolder;
    private final LocalDate today;
    private final PrintStream out;

    private final Map<String, String> fileByInvoice = new HashMap<>();
    private final TreeSet<String> suppliers = new TreeSet<>();
    private int supportedCount;
    private int unsupportedCount;
    private int multiPageCount;
    private int withBuyerGstinCount;
    private int errorCount;
    private int warningCount;

    LabelChecker(Path folder, LocalDate today, PrintStream out) {
        this.pdfFolder = folder.resolve("pdfs");
        this.labelFolder = folder.resolve("labels");
        this.today = today;
        this.out = out;
    }

    public static void main(String[] args) throws IOException {
        boolean check = args.length == 1;
        boolean createMissing = args.length == 2 && args[1].equals(CREATE_MISSING);
        boolean split = args.length == 3 && args[1].equals(SPLIT);
        if (!check && !createMissing && !split) {
            System.err.println("Usage: check-labels FOLDER [" + CREATE_MISSING + " | " + SPLIT + " NAME]");
            System.exit(2);
        }
        Path folder = Path.of(args[0]);
        if (!Files.isDirectory(folder.resolve("pdfs"))) {
            System.err.println("No pdfs folder in " + folder.toAbsolutePath());
            System.exit(2);
        }
        LabelChecker checker = new LabelChecker(folder, LocalDate.now(), System.out);
        if (createMissing) {
            checker.createMissingLabels();
            return;
        }
        if (split) {
            boolean done = checker.splitPages(args[2]);
            System.exit(done ? 0 : 1);
        }
        boolean valid = checker.checkAll();
        System.exit(valid ? 0 : 1);
    }

    /** Never overwrites a label that already exists. */
    void createMissingLabels() throws IOException {
        Files.createDirectories(labelFolder);
        int created = 0;
        for (String name : namesIn(pdfFolder, ".pdf")) {
            Path labelFile = labelFolder.resolve(name + ".json");
            if (Files.notExists(labelFile)) {
                Files.writeString(labelFile, BLANK_LABEL);
                out.println("Created " + labelFile);
                created++;
            }
        }
        out.println(created + " blank label(s) created.");
    }

    /**
     * Writes each page of pdfs/NAME.pdf to its own file, for PDFs that hold one invoice per page.
     * The original moves to the originals folder. Nothing is overwritten.
     */
    boolean splitPages(String name) throws IOException {
        Path source = pdfFolder.resolve(name + ".pdf");
        Path original = pdfFolder.resolveSibling("originals").resolve(name + ".pdf");
        if (Files.notExists(source)) {
            out.println("There is no " + source);
            return false;
        }
        if (Files.exists(original)) {
            out.println(original + " already exists, so nothing was changed.");
            return false;
        }
        try (PDDocument document = Loader.loadPDF(source.toFile())) {
            int pageCount = document.getNumberOfPages();
            if (pageCount < 2) {
                out.println(name + ".pdf has only one page.");
                return false;
            }
            for (int page = 1; page <= pageCount; page++) {
                if (Files.exists(pageFile(name, page))) {
                    out.println(pageFile(name, page) + " already exists, so nothing was changed.");
                    return false;
                }
            }
            int page = 1;
            for (PDDocument part : new Splitter().split(document)) {
                try (part) {
                    part.save(pageFile(name, page).toFile());
                }
                out.println("Created " + pageFile(name, page));
                page++;
            }
        }
        Files.createDirectories(original.getParent());
        Files.move(source, original);
        out.println("Moved the original to " + original);
        return true;
    }

    private Path pageFile(String name, int page) {
        return pdfFolder.resolve(name + "-" + page + ".pdf");
    }

    /** Returns true when no label has an error. */
    boolean checkAll() throws IOException {
        TreeSet<String> pdfNames = namesIn(pdfFolder, ".pdf");
        TreeSet<String> labelNames = namesIn(labelFolder, ".json");

        int unlabelled = 0;
        for (String name : pdfNames) {
            if (labelNames.contains(name)) {
                checkOne(name);
            } else {
                out.println("TODO   " + name + ": no label yet");
                unlabelled++;
            }
        }
        for (String name : labelNames) {
            if (!pdfNames.contains(name)) {
                report(name, List.of(Finding.error("file", "there is no matching PDF")));
            }
        }
        printSummary(unlabelled);
        return errorCount == 0;
    }

    private void checkOne(String name) throws IOException {
        InvoiceLabel label;
        try {
            label = readLabel(labelFolder.resolve(name + ".json"));
        } catch (JacksonException e) {
            report(name, List.of(Finding.error("json", describe(e))));
            return;
        }
        if (label == null) {
            report(name, List.of(Finding.error("json", "the label is empty")));
            return;
        }

        PdfText pdf;
        try {
            pdf = PdfText.read(Files.readAllBytes(pdfFolder.resolve(name + ".pdf")));
        } catch (IOException e) {
            report(name, List.of(Finding.error("file", "the PDF could not be opened: " + e.getMessage())));
            return;
        }

        List<Finding> findings = new ArrayList<>(LabelRules.check(label, pdf, today));
        if (Boolean.TRUE.equals(label.supported())) {
            checkNotLabelledTwice(name, label, findings);
            countSupported(label, pdf);
        } else {
            unsupportedCount++;
        }
        report(name, findings);
    }

    private static String describe(JacksonException e) {
        String message = e.getOriginalMessage();
        if (e.getLocation() != null) {
            message += " (line " + e.getLocation().getLineNr() + ")";
        }
        return message;
    }

    private void checkNotLabelledTwice(String name, InvoiceLabel label, List<Finding> findings) {
        if (label.supplierGstin() == null || label.invoiceNumber() == null) {
            return;
        }
        String number = label.invoiceNumber().replace(" ", "").toUpperCase(Locale.ENGLISH);
        String otherFile = fileByInvoice.putIfAbsent(label.supplierGstin() + "/" + number, name);
        if (otherFile != null) {
            findings.add(Finding.error("invoiceNumber", "the same invoice is already labelled in " + otherFile));
        }
    }

    private void countSupported(InvoiceLabel label, PdfText pdf) {
        supportedCount++;
        if (label.supplierGstin() != null) {
            suppliers.add(label.supplierGstin());
        }
        if (label.buyerGstin() != null) {
            withBuyerGstinCount++;
        }
        if (pdf.pageCount() > 1) {
            multiPageCount++;
        }
    }

    private void report(String name, List<Finding> findings) {
        if (findings.isEmpty()) {
            out.println("OK     " + name);
            return;
        }
        out.println("CHECK  " + name);
        for (Finding finding : findings) {
            out.println("         " + finding.severity() + "  " + finding.field() + ": " + finding.message());
            if (finding.severity() == Severity.ERROR) {
                errorCount++;
            } else {
                warningCount++;
            }
        }
    }

    private void printSummary(int unlabelled) {
        out.println();
        out.println("Supported invoices:   " + supportedCount + " from " + suppliers.size() + " supplier(s)");
        out.println("  more than one page: " + multiPageCount);
        out.println("  with a buyer GSTIN: " + withBuyerGstinCount);
        out.println("Unsupported files:    " + unsupportedCount);
        out.println("Not labelled yet:     " + unlabelled);
        out.println("Errors: " + errorCount + ", warnings: " + warningCount);
    }

    static InvoiceLabel readLabel(Path file) throws IOException {
        return JSON.readValue(Files.readString(file), InvoiceLabel.class);
    }

    static TreeSet<String> namesIn(Path folder, String extension) throws IOException {
        TreeSet<String> names = new TreeSet<>();
        if (!Files.isDirectory(folder)) {
            return names;
        }
        try (Stream<Path> files = Files.list(folder)) {
            for (Path file : files.toList()) {
                String fileName = file.getFileName().toString();
                if (fileName.toLowerCase(Locale.ENGLISH).endsWith(extension)) {
                    names.add(fileName.substring(0, fileName.length() - extension.length()));
                }
            }
        }
        return names;
    }
}
