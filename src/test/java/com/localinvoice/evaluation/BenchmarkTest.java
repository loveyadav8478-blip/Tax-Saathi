package com.localinvoice.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import com.localinvoice.AppProperties;
import com.localinvoice.FakeOllama;
import com.localinvoice.FakeOllama.Reply;
import com.localinvoice.evaluation.Benchmark.OllamaOnly;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.JsonNode;

/** Runs the whole benchmark on synthetic files, with one scripted good model and one bad one. */
class BenchmarkTest {

    private static final String HEADER = """
            {"a_supplierName": "Sample Backwater Electricals", "b_supplierGstin": "32BBBBB0000B1Z2",
             "c_buyerGstin": "32AAAAA0000A1ZB", "d_invoiceNumber": "SBE/26-27/0142", "e_invoiceDate": "05/11/2026",
             "f_placeOfSupply": "Kerala (32)", "g_taxableValue": "8,341.50", "h_cgst": "750.74", "i_sgst": "750.74",
             "j_igst": "", "k_cess": "", "l_roundOff": "", "m_total": "9,842.98"}
            """;
    private static final String LINES = """
            {"a_lines": [
             {"a_description": "LED tube light, 20 W", "b_hsn": "9405", "c_quantity": "12", "d_rate": "285.00",
              "e_taxableValue": "3,420.00", "f_gstRate": "18", "g_cgst": "307.80", "h_sgst": "307.80", "i_igst": ""},
             {"a_description": "Copper wire, 1.5 sq mm, 90 m coil", "b_hsn": "8544", "c_quantity": "3",
              "d_rate": "1,640.50", "e_taxableValue": "4,921.50", "f_gstRate": "18", "g_cgst": "442.94",
              "h_sgst": "442.94", "i_igst": ""}]}
            """;

    @TempDir
    private Path folder;

    private FakeOllama ollama;
    private ConfigurableApplicationContext context;
    private final ByteArrayOutputStream output = new ByteArrayOutputStream();

    @BeforeEach
    void start() throws IOException {
        ollama = new FakeOllama();
        context = new SpringApplicationBuilder(OllamaOnly.class).web(WebApplicationType.NONE)
                .run("--spring.ai.ollama.base-url=" + ollama.url());
        Files.createDirectories(folder.resolve("pdfs"));
        Files.createDirectories(folder.resolve("labels"));
        copy("01-same-state");
        copy("06-scan");
    }

    @AfterEach
    void stop() {
        context.close();
        ollama.stop();
    }

    @Test
    void comparesTwoModels() throws IOException {
        // The bad model reads a wrong HSN code. Every sum still fits, so no rule can notice.
        ollama.answerWith(request -> {
            String answer = isLines(request) ? LINES : HEADER;
            boolean bad = request.get("model").stringValue().equals("bad");
            return Reply.of(bad ? answer.replace("\"9405\"", "\"8544\"") : answer);
        });
        assertThat(benchmark().run(List.of("bad", "good", "absent"), List.of("v2"))).isTrue();

        String report = Files.readString(folder.resolve("benchmark/report.md"));
        assertThat(report).contains("Ahead so far: good (v2)")
                .contains("|  | good (v2) | bad (v2) |")
                .contains("| Silent errors in clean invoices | 0 of 1 | 1 of 1 |")
                .contains("| No typing needed | 1 of 1 | 0 of 1 |")
                .contains("| Key fields right (target 95%) | 100% (9 of 9) | 100% (9 of 9) |")
                .contains("| Item fields right (target 85%) | 100% (18 of 18) | 94.4% (17 of 18) |")
                .contains("| Files refused as they should be | 1 of 1 | 1 of 1 |")
                .contains("| item hsnSac | 2 of 2 | 1 of 2 |");
        assertThat(Files.readString(folder.resolve("benchmark/mistakes-PRIVATE.md")))
                .contains("### 01-same-state (SILENT ERROR)")
                .contains("item 1, hsnSac: found \"8544\", the label says \"9405\"");
        assertThat(output()).contains("ollama pull absent");
    }

    @Test
    void doesNotPreferAModelThatMarksNothingClean() throws IOException {
        ollama.answerWith(request -> {
            boolean bad = request.get("model").stringValue().equals("bad");
            return Reply.of(!isLines(request) ? HEADER
                    : bad ? "{\"a_lines\": []}" : LINES.replace(", 90 m coil", ""));
        });
        benchmark().run(List.of("bad", "good"), List.of("v2"));
        assertThat(Files.readString(folder.resolve("benchmark/report.md")))
                .contains("Ahead so far: good (v2)")
                .contains("| Silent errors in clean invoices | 0 of 1 | 0 of 0 |")
                .contains("| Clean, but the wording of an item is off | 1 | 0 |")
                .contains("0 silent errors in 1 clean invoice.");
    }

    @Test
    void reportHoldsNoInvoiceData() throws IOException {
        ollama.answerWith(request -> Reply.of(isLines(request) ? "{\"a_lines\": []}" : HEADER));
        benchmark().run(List.of("good"), List.of("v2"));
        assertThat(Files.readString(folder.resolve("benchmark/report.md")))
                .doesNotContain("Backwater", "SBE", "32BBBBB0000B1Z2", "01-same-state", "LED", "9,842", "9842");
    }

    @Test
    void goesOnAfterAnInterruption() throws IOException {
        ollama.answerWith(request -> {
            if (isLines(request)) {
                ollama.stop();
            }
            return Reply.of(HEADER);
        });
        assertThat(benchmark().run(List.of("good"), List.of("v2"))).isFalse();
        assertThat(Files.exists(folder.resolve("benchmark/report.md"))).isFalse();

        ollama.restart();
        ollama.answerWith(request -> Reply.of(LINES));
        assertThat(benchmark().run(List.of("good"), List.of("v2"))).isTrue();
        assertThat(ollama.requests()).filteredOn(request -> request.has("format")).hasSize(1)
                .allMatch(BenchmarkTest::isLines);
        assertThat(Files.readString(folder.resolve("benchmark/report.md"))).contains("| 1 of 1 |");
    }

    @Test
    void asksAgainWhenThePromptOrTheModelFileChanges() throws IOException {
        ollama.answerWith(request -> Reply.of(isLines(request) ? LINES : HEADER));
        benchmark().run(List.of("good"), List.of("v2"));
        int first = ollama.requests().size();
        benchmark().run(List.of("good"), List.of("v2"));
        assertThat(ollama.requests()).hasSize(first);
        benchmark().run(List.of("good"), List.of("v1"));
        assertThat(ollama.requests().size()).isGreaterThan(first);

        int second = ollama.requests().size();
        new Benchmark(folder, context.getBean(ChatModel.class), Map.of("good", "new-digest"),
                context.getBean(AppProperties.class), printStream()).run(List.of("good"), List.of("v2"));
        assertThat(ollama.requests().size()).isGreaterThan(second);
    }

    @Test
    void stopsWhenALabelIsWrong() throws IOException {
        Path label = folder.resolve("labels/01-same-state.json");
        Files.writeString(label, Files.readString(label).replace("9842.98", "9999.98"));
        assertThat(benchmark().run(List.of("good"), List.of("v2"))).isFalse();
        assertThat(output()).contains("Fix the labels");
        assertThat(ollama.requests()).isEmpty();
    }

    private Benchmark benchmark() {
        return new Benchmark(folder, context.getBean(ChatModel.class), Map.of("good", "1", "bad", "2"),
                context.getBean(AppProperties.class), printStream());
    }

    private PrintStream printStream() {
        return new PrintStream(output, true, StandardCharsets.UTF_8);
    }

    private String output() {
        return output.toString(StandardCharsets.UTF_8);
    }

    private static boolean isLines(JsonNode request) {
        return FakeOllama.asksForLines(request);
    }

    private void copy(String name) throws IOException {
        Path samples = Path.of("samples", "synthetic");
        Files.copy(samples.resolve("pdfs").resolve(name + ".pdf"), folder.resolve("pdfs").resolve(name + ".pdf"));
        Files.copy(samples.resolve("labels").resolve(name + ".json"), folder.resolve("labels").resolve(name + ".json"));
    }
}
