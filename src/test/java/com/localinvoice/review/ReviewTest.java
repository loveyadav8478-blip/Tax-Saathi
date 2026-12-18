package com.localinvoice.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.localinvoice.FakeOllama;
import com.localinvoice.FakeOllama.Reply;
import com.localinvoice.PostgresTestConfiguration;
import com.localinvoice.clients.ClientService;
import com.localinvoice.intake.DocumentService;
import com.localinvoice.intake.JobWorker;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Plays a person at the review screen, on an invoice that the model has read with mistakes. */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
class ReviewTest {

    private static final String HEADER = """
            {"a_supplierName": "Sample Backwater Electricals", "b_supplierGstin": "32BBBBB0000B1Z2",
             "c_buyerGstin": "32AAAAA0000A1ZB", "d_invoiceNumber": "SBE/26-27/0142", "e_invoiceDate": "05/11/2026",
             "f_placeOfSupply": "Kerala (32)", "g_taxableValue": "8,341.50", "h_cgst": "750.74", "i_sgst": "750.74",
             "j_igst": "", "k_cess": "", "l_roundOff": "", "m_total": "Rs. 9,842.98"}
            """;
    private static final String LINES = """
            {"a_lines": [
             {"a_description": "LED tube light, 20 W", "b_hsn": "9405", "c_quantity": "12", "d_rate": "285.00",
              "e_taxableValue": "3,420.00", "f_gstRate": "18", "g_cgst": "307.80", "h_sgst": "307.80", "i_igst": ""},
             {"a_description": "Copper wire, 1.5 sq mm, 90 m coil", "b_hsn": "8544", "c_quantity": "3",
              "d_rate": "1,640.50", "e_taxableValue": "4,921.50", "f_gstRate": "18", "g_cgst": "442.94",
              "h_sgst": "442.94", "i_igst": ""}]}
            """;

    /** The model takes the rate for the quantity, and invents an HSN code. */
    private static final String WRONG_LINES = LINES.replace("\"c_quantity\": \"3\"", "\"c_quantity\": \"12\"")
            .replace("\"8544\"", "\"7777\"");

    private static FakeOllama ollama;

    private final JsonMapper json = new JsonMapper();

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
    void openMonth() {
        jdbc.sql("TRUNCATE client CASCADE").update();
        client = clients.createClient("Client", "32AAAAA0000A1ZB").id();
        period = clients.openPeriod(client, YearMonth.of(2026, 12)).id();
    }

    @Test
    void correctsChecksAgainAndApproves() throws Exception {
        long id = read(WRONG_LINES, "");
        ObjectNode view = view(id);
        assertThat(view.at("/invoice/status").stringValue()).isEqualTo("NEEDS_REVIEW");
        assertThat(rules(view)).contains("NOT_IN_DOCUMENT lines[2].hsnSac", "LINE_AMOUNT lines[2].taxableValue");
        call(post(path(id) + "/approve"), version(view), 409);

        ObjectNode edit = editOf(view);
        line(edit, 1).put("quantity", "3").put("hsnSac", "8544");
        ObjectNode corrected = call(patch(path(id)), edit, 200);

        assertThat(corrected.at("/invoice/status").stringValue()).isEqualTo("CLEAN");
        assertThat(corrected.get("issues")).isEmpty();
        assertThat(corrected.get("corrections").toString()).isEqualTo("""
                [{"field":"lines[2].hsnSac","aiValue":null,"correctedValue":"8544"},\
                {"field":"lines[2].quantity","aiValue":"12","correctedValue":"3"}]""");

        ObjectNode approved = call(post(path(id) + "/approve"), version(corrected), 200);
        assertThat(approved.at("/invoice/status").stringValue()).isEqualTo("APPROVED");
        assertThat(jdbc.sql("SELECT status FROM document").query(String.class).single()).isEqualTo("APPROVED");
        assertThat(jdbc.sql("SELECT raw_output::text FROM extraction_run").query(String.class).single())
                .contains("7777");

        call(patch(path(id)), editOf(approved), 409);
        ObjectNode reopened = call(post(path(id) + "/reopen"), version(approved), 200);
        assertThat(reopened.at("/invoice/status").stringValue()).isEqualTo("CLEAN");
        call(post(path(id) + "/reopen"), version(reopened), 409);
    }

    @Test
    void refusesAnOldTab() throws Exception {
        long id = read(LINES, "");
        ObjectNode oldTab = view(id);
        ObjectNode edit = editOf(oldTab);
        fields(edit).put("supplierName", "Sample Backwater");
        call(patch(path(id)), edit, 200);

        fields(edit).put("supplierName", "Something else");
        call(patch(path(id)), edit, 409);
        call(post(path(id) + "/approve"), version(oldTab), 409);
        assertThat(view(id).at("/invoice/supplierName").stringValue()).isEqualTo("Sample Backwater");
    }

    @Test
    void keepsTheFirstValueThroughSeveralCorrections() throws Exception {
        long id = read(LINES, "");
        for (String name : List.of("First", "Second")) {
            ObjectNode edit = editOf(view(id));
            fields(edit).put("supplierName", name);
            call(patch(path(id)), edit, 200);
        }
        assertThat(view(id).get("corrections").toString())
                .isEqualTo("[{\"field\":\"supplierName\",\"aiValue\":\"Sample Backwater Electricals\","
                        + "\"correctedValue\":\"Second\"}]");
        assertThat(jdbc.sql("SELECT count(*) FROM field_correction").query(Long.class).single()).isEqualTo(2);

        ObjectNode back = editOf(view(id));
        fields(back).put("supplierName", "Sample Backwater Electricals");
        assertThat(call(patch(path(id)), back, 200).get("corrections")).isEmpty();
    }

    @Test
    void savingWithoutAChangeWritesNoHistory() throws Exception {
        long id = read(LINES, "");
        call(patch(path(id)), editOf(view(id)), 200);
        assertThat(jdbc.sql("SELECT count(*) FROM field_correction").query(Long.class).single()).isZero();
    }

    @Test
    void doubtStaysUntilAPersonConfirmsIt() throws Exception {
        long id = read(LINES.replace("\"8544\"", "\"7777\""), "");
        ObjectNode view = view(id);
        JsonNode issue = view.at("/issues/0");
        assertThat(issue.get("canBeConfirmed").booleanValue()).isTrue();

        ObjectNode saved = call(patch(path(id)), editOf(view), 200);
        assertThat(saved.at("/invoice/status").stringValue()).isEqualTo("NEEDS_REVIEW");

        ObjectNode edit = editOf(saved);
        edit.putArray("checkedIssues").add(saved.at("/issues/0/id").longValue());
        assertThat(call(patch(path(id)), edit, 200).at("/invoice/status").stringValue()).isEqualTo("CLEAN");
    }

    @Test
    void confirmingDoesNotSwitchOffARule() throws Exception {
        long id = read(LINES, "");
        ObjectNode edit = editOf(view(id));
        fields(edit).put("total", "9482.98");
        ObjectNode wrong = call(patch(path(id)), edit, 200);
        assertThat(rules(wrong)).contains("TOTAL_ARITHMETIC total", "NOT_IN_DOCUMENT total");

        ObjectNode again = editOf(wrong);
        ArrayNode checked = again.putArray("checkedIssues");
        wrong.get("issues").forEach(issue -> checked.add(issue.get("id").longValue()));
        assertThat(rules(call(patch(path(id)), again, 200))).containsExactly("TOTAL_ARITHMETIC total");
    }

    @Test
    void itemsKeepTheirNumbers() throws Exception {
        long id = read(WRONG_LINES, "");
        ObjectNode edit = editOf(view(id));
        ArrayNode lines = (ArrayNode) edit.get("lines");
        ObjectNode removed = (ObjectNode) lines.remove(0);
        ObjectNode view = call(patch(path(id)), edit, 200);
        assertThat(view.at("/lines/0/lineNumber").intValue()).isEqualTo(2);
        assertThat(rules(view)).contains("NOT_IN_DOCUMENT lines[2].hsnSac", "LINE_AMOUNT lines[2].taxableValue",
                "LINES_ARITHMETIC taxableValue");

        ObjectNode back = editOf(view);
        line(back, 0).put("quantity", "3").put("hsnSac", "8544");
        removed.putNull("lineNumber");
        ((ArrayNode) back.get("lines")).add(removed);
        ObjectNode restored = call(patch(path(id)), back, 200);
        assertThat(restored.at("/lines/1/lineNumber").intValue()).isEqualTo(3);
        assertThat(restored.at("/invoice/status").stringValue()).isEqualTo("CLEAN");
    }

    @Test
    void onlyOneCopyOfAnInvoiceCanBeApproved() throws Exception {
        long first = read(LINES, "");
        long second = read(LINES, "\n% copy");
        assertThat(rules(view(second))).containsExactly("DUPLICATE invoiceNumber");

        // The second copy is in review, and must not keep the first from being approved.
        call(post(path(first) + "/approve"), version(view(first)), 200);
        call(post(path(second) + "/approve"), version(view(second)), 409);
    }

    /** The person can keep either copy: leaving out the first one clears the way for the second. */
    @Test
    void leavingOutTheFirstCopyClearsTheSecond() throws Exception {
        long first = read(LINES, "");
        long second = read(LINES, "\n% copy");
        String file = "/api/clients/" + client + "/documents/" + view(first).at("/invoice/documentId").longValue();
        mockMvc.perform(post(file + "/leave-out")).andExpect(status().isNoContent());
        mockMvc.perform(post(file + "/leave-out")).andExpect(status().isConflict());
        mockMvc.perform(post(file + "/reprocess")).andExpect(status().isConflict());
        call(post(path(first) + "/approve"), version(view(first)), 409);

        call(post(path(second) + "/approve"), version(view(second)), 200);
        mockMvc.perform(post(file + "/put-back")).andExpect(status().isNoContent());
        assertThat(view(first).at("/invoice/status").stringValue()).isEqualTo("NEEDS_REVIEW");
        assertThat(rules(view(first))).containsExactly("DUPLICATE invoiceNumber");
        mockMvc.perform(post(file + "/put-back")).andExpect(status().isConflict());
    }

    @Test
    void keepsCorrectionsSafeFromANewReading() throws Exception {
        long id = read(LINES, "");
        ObjectNode view = view(id);
        ObjectNode edit = editOf(view);
        fields(edit).put("supplierName", "Corrected");
        call(patch(path(id)), edit, 200);
        mockMvc.perform(post("/api/clients/" + client + "/documents/" + view.at("/invoice/documentId").longValue()
                + "/reprocess")).andExpect(status().isConflict());
    }

    @Test
    void refusesChangesInALockedMonthAndFromAnotherClient() throws Exception {
        long id = read(LINES, "");
        ObjectNode view = view(id);
        long other = clients.createClient("Other", "29CCCCC0000C1ZG").id();
        call(patch("/api/clients/" + other + "/invoices/" + id), editOf(view), 404);
        call(post("/api/clients/" + other + "/invoices/" + id + "/approve"), version(view), 404);
        jdbc.sql("UPDATE filing_period SET status = 'LOCKED'").update();
        call(patch(path(id)), editOf(view), 409);
        call(post(path(id) + "/approve"), version(view), 409);
    }

    @ParameterizedTest
    @CsvSource({"total, 1.234", "total, 99999999999999", "total, 1e2000000000", "supplierGstin, 32BBBBB",
            "placeOfSupply, 99", "invoiceDate, 05/11/2026", "total, abc"})
    void refusesValuesThatCannotBeStored(String field, String value) throws Exception {
        long id = read(LINES, "");
        ObjectNode edit = editOf(view(id));
        fields(edit).put(field, value);
        call(patch(path(id)), edit, 400);
    }

    /** Uploads the sample once more when the suffix makes the file different. */
    private long read(String lines, String suffix) throws IOException {
        ollama.answerWith(request -> Reply.of(FakeOllama.asksForLines(request) ? lines : HEADER));
        byte[] pdf = Files.readAllBytes(Path.of("samples", "synthetic", "pdfs", "01-same-state.pdf"));
        byte[] end = suffix.getBytes(StandardCharsets.US_ASCII);
        byte[] content = Arrays.copyOf(pdf, pdf.length + end.length);
        System.arraycopy(end, 0, content, pdf.length, end.length);
        documents.upload(client, period, List.of(new MockMultipartFile("files", "a.pdf", null, content)));
        worker.processDueJobs();
        return jdbc.sql("SELECT max(id) FROM invoice").query(Long.class).single();
    }

    private String path(long invoiceId) {
        return "/api/clients/" + client + "/invoices/" + invoiceId;
    }

    private ObjectNode view(long invoiceId) throws Exception {
        return (ObjectNode) json.readTree(mockMvc.perform(get(path(invoiceId))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private ObjectNode call(MockHttpServletRequestBuilder request, JsonNode body, int expectedStatus)
            throws Exception {
        String answer = mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                .andExpect(status().is(expectedStatus)).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        return expectedStatus == 200 ? (ObjectNode) json.readTree(answer) : null;
    }

    /** The screen sends back what it received, apart from what the person changes. */
    private ObjectNode editOf(ObjectNode view) {
        ObjectNode edit = json.createObjectNode();
        edit.put("version", view.at("/invoice/version").intValue());
        ObjectNode fields = ((ObjectNode) view.get("invoice")).deepCopy();
        fields.remove(List.of("id", "documentId", "financialYear", "status", "version"));
        edit.set("invoice", fields);
        edit.set("lines", view.get("lines").deepCopy());
        return edit;
    }

    private ObjectNode version(ObjectNode view) {
        return json.createObjectNode().put("version", view.at("/invoice/version").intValue());
    }

    private static ObjectNode fields(ObjectNode edit) {
        return (ObjectNode) edit.get("invoice");
    }

    private static ObjectNode line(ObjectNode edit, int index) {
        return (ObjectNode) edit.get("lines").get(index);
    }

    private static List<String> rules(ObjectNode view) {
        return view.get("issues").valueStream()
                .map(issue -> issue.get("ruleCode").stringValue() + " " + issue.get("field").stringValue()).toList();
    }
}
