package com.localinvoice.intake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.localinvoice.FakeOllama;
import com.localinvoice.PostgresTestConfiguration;
import com.localinvoice.clients.ClientService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Covers the path from an upload to a processed document, including crashes and retries. */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
class IntakeTest {

    private static final Path SAMPLES = Path.of("samples", "synthetic", "pdfs");
    private static final String GSTIN_A = "32AAAAA0000A1ZB";
    private static final String GSTIN_B = "32BBBBB0000B1Z2";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private ClientService clients;
    @Autowired
    private DocumentService documents;
    @Autowired
    private JobQueue queue;
    @Autowired
    private JobWorker worker;
    @MockitoSpyBean
    private DocumentProcessor processor;

    private static FakeOllama ollama;

    @DynamicPropertySource
    static void startFakeOllama(DynamicPropertyRegistry registry) throws IOException {
        ollama = new FakeOllama();
        registry.add("spring.ai.ollama.base-url", ollama::url);
    }

    @AfterAll
    static void stopFakeOllama() {
        ollama.stop();
    }

    private long clientA;
    private long clientB;
    private long december;

    @BeforeEach
    void startWithTwoClients() {
        jdbc.sql("TRUNCATE client CASCADE").update();
        clientA = clients.createClient("Client A", GSTIN_A).id();
        clientB = clients.createClient("Client B", GSTIN_B).id();
        december = clients.openPeriod(clientA, YearMonth.of(2026, 12)).id();
    }

    @Test
    void createsClientsAndPeriods() throws Exception {
        postJson("/api/clients", "{\"name\": \"C\", \"gstin\": \" 29ccccc0000c1zg \"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.gstin").value("29CCCCC0000C1ZG"))
                .andExpect(jsonPath("$.stateCode").value("29"));
        postJson("/api/clients/" + clientA + "/periods", "{\"period\": \"2027-01\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN"));
        mockMvc.perform(get("/api/clients/" + clientA + "/periods"))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].period").value("2027-01"));
    }

    @Test
    void rejectsBadClientsAndPeriods() throws Exception {
        postJson("/api/clients", "{\"name\": \"C\", \"gstin\": \"29CCCCC0000C1ZX\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("GSTIN is not valid")));
        postJson("/api/clients", "{\"name\": \" \", \"gstin\": \"29CCCCC0000C1ZG\"}")
                .andExpect(status().isBadRequest());
        postJson("/api/clients", "{\"name\": \"Again\", \"gstin\": \"" + GSTIN_A + "\"}")
                .andExpect(status().isConflict());
        postJson("/api/clients/" + clientA + "/periods", "{\"period\": \"2026-12\"}")
                .andExpect(status().isConflict());
        postJson("/api/clients/" + clientA + "/periods", "{\"period\": \"2026-13\"}")
                .andExpect(status().isBadRequest());
        postJson("/api/clients/999999/periods", "{\"period\": \"2026-12\"}")
                .andExpect(status().isNotFound());
    }

    @Test
    void uploadsAndProcessesEveryKindOfFile() throws Exception {
        mockMvc.perform(multipart(documentsUrl())
                        .file(file("good.pdf", sample("03-many-lines.pdf")))
                        .file(file("photo.pdf", "not a pdf".getBytes(StandardCharsets.UTF_8)))
                        .file(file("damaged.pdf", "%PDF-1.7 broken".getBytes(StandardCharsets.UTF_8)))
                        .file(file("locked.pdf", passwordProtected())))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].outcome").value("QUEUED"));
        mockMvc.perform(get(documentsUrl() + "?status=QUEUED")).andExpect(jsonPath("$.length()").value(4));

        worker.processDueJobs();

        mockMvc.perform(get(documentsUrl()))
                .andExpect(jsonPath("$[0].status").value("NEEDS_REVIEW"))
                .andExpect(jsonPath("$[0].pageCount").value(2))
                .andExpect(jsonPath("$[1].unsupportedReason").value(containsString("not a PDF")))
                .andExpect(jsonPath("$[2].unsupportedReason").value(containsString("damaged")))
                .andExpect(jsonPath("$[3].unsupportedReason").value(containsString("password")));
        mockMvc.perform(get("/api/clients/" + clientA + "/periods/" + december + "/summary"))
                .andExpect(jsonPath("$.NEEDS_REVIEW").value(1))
                .andExpect(jsonPath("$.UNSUPPORTED").value(3))
                .andExpect(jsonPath("$.QUEUED").value(0));
    }

    @Test
    void showsWhatWasFoundInADocument() throws Exception {
        long document = upload("a.pdf", sample("02-other-state-mixed-rates.pdf"));
        mockMvc.perform(get("/api/clients/" + clientA + "/documents/" + document + "/scan"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gstins.length()").value(2))
                .andExpect(jsonPath("$.invoiceNumbers[0]").value("EDS-2026-00871"))
                .andExpect(jsonPath("$.dates[0]").value("2026-11-18"))
                .andExpect(jsonPath("$.amounts[0]").value(140314.00));
        mockMvc.perform(get("/api/clients/" + clientB + "/documents/" + document + "/scan"))
                .andExpect(status().isNotFound());
        long notPdf = upload("b.pdf", "text".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(get("/api/clients/" + clientA + "/documents/" + notPdf + "/scan"))
                .andExpect(status().is(422));
    }

    @Test
    void recognisesTheSameFileUnderAnotherNameAndMonth() throws Exception {
        long first = upload("first.pdf", sample("01-same-state.pdf"));
        long january = clients.openPeriod(clientA, YearMonth.of(2027, 1)).id();
        mockMvc.perform(multipart("/api/clients/" + clientA + "/periods/" + january + "/documents")
                        .file(file("copy.pdf", sample("01-same-state.pdf"))))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$[0].outcome").value("ALREADY_UPLOADED"))
                .andExpect(jsonPath("$[0].documentId").value(first))
                .andExpect(jsonPath("$[0].period").value("2026-12"));
    }

    @Test
    void keepsClientsApart() throws Exception {
        long document = upload("a.pdf", sample("01-same-state.pdf"));
        mockMvc.perform(get("/api/clients/" + clientB + "/periods/" + december + "/documents"))
                .andExpect(status().isNotFound());
        mockMvc.perform(multipart("/api/clients/" + clientB + "/periods/" + december + "/documents")
                .file(file("b.pdf", sample("02-other-state-mixed-rates.pdf")))).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/clients/" + clientB + "/documents/" + document + "/file"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/clients/" + clientB + "/documents/" + document + "/reprocess"))
                .andExpect(status().isNotFound());
    }

    @Test
    void refusesUploadsToLockedPeriod() throws Exception {
        jdbc.sql("UPDATE filing_period SET status = 'LOCKED' WHERE id = ?").params(december).update();
        mockMvc.perform(multipart(documentsUrl()).file(file("a.pdf", sample("01-same-state.pdf"))))
                .andExpect(status().isConflict());
    }

    @Test
    void servesPdfsInlineAndOtherFilesOnlyAsDownloads() throws Exception {
        long pdf = upload("C:\\invoices\\a b.pdf", sample("01-same-state.pdf"));
        long page = upload("page.html", "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(get("/api/clients/" + clientA + "/documents/" + pdf + "/file"))
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(content().bytes(sample("01-same-state.pdf")))
                .andExpect(header().string("Content-Disposition", startsWith("inline")))
                .andExpect(header().string("Content-Disposition", containsString("a%20b.pdf")));
        mockMvc.perform(get("/api/clients/" + clientA + "/documents/" + page + "/file"))
                .andExpect(content().contentType(MediaType.APPLICATION_OCTET_STREAM))
                .andExpect(header().string("Content-Disposition", startsWith("attachment")));
    }

    @Test
    void retriesThreeTimesThenAsksForReview() throws Exception {
        long document = upload("a.pdf", sample("01-same-state.pdf"));
        doThrow(new IOException("disk problem")).when(processor).process(anyLong(), anyLong(), any());

        worker.processDueJobs();

        DocumentView view = onlyDocument();
        assertThat(view.status()).isEqualTo(DocumentStatus.NEEDS_REVIEW);
        assertThat(view.lastError()).contains("disk problem");
        assertThat(jobs("FAILED")).isEqualTo(1);
        assertThat(jdbc.sql("SELECT attempts FROM job").query(Integer.class).single()).isEqualTo(3);

        reset(processor);
        mockMvc.perform(post("/api/clients/" + clientA + "/documents/" + document + "/reprocess"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("QUEUED"));
        mockMvc.perform(post("/api/clients/" + clientA + "/documents/" + document + "/reprocess"))
                .andExpect(status().isConflict());
        worker.processDueJobs();
        assertThat(onlyDocument().lastError()).isNull();
        assertThat(onlyDocument().pageCount()).isEqualTo(1);
    }

    @Test
    void oneBadFileDoesNotStopTheRest() throws Exception {
        upload("a.pdf", sample("01-same-state.pdf"));
        upload("b.pdf", sample("02-other-state-mixed-rates.pdf"));
        doThrow(new IllegalStateException("unexpected")).doCallRealMethod().when(processor).process(anyLong(), anyLong(), any());
        worker.processDueJobs();
        assertThat(documents.summary(clientA, december)).containsEntry(DocumentStatus.NEEDS_REVIEW, 2L);
        assertThat(jobs("DONE")).isEqualTo(2);
    }

    @Test
    void resumesWorkThatACrashInterrupted() throws Exception {
        upload("a.pdf", sample("01-same-state.pdf"));
        queue.claimNext().orElseThrow();
        assertThat(onlyDocument().status()).isEqualTo(DocumentStatus.EXTRACTING);
        worker.processDueJobs();
        assertThat(jobs("RUNNING")).isEqualTo(1);

        assertThat(queue.recoverInterrupted()).isEqualTo(1);
        assertThat(onlyDocument().status()).isEqualTo(DocumentStatus.QUEUED);
        worker.processDueJobs();
        assertThat(onlyDocument().pageCount()).isEqualTo(1);
    }

    @Test
    void givesUpOnAFileThatKeepsCrashingTheApp() throws Exception {
        upload("a.pdf", sample("01-same-state.pdf"));
        for (int crash = 1; crash <= 3; crash++) {
            queue.claimNext().orElseThrow();
            queue.recoverInterrupted();
        }
        assertThat(queue.claimNext()).isEmpty();
        assertThat(onlyDocument().status()).isEqualTo(DocumentStatus.NEEDS_REVIEW);
        assertThat(onlyDocument().lastError()).contains("app stopped");
    }

    @Test
    void neverGivesOneJobToTwoWorkers() throws Exception {
        int fileCount = 40;
        for (int i = 0; i < fileCount; i++) {
            upload(i + ".pdf", ("file " + i).getBytes(StandardCharsets.UTF_8));
        }
        Callable<List<Long>> claimEverything = () -> {
            List<Long> claimed = new ArrayList<>();
            Optional<JobQueue.Job> job = queue.claimNext();
            while (job.isPresent()) {
                claimed.add(job.get().documentId());
                job = queue.claimNext();
            }
            return claimed;
        };
        List<Long> all = new ArrayList<>();
        try (ExecutorService threads = Executors.newFixedThreadPool(4)) {
            for (Future<List<Long>> result : threads.invokeAll(
                    List.of(claimEverything, claimEverything, claimEverything, claimEverything))) {
                all.addAll(result.get());
            }
        }
        assertThat(all).hasSize(fileCount).doesNotHaveDuplicates();
    }

    @Test
    void refusesRequestsFromOtherWebsites() throws Exception {
        mockMvc.perform(get("/api/clients").header("Origin", "https://evil.example"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("http://evil.example/api/clients")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/clients").header("Origin", "http://localhost:5173"))
                .andExpect(status().isOk());
    }

    private ResultActions postJson(String url, String body) throws Exception {
        return mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String documentsUrl() {
        return "/api/clients/" + clientA + "/periods/" + december + "/documents";
    }

    private long upload(String name, byte[] content) throws IOException {
        return documents.upload(clientA, december, List.of(file(name, content))).getFirst().documentId();
    }

    private DocumentView onlyDocument() {
        List<DocumentView> all = documents.list(clientA, december, null);
        assertThat(all).hasSize(1);
        return all.getFirst();
    }

    private int jobs(String status) {
        return jdbc.sql("SELECT count(*) FROM job WHERE status = ?").params(status).query(Integer.class).single();
    }

    private static MockMultipartFile file(String name, byte[] content) {
        return new MockMultipartFile("files", name, null, content);
    }

    private static byte[] sample(String name) throws IOException {
        return Files.readAllBytes(SAMPLES.resolve(name));
    }

    private static byte[] passwordProtected() throws IOException {
        try (PDDocument document = Loader.loadPDF(sample("01-same-state.pdf"))) {
            document.protect(new StandardProtectionPolicy("owner", "user", new AccessPermission()));
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            document.save(output);
            return output.toByteArray();
        }
    }
}
