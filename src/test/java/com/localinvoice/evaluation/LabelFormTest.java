package com.localinvoice.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LabelFormTest {

    private static final String ANSWERS = """

            Sample Backwater Electricals
            32BBBBB0000B1Z2
            32AAAAA0000A1ZB
            SBE/26-27/0142
            05/11/2026
            Kerala
            2
            LED tube light, 20 W
            9405
            12
            285
            3,420.00
            18%
            307.80
            307.80
            y
            Copper wire, 1.5 sq mm, 90 m coil
            8544
            3
            ₹1,640.50
            4921.50
            18
            442.94
            442.94


            750.74
            750.74


            Rs. 9,842.98
            """;

    @TempDir
    private Path folder;

    private final ByteArrayOutputStream output = new ByteArrayOutputStream();

    @BeforeAll
    static void openNoPdfViewer() {
        System.setProperty("java.awt.headless", "true");
    }

    @BeforeEach
    void copyPdf() throws IOException {
        Files.createDirectories(folder.resolve("pdfs"));
        Files.copy(Path.of("samples/synthetic/pdfs/01-same-state.pdf"), folder.resolve("pdfs/a.pdf"));
    }

    @Test
    void writesALabelThatPassesTheCheck() throws IOException {
        LabelForm form = form(ANSWERS + "y\n");
        assertThat(form.unfinished()).containsExactly("a");
        assertThat(form.fill(form.unfinished())).isTrue();
        assertThat(output()).contains("Everything fits together.", "Saved a.");
        assertThat(form.unfinished()).isEmpty();
        assertThat(new LabelChecker(folder, LocalDate.now(), new PrintStream(output)).checkAll()).isTrue();
        assertThat(LabelChecker.readLabel(folder.resolve("labels/a.json")))
                .usingRecursiveComparison().withComparatorForType(java.math.BigDecimal::compareTo, java.math.BigDecimal.class)
                .ignoringFieldsMatchingRegexes("lines.*igst", "lines.*cess")
                .isEqualTo(LabelChecker.readLabel(Path.of("samples/synthetic/labels/01-same-state.json")));
    }

    @Test
    void showsAProblemAndStartsAgain() throws IOException {
        String wrong = ANSWERS.replace("9,842.98", "9,482.98");
        assertThat(form(wrong + "\n" + ANSWERS + "y\n").fill(List.of("a"))).isTrue();
        assertThat(output()).contains("PROBLEM  total");
        assertThat(LabelChecker.readLabel(folder.resolve("labels/a.json")).total()).isEqualTo("9842.98");
    }

    @Test
    void asksAgainAfterAnAnswerThatMakesNoSense() throws IOException {
        String withMistakes = ANSWERS.replace("\n05/11/2026\n", "\n31/02/2026\nyesterday\n05/11/2026\n")
                .replace("\n32BBBBB0000B1Z2\n", "\n32BBB\n32BBBBB0000B1Z3\nn\n32BBBBB0000B1Z2\n");
        assertThat(form(withMistakes + "y\n").fill(List.of("a"))).isTrue();
        assertThat(output()).contains("15 letters and digits", "check character does not fit", "Type day, month and year");
    }

    @Test
    void stoppingSavesNothingHalfDone() throws IOException {
        assertThat(form("\nSample\nstop\n").fill(List.of("a"))).isFalse();
        assertThat(folder.resolve("labels/a.json")).doesNotExist();
    }

    @Test
    void recordsAFileThatTheAppMustRefuse() throws IOException {
        Files.copy(Path.of("samples/synthetic/pdfs/08-bill-of-supply.pdf"), folder.resolve("pdfs/b.pdf"));
        assertThat(form("n\n1\ny\n").fill(List.of("b"))).isTrue();
        assertThat(new LabelForm(folder, null, null).unfinished()).containsExactly("a");
    }

    private LabelForm form(String answers) {
        return new LabelForm(folder, new BufferedReader(new StringReader(answers)),
                new PrintStream(output, true, StandardCharsets.UTF_8));
    }

    private String output() {
        return output.toString(StandardCharsets.UTF_8);
    }
}
