package com.localinvoice.extraction;

import com.localinvoice.AppProperties;
import com.localinvoice.intake.DocumentStatus;
import com.localinvoice.validation.InvoiceStore;
import java.time.Duration;
import tools.jackson.databind.JsonNode;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Saves what the model said and what the app made of it. Joins the transaction that completes the job. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
class ExtractionStore {

    private final JdbcClient jdbc;
    private final InvoiceStore invoices;
    private final AppProperties.Extraction settings;

    ExtractionStore(JdbcClient jdbc, InvoiceStore invoices, AppProperties properties) {
        this.jdbc = jdbc;
        this.invoices = invoices;
        this.settings = properties.extraction();
    }

    void save(long clientId, long documentId, JsonNode rawOutput, Duration duration, ExtractedInvoice invoice,
            DocumentStatus status) {
        jdbc.sql("""
                INSERT INTO extraction_run
                    (client_id, document_id, model_name, prompt_version, raw_output, duration_ms)
                VALUES (?, ?, ?, ?, ?::jsonb, ?)
                """)
                .params(clientId, documentId, settings.model(), settings.promptVersion(),
                        rawOutput.toString(), duration.toMillis())
                .update();
        invoices.clear(clientId, documentId);
        invoices.insert(clientId, documentId, invoice.values(), invoice.issues(), status.name());
    }
}
