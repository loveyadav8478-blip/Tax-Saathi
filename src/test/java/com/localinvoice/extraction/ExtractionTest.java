package com.localinvoice.extraction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.localinvoice.FakeOllama;
import com.localinvoice.FakeOllama.Reply;
import com.localinvoice.PostgresTestConfiguration;
import com.localinvoice.clients.ClientService;
import com.localinvoice.intake.DocumentService;
import com.localinvoice.intake.DocumentStatus;
import com.localinvoice.intake.DocumentView;
import com.localinvoice.intake.JobWorker;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;

/** Covers the whole path from a queued PDF to saved invoice rows, with scripted model answers. */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
class ExtractionTest {

    private static final String GOOD_HEADER = """
            {"a_supplierName": "Sample Backwater Electricals", "b_supplierGstin": "32BBBBB0000B1Z2",
             "c_buyerGstin": "32AAAAA0000A1ZB", "d_invoiceNumber": "SBE/26-27/0142", "e_invoiceDate": "05/11/2026",
             "f_placeOfSupply": "Kerala (32)", "g_taxableValue": "8,341.50", "h_cgst": "750.74", "i_sgst": "750.74",
             "j_igst": "", "k_cess": "", "l_roundOff": "", "m_total": "Rs. 9,842.98"}
            """;
    private static final String GOOD_LINES = """
            {"a_lines": [
             {"a_description": "LED tube light, 20 W", "b_hsn": "9405", "c_quantity": "12", "d_rate": "285.00",
              "e_taxableValue": "3,420.00", "f_gstRate": "18", "g_cgst": "307.80", "h_sgst": "307.80", "i_igst": ""},
             {"a_description": "Copper wire, 1.5 sq mm, 90 m coil", "b_hsn": "8544", "c_quantity": "3",
              "d_rate": "1,640.50", "e_taxableValue": "4,921.50", "f_gstRate": "18", "g_cgst": "442.94",
              "h_sgst": "442.94", "i_igst": ""}]}
            """;

    private static FakeOllama ollama;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private ClientService clients;
    @Autowired
    private DocumentService documents;
    @Autowired
    private JobWorker worker;

    private long client;
    private long period;

    @DynamicPropertySource
    static void startFakeOllama(DynamicPropertyRegistry registry) throws IOException {
        ollama = new FakeOllama();
        registry.add("spring.ai.ollama.base-url", ollama::url);
    }

    @AfterAll
    static void stopFakeOllama() {
        ollama.stop();
    }

    @BeforeEach
    void queueOneInvoice() throws IOException {
        jdbc.sql("TRUNCATE client CASCADE").update();
        client = clients.createClient("Client", "32AAAAA0000A1ZB").id();
        period = clients.openPeriod(client, YearMonth.of(2026, 12)).id();
        byte[] pdf = Files.readAllBytes(Path.of("samples", "synthetic", "pdfs", "01-same-state.pdf"));
        documents.upload(client, period, List.of(new MockMultipartFile("files", "a.pdf", null, pdf)));
    }

    @Test
    void savesACorrectInvoiceAsClean() throws Exception {
        ollama.answerWith(request -> Reply.of(FakeOllama.asksForLines(request) ? GOOD_LINES : GOOD_HEADER));
        worker.processDueJobs();

        assertThat(document().status()).isEqualTo(DocumentStatus.CLEAN);
        assertThat(jdbc.sql("SELECT status FROM invoice").query(String.class).single()).isEqualTo("CLEAN");
        assertThat(document().supplierName()).isEqualTo("Sample Backwater Electricals");
        assertThat(document().gst()).isEqualTo("1501.48");
        assertThat(document().total()).isEqualTo("9842.98");
        mockMvc.perform(get("/api/clients/" + client + "/invoices/" + document().invoiceId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invoice.supplierName").value("Sample Backwater Electricals"))
                .andExpect(jsonPath("$.invoice.buyerGstin").value("32AAAAA0000A1ZB"))
                .andExpect(jsonPath("$.invoice.invoiceDate").value("2026-11-05"))
                .andExpect(jsonPath("$.invoice.financialYear").value("2026-27"))
                .andExpect(jsonPath("$.invoice.total").value(9842.98))
                .andExpect(jsonPath("$.lines.length()").value(2))
                .andExpect(jsonPath("$.lines[1].rate").value(1640.50))
                .andExpect(jsonPath("$.issues.length()").value(0));
        assertThat(rawOutput()).contains("SBE/26-27/0142").doesNotContain("a_supplierName");
        long otherClient = clients.createClient("Other", "29CCCCC0000C1ZG").id();
        mockMvc.perform(get("/api/clients/" + otherClient + "/invoices/" + document().invoiceId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void asksOllamaForRepeatableAnswersOnTheGpu() {
        ollama.answerWith(request -> Reply.of(FakeOllama.asksForLines(request) ? GOOD_LINES : GOOD_HEADER));
        worker.processDueJobs();
        assertThat(ollama.requests()).hasSize(2);
        JsonNode request = ollama.requests().getFirst();
        assertThat(request.at("/options/temperature").doubleValue()).isZero();
        assertThat(request.at("/options/num_gpu").intValue()).isEqualTo(99);
        assertThat(request.at("/options/num_ctx").intValue()).isEqualTo(8192);
        assertThat(request.at("/think").booleanValue()).isFalse();
        assertThat(request.at("/messages/0/content").stringValue()).contains("SBE/26-27/0142");
    }

    @Test
    void quotesTheProblemAndUsesTheCorrectedAnswer() {
        ollama.answerWith(request -> {
            if (FakeOllama.asksForLines(request)) {
                return Reply.of(GOOD_LINES);
            }
            boolean retry = request.get("messages").size() > 1;
            return Reply.of(retry ? GOOD_HEADER : GOOD_HEADER.replace("SBE/26-27/0142", "SBE-999"));
        });
        worker.processDueJobs();
        JsonNode retry = ollama.requests().get(1);
        assertThat(retry.at("/messages/2/content").stringValue()).contains("invoiceNumber is \"SBE-999\"");
        assertThat(jdbc.sql("SELECT invoice_number FROM invoice").query(String.class).single())
                .isEqualTo("SBE/26-27/0142");
        assertThat(rawOutput()).contains("SBE-999");
    }

    @Test
    void correctsAnInventedTotalWhenArithmeticProvesTheRightOne() throws Exception {
        String wrong = GOOD_HEADER.replace("9,842.98", "9,999.99");
        ollama.answerWith(request -> Reply.of(FakeOllama.asksForLines(request) ? GOOD_LINES : wrong));
        worker.processDueJobs();
        assertThat(document().status()).isEqualTo(DocumentStatus.CLEAN);
        assertThat(document().warningCount()).isEqualTo(1);
        mockMvc.perform(get("/api/clients/" + client + "/invoices/" + document().invoiceId()))
                .andExpect(jsonPath("$.invoice.total").value(9842.98))
                .andExpect(jsonPath("$.issues[0].ruleCode").value("CORRECTED_BY_RULE"));
    }

    @Test
    void flagsAWrongValueThatNoRuleCanCorrect() {
        String wrong = GOOD_HEADER.replace("SBE/26-27/0142", "SBE/26-27");
        ollama.answerWith(request -> Reply.of(FakeOllama.asksForLines(request) ? GOOD_LINES : wrong));
        worker.processDueJobs();
        assertThat(document().status()).isEqualTo(DocumentStatus.NEEDS_REVIEW);
        assertThat(document().errorCount()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT rule_code FROM validation_issue").query(String.class).single())
                .isEqualTo("SOURCES_DISAGREE");
    }

    @Test
    void flagsTheSameInvoiceInAnotherFileAndMonth() throws IOException {
        ollama.answerWith(request -> Reply.of(FakeOllama.asksForLines(request) ? GOOD_LINES : GOOD_HEADER));
        worker.processDueJobs();
        long november = clients.openPeriod(client, YearMonth.of(2026, 11)).id();
        byte[] pdf = Files.readAllBytes(Path.of("samples", "synthetic", "pdfs", "01-same-state.pdf"));
        byte[] sameContentNewBytes = Arrays.copyOf(pdf, pdf.length + 1);
        sameContentNewBytes[pdf.length] = '\n';
        documents.upload(client, november,
                List.of(new MockMultipartFile("files", "again.pdf", null, sameContentNewBytes)));
        worker.processDueJobs();
        DocumentView second = documents.list(client, november, null).getFirst();
        assertThat(second.status()).isEqualTo(DocumentStatus.NEEDS_REVIEW);
        assertThat(jdbc.sql("SELECT actual FROM validation_issue WHERE rule_code = 'DUPLICATE'")
                .query(String.class).single()).contains("a.pdf (December 2026)");
        assertThat(document().status()).isEqualTo(DocumentStatus.CLEAN);
    }

    @Test
    void flagsAnswersThatNeverBecomeValid() throws Exception {
        ollama.answerWith(request -> FakeOllama.asksForLines(request)
                ? new Reply(200, "{\"a_lines\": [", "length") : Reply.of("not json"));
        worker.processDueJobs();
        assertThat(ollama.requests()).hasSize(4);
        assertThat(document().status()).isEqualTo(DocumentStatus.NEEDS_REVIEW);
        assertThat(jdbc.sql("SELECT count(*) FROM validation_issue WHERE rule_code = 'MODEL_ANSWER'")
                .query(Integer.class).single()).isEqualTo(2);
    }

    @Test
    void explainsThatOllamaIsNotRunning() {
        ollama.stop();
        worker.processDueJobs();
        assertThat(document().status()).isEqualTo(DocumentStatus.NEEDS_REVIEW);
        assertThat(document().lastError()).contains("Is Ollama running?");
        ollama.restart();
    }

    /** The client remembers the fallback, so later tests need a new one. */
    @Test
    @DirtiesContext
    void fallsBackWhenTheModelDoesNotFitOnTheGpu() {
        ollama.answerWith(request -> {
            if (request.at("/options/num_gpu").isNumber()) {
                return new Reply(500, "llama-server process has terminated", "");
            }
            return Reply.of(FakeOllama.asksForLines(request) ? GOOD_LINES : GOOD_HEADER);
        });
        worker.processDueJobs();
        assertThat(jdbc.sql("SELECT total FROM invoice").query(String.class).single()).isEqualTo("9842.98");
    }

    @Test
    void replacesOldValuesWhenProcessedAgain() {
        ollama.answerWith(request -> Reply.of(FakeOllama.asksForLines(request) ? GOOD_LINES : GOOD_HEADER));
        worker.processDueJobs();
        documents.reprocess(client, document().id());
        worker.processDueJobs();
        assertThat(count("invoice")).isEqualTo(1);
        assertThat(count("invoice_line")).isEqualTo(2);
        assertThat(count("extraction_run")).isEqualTo(2);
    }

    private DocumentView document() {
        return documents.list(client, period, null).getFirst();
    }

    private String rawOutput() {
        return jdbc.sql("SELECT raw_output::text FROM extraction_run").query(String.class).single();
    }

    private int count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }
}
