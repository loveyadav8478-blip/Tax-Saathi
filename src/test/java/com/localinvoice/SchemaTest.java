package com.localinvoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

/** Checks the rules the database itself must enforce, even if application code has a bug. */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestConfiguration.class)
@Transactional
class SchemaTest {

    private static final String SUPPLIER = "29AAAAA0000A1Z5";

    @Autowired
    private JdbcClient jdbc;

    private long clientA;
    private long clientB;
    private long periodA;
    private int fileCounter;

    @BeforeEach
    void createClients() {
        clientA = insertClient("Client A", "32AAAAA0000A1Z1");
        clientB = insertClient("Client B", "32BBBBB0000B1Z2");
        periodA = insertPeriod(clientA);
    }

    @Test
    void createsAllNineTables() {
        Integer tableCount = jdbc.sql("""
                SELECT count(*) FROM information_schema.tables
                WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history'
                """).query(Integer.class).single();
        assertThat(tableCount).isEqualTo(9);
    }

    @Test
    void blocksApprovedDuplicateThatDiffersOnlyInCaseAndSpaces() {
        insertInvoice("INV 001", "2026-27", "APPROVED");
        assertThatThrownBy(() -> insertInvoice("inv001", "2026-27", "APPROVED"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_invoice_approved");
    }

    @Test
    void allowsSameNumberInAnotherFinancialYear() {
        insertInvoice("INV001", "2025-26", "APPROVED");
        insertInvoice("INV001", "2026-27", "APPROVED");
    }

    @Test
    void allowsDuplicateThatIsStillInReview() {
        insertInvoice("INV001", "2026-27", "APPROVED");
        insertInvoice("INV001", "2026-27", "NEEDS_REVIEW");
    }

    @Test
    void rejectsApprovalWithoutInvoiceNumber() {
        assertThatThrownBy(() -> insertInvoice(null, "2026-27", "APPROVED"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsDocumentPlacedInAnotherClientsPeriod() {
        assertThatThrownBy(() -> insertDocument(clientB, periodA))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsEditsToAiOutput() {
        long document = insertDocument(clientA, periodA);
        jdbc.sql("""
                INSERT INTO extraction_run
                    (client_id, document_id, model_name, prompt_version, raw_output, duration_ms)
                VALUES (?, ?, 'test-model', 'v1', '{}'::jsonb, 10)
                """).params(clientA, document).update();

        assertThatThrownBy(() -> jdbc.sql("UPDATE extraction_run SET model_name = 'other'").update())
                .hasMessageContaining("immutable");
    }

    private long insertClient(String name, String gstin) {
        return jdbc.sql("INSERT INTO client (name, gstin, state_code) VALUES (?, ?, '32') RETURNING id")
                .params(name, gstin).query(Long.class).single();
    }

    private long insertPeriod(long clientId) {
        return jdbc.sql("INSERT INTO filing_period (client_id, period) VALUES (?, '2026-12') RETURNING id")
                .params(clientId).query(Long.class).single();
    }

    private long insertDocument(long clientId, long periodId) {
        fileCounter++;
        String sha256 = String.format("%064x", fileCounter);
        return jdbc.sql("""
                INSERT INTO document (client_id, filing_period_id, filename, storage_path, sha256)
                VALUES (?, ?, 'test.pdf', '/tmp/test.pdf', ?) RETURNING id
                """).params(clientId, periodId, sha256).query(Long.class).single();
    }

    private void insertInvoice(String number, String financialYear, String status) {
        long document = insertDocument(clientA, periodA);
        jdbc.sql("""
                INSERT INTO invoice
                    (client_id, document_id, supplier_gstin, invoice_number, financial_year, status)
                VALUES (:client, :document, :supplier, :number, :year, :status)
                """)
                .param("client", clientA)
                .param("document", document)
                .param("supplier", SUPPLIER)
                .param("number", number)
                .param("year", financialYear)
                .param("status", status)
                .update();
    }
}
