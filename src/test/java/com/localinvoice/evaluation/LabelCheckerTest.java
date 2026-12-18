package com.localinvoice.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.regex.Pattern;
import org.apache.pdfbox.multipdf.PDFMergerUtility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Takes a correct synthetic label, breaks one thing at a time, and expects the checker to notice. */
class LabelCheckerTest {

    private static final Path SAMPLES = Path.of("samples", "synthetic");
    private static final String SAME_STATE = "01-same-state";
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 17);

    @TempDir
    private Path folder;

    private boolean valid;

    @BeforeEach
    void createFolders() throws IOException {
        Files.createDirectories(folder.resolve("pdfs"));
        Files.createDirectories(folder.resolve("labels"));
    }

    @Test
    void acceptsEverySyntheticSample() throws IOException {
        String output = check(SAMPLES);
        assertThat(valid).isTrue();
        assertThat(output)
                .contains("Errors: 0, warnings: 0")
                .contains("Supported invoices:   4 from 4 supplier(s)")
                .contains("more than one page: 1")
                .contains("with a buyer GSTIN: 3")
                .contains("Unsupported files:    5");
    }

    @Test
    void catchesWrongTotal() throws IOException {
        assertError("\"total\": 9842.98", "\"total\": 9824.98", "ERROR  total");
    }

    @Test
    void catchesMistypedGstin() throws IOException {
        assertError("32BBBBB0000B1Z", "32BBBBB0008B1Z", "ERROR  supplierGstin");
    }

    @Test
    void catchesWrongLineValue() throws IOException {
        assertError("\"taxableValue\": 3420", "\"taxableValue\": 3240", "ERROR  lines: add up to");
    }

    @Test
    void catchesWrongTaxRate() throws IOException {
        assertError("\"gstRate\": 18", "\"gstRate\": 12", "ERROR  lines[1].gstRate");
    }

    @Test
    void catchesFutureDate() throws IOException {
        assertError("2026-11-05", "2027-11-05", "ERROR  invoiceDate");
    }

    @Test
    void catchesMisspeltFieldName() throws IOException {
        assertError("\"invoiceNumber\"", "\"invoiceNo\"", "ERROR  json");
    }

    @Test
    void catchesMissingValue() throws IOException {
        assertError("\"SBE/26-27/0142\"", "null", "ERROR  invoiceNumber: is missing");
    }

    @Test
    void warnsWhenValueIsNotInPdf() throws IOException {
        copySample(SAME_STATE, SAME_STATE);
        replaceInLabel(SAME_STATE, "SBE/26-27/0142", "SBE/26-27/0124");
        String output = check(folder);
        assertThat(valid).isTrue();
        assertThat(output).contains("WARNING  invoiceNumber");
    }

    @Test
    void catchesSameInvoiceLabelledTwice() throws IOException {
        copySample(SAME_STATE, "first");
        copySample(SAME_STATE, "second");
        assertThat(check(folder)).contains("already labelled in first");
        assertThat(valid).isFalse();
    }

    @Test
    void catchesScanLabelledAsSupported() throws IOException {
        copySample("06-scan", "06-scan");
        replaceInLabel("06-scan", "false", "true");
        assertThat(check(folder)).contains("is a scan with no text");
        assertThat(valid).isFalse();
    }

    @Test
    void catchesLabelForAnotherPdf() throws IOException {
        Files.copy(SAMPLES.resolve("pdfs/02-other-state-mixed-rates.pdf"), folder.resolve("pdfs/mixed-up.pdf"));
        Files.copy(SAMPLES.resolve("labels/" + SAME_STATE + ".json"), folder.resolve("labels/mixed-up.json"));
        assertThat(check(folder)).contains("ERROR  file: the label does not match this PDF");
        assertThat(valid).isFalse();
    }

    @Test
    void splitsFileThatHoldsTwoInvoices() throws IOException {
        PDFMergerUtility merger = new PDFMergerUtility();
        merger.addSource(SAMPLES.resolve("pdfs/" + SAME_STATE + ".pdf").toFile());
        merger.addSource(SAMPLES.resolve("pdfs/04-online-order-no-buyer-gstin.pdf").toFile());
        merger.setDestinationFileName(folder.resolve("pdfs/order.pdf").toString());
        merger.mergeDocuments(null);
        Path firstLabel = folder.resolve("labels/order.json");
        Files.copy(SAMPLES.resolve("labels/" + SAME_STATE + ".json"), firstLabel);
        assertThat(check(folder)).contains("several invoices: FOR-MAA4-118203, SBE/26-27/0142");

        LabelChecker checker = new LabelChecker(folder, TODAY, new PrintStream(new ByteArrayOutputStream()));
        assertThat(checker.splitPages("order")).isTrue();

        Files.move(firstLabel, folder.resolve("labels/order-1.json"));
        Files.copy(SAMPLES.resolve("labels/04-online-order-no-buyer-gstin.json"),
                folder.resolve("labels/order-2.json"));
        assertThat(check(folder)).contains("OK     order-1", "OK     order-2", "Errors: 0, warnings: 0");
        assertThat(folder.resolve("originals/order.pdf")).exists();
    }

    @Test
    void createsBlankLabelsWithoutOverwriting() throws IOException {
        copySample(SAME_STATE, "done");
        copySample(SAME_STATE, "new");
        Files.delete(folder.resolve("labels/new.json"));
        String before = Files.readString(folder.resolve("labels/done.json"));

        new LabelChecker(folder, TODAY, new PrintStream(new ByteArrayOutputStream())).createMissingLabels();

        assertThat(Files.readString(folder.resolve("labels/done.json"))).isEqualTo(before);
        assertThat(check(folder))
                .contains("OK     done")
                .contains("CHECK  new")
                .contains("ERROR  supplierGstin: is missing");
    }

    private void assertError(String correct, String wrong, String expectedOutput) throws IOException {
        copySample(SAME_STATE, SAME_STATE);
        replaceInLabel(SAME_STATE, correct, wrong);
        assertThat(check(folder)).contains(expectedOutput);
        assertThat(valid).isFalse();
    }

    private void copySample(String sample, String newName) throws IOException {
        Files.copy(SAMPLES.resolve("pdfs/" + sample + ".pdf"), folder.resolve("pdfs/" + newName + ".pdf"));
        Files.copy(SAMPLES.resolve("labels/" + sample + ".json"), folder.resolve("labels/" + newName + ".json"));
    }

    private void replaceInLabel(String name, String oldText, String newText) throws IOException {
        Path labelFile = folder.resolve("labels/" + name + ".json");
        String label = Files.readString(labelFile);
        assertThat(label).contains(oldText);
        Files.writeString(labelFile, label.replaceFirst(Pattern.quote(oldText), newText));
    }

    private String check(Path target) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        valid = new LabelChecker(target, TODAY, new PrintStream(output, true, StandardCharsets.UTF_8)).checkAll();
        return output.toString(StandardCharsets.UTF_8);
    }
}
