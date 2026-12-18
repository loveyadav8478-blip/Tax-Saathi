package com.localinvoice.intake;

import com.localinvoice.clients.ClientService;
import com.localinvoice.clients.FilingPeriod;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DocumentService {

    private static final int MAX_FILENAME_LENGTH = 255;

    private static final String SELECT_VIEW = """
            SELECT document.id, filename, document.status, page_count, unsupported_reason,
                   latest_job.last_error, invoice.id AS invoice_id, supplier_name, invoice_number, invoice_date,
                   cgst + sgst + igst AS gst, total,
                   coalesce(issues.error_count, 0) AS error_count, coalesce(issues.warning_count, 0) AS warning_count,
                   document.created_at
            FROM document
            LEFT JOIN invoice ON invoice.client_id = document.client_id AND invoice.document_id = document.id
            LEFT JOIN LATERAL (SELECT last_error FROM job
                               WHERE job.client_id = document.client_id AND job.document_id = document.id
                               ORDER BY job.id DESC LIMIT 1) latest_job ON TRUE
            LEFT JOIN LATERAL (SELECT count(*) FILTER (WHERE severity = 'ERROR') AS error_count,
                                      count(*) FILTER (WHERE severity = 'WARNING') AS warning_count
                               FROM validation_issue
                               WHERE validation_issue.client_id = invoice.client_id
                                 AND validation_issue.invoice_id = invoice.id AND NOT resolved) issues ON TRUE
            """;

    public record StoredDocument(String filename, Path file) {
    }

    private record DocumentFile(String filename, String storagePath) {
    }

    private record StatusCount(DocumentStatus status, long count) {
    }

    private final JdbcClient jdbc;
    private final ClientService clients;
    private final FileStore fileStore;
    private final JobQueue queue;
    private final TransactionTemplate transaction;

    public DocumentService(JdbcClient jdbc, ClientService clients, FileStore fileStore, JobQueue queue,
            TransactionTemplate transaction) {
        this.jdbc = jdbc;
        this.clients = clients;
        this.fileStore = fileStore;
        this.queue = queue;
        this.transaction = transaction;
    }

    /**
     * Each file is saved on its own. If the upload breaks half way, the finished files stay, and
     * uploading the batch again skips them.
     */
    public List<UploadResult> upload(long clientId, long periodId, List<MultipartFile> files) throws IOException {
        FilingPeriod period = clients.requirePeriod(clientId, periodId);
        if (period.status() == FilingPeriod.Status.LOCKED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The period " + period.period() + " is locked.");
        }
        List<UploadResult> results = new ArrayList<>();
        for (MultipartFile file : files) {
            String filename = cleanFilename(file.getOriginalFilename());
            // The file reaches the disk before its row, so a row never points at a missing file.
            FileStore.StoredFile stored = fileStore.save(file.getInputStream());
            results.add(transaction.execute(status -> register(clientId, period, filename, stored)));
        }
        return results;
    }

    private UploadResult register(long clientId, FilingPeriod period, String filename, FileStore.StoredFile stored) {
        Optional<Long> newId = jdbc.sql("""
                INSERT INTO document (client_id, filing_period_id, filename, storage_path, sha256)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (client_id, sha256) DO NOTHING
                RETURNING id
                """)
                .params(clientId, period.id(), filename, stored.path(), stored.sha256())
                .query(Long.class).optional();
        if (newId.isPresent()) {
            queue.enqueue(clientId, newId.get());
            return new UploadResult(filename, UploadResult.Outcome.QUEUED, newId.get(), period.period());
        }
        return jdbc.sql("""
                SELECT document.id, filing_period.period
                FROM document JOIN filing_period ON filing_period.id = document.filing_period_id
                WHERE document.client_id = ? AND sha256 = ?
                """)
                .params(clientId, stored.sha256())
                .query((row, index) -> new UploadResult(filename, UploadResult.Outcome.ALREADY_UPLOADED,
                        row.getLong("id"), row.getString("period")))
                .single();
    }

    /**
     * @param status null for every document; with a status, the worst documents come first
     */
    public List<DocumentView> list(long clientId, long periodId, DocumentStatus status) {
        clients.requirePeriod(clientId, periodId);
        return jdbc.sql(SELECT_VIEW + """
                WHERE document.client_id = :client AND filing_period_id = :period
                  AND (CAST(:status AS VARCHAR) IS NULL OR document.status = :status)
                ORDER BY CASE WHEN CAST(:status AS VARCHAR) IS NULL THEN 0 ELSE coalesce(error_count, 0) END DESC,
                         document.id
                """)
                .param("client", clientId)
                .param("period", periodId)
                .param("status", status == null ? null : status.name())
                .query(DocumentView.class).list();
    }

    /** Counts every status, including those with no documents. */
    public Map<DocumentStatus, Long> summary(long clientId, long periodId) {
        clients.requirePeriod(clientId, periodId);
        Map<DocumentStatus, Long> counts = new EnumMap<>(DocumentStatus.class);
        for (DocumentStatus status : DocumentStatus.values()) {
            counts.put(status, 0L);
        }
        List<StatusCount> found = jdbc.sql("""
                SELECT status, count(*) AS count FROM document
                WHERE client_id = ? AND filing_period_id = ? GROUP BY status
                """).params(clientId, periodId).query(StatusCount.class).list();
        for (StatusCount row : found) {
            counts.put(row.status(), row.count());
        }
        return counts;
    }

    public StoredDocument file(long clientId, long documentId) {
        DocumentFile document = jdbc.sql("SELECT filename, storage_path FROM document WHERE client_id = ? AND id = ?")
                .params(clientId, documentId).query(DocumentFile.class).optional()
                .orElseThrow(DocumentService::notFound);
        return new StoredDocument(document.filename(), fileStore.locate(document.storagePath()));
    }

    @Transactional
    public DocumentView reprocess(long clientId, long documentId) {
        String current = jdbc.sql("SELECT status FROM document WHERE client_id = ? AND id = ? FOR UPDATE")
                .params(clientId, documentId).query(String.class).optional()
                .orElseThrow(DocumentService::notFound);
        switch (DocumentStatus.valueOf(current)) {
            case UPLOADED, QUEUED, EXTRACTING ->
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "This document is already in the queue.");
            case LEFT_OUT -> throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This document is left out. Put it back first.");
            case APPROVED, EXPORTED ->
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "This document is already approved.");
            case CLEAN, NEEDS_REVIEW, UNSUPPORTED -> {
                refuseWhenCorrected(clientId, documentId);
                queue.enqueue(clientId, documentId);
            }
        }
        return jdbc.sql(SELECT_VIEW + "WHERE document.client_id = ? AND document.id = ?")
                .params(clientId, documentId).query(DocumentView.class).single();
    }

    /** A new reading replaces the values, so it would throw away a person's work. */
    private void refuseWhenCorrected(long clientId, long documentId) {
        boolean corrected = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM field_correction
                               JOIN invoice ON invoice.client_id = field_correction.client_id
                                           AND invoice.id = field_correction.invoice_id
                               WHERE invoice.client_id = ? AND invoice.document_id = ?)
                """).params(clientId, documentId).query(Boolean.class).single();
        if (corrected) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "You have corrected this invoice. Reading it again would discard your corrections.");
        }
    }

    /** Some browsers send a whole path. Only the last part is the name. */
    private static String cleanFilename(String original) {
        String name = original == null ? "" : original;
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        name = name.replaceAll("\\p{Cntrl}", "").strip();
        if (name.isEmpty()) {
            return "unnamed";
        }
        return name.length() > MAX_FILENAME_LENGTH ? name.substring(0, MAX_FILENAME_LENGTH) : name;
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "This client has no such document.");
    }
}
