package com.localinvoice.intake;

import com.localinvoice.AppProperties;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * The work queue, kept in the job table so that it survives a crash.
 * A job and its document always change together, in one transaction.
 */
@Repository
public class JobQueue {

    private static final int MAX_ERROR_LENGTH = 1000;

    public record Job(long id, long clientId, long documentId, int attempts, String storagePath) {
    }

    private final JdbcClient jdbc;
    private final AppProperties.Worker settings;

    public JobQueue(JdbcClient jdbc, AppProperties properties) {
        this.jdbc = jdbc;
        this.settings = properties.worker();
    }

    @Transactional
    public void enqueue(long clientId, long documentId) {
        jdbc.sql("INSERT INTO job (client_id, document_id) VALUES (?, ?)")
                .params(clientId, documentId).update();
        setDocumentStatus(clientId, documentId, DocumentStatus.QUEUED);
    }

    /** Takes the next due job. SKIP LOCKED means two workers never take the same one. */
    @Transactional
    public Optional<Job> claimNext() {
        Optional<Job> claimed = jdbc.sql("""
                UPDATE job SET status = 'RUNNING', attempts = attempts + 1, locked_at = now()
                FROM document
                WHERE job.id = (SELECT id FROM job
                                WHERE status = 'PENDING' AND run_after <= now()
                                ORDER BY run_after, id
                                FOR UPDATE SKIP LOCKED
                                LIMIT 1)
                  AND document.client_id = job.client_id AND document.id = job.document_id
                RETURNING job.id, job.client_id, job.document_id, job.attempts, document.storage_path
                """).query(Job.class).optional();
        claimed.ifPresent(job -> setDocumentStatus(job.clientId(), job.documentId(), DocumentStatus.EXTRACTING));
        return claimed;
    }

    @Transactional
    public void complete(Job job, DocumentProcessor.Result result) {
        jdbc.sql("UPDATE job SET status = 'DONE', locked_at = NULL, last_error = NULL WHERE id = ?")
                .params(job.id()).update();
        jdbc.sql("""
                UPDATE document SET status = :status, page_count = :pageCount, unsupported_reason = :reason
                WHERE client_id = :client AND id = :document
                """)
                .param("status", result.status().name())
                .param("pageCount", result.pageCount())
                .param("reason", result.unsupportedReason())
                .param("client", job.clientId())
                .param("document", job.documentId())
                .update();
        result.details().save(job.clientId(), job.documentId());
    }

    /** Schedules another attempt, or gives up and hands the document to a person. */
    @Transactional
    public void fail(Job job, String error) {
        String shortError = error.length() > MAX_ERROR_LENGTH ? error.substring(0, MAX_ERROR_LENGTH) : error;
        if (job.attempts() >= settings.maxAttempts()) {
            jdbc.sql("UPDATE job SET status = 'FAILED', locked_at = NULL, last_error = ? WHERE id = ?")
                    .params(shortError, job.id()).update();
            setDocumentStatus(job.clientId(), job.documentId(), DocumentStatus.NEEDS_REVIEW);
            return;
        }
        long waitSeconds = settings.retryDelay().toSeconds() * job.attempts();
        jdbc.sql("""
                UPDATE job SET status = 'PENDING', locked_at = NULL, last_error = ?,
                               run_after = now() + make_interval(secs => ?)
                WHERE id = ?
                """).params(shortError, waitSeconds, job.id()).update();
        setDocumentStatus(job.clientId(), job.documentId(), DocumentStatus.QUEUED);
    }

    /**
     * Puts back jobs that were running when the app stopped. Call it only at startup, before any
     * work begins. A file that keeps crashing the app still runs out of attempts.
     */
    @Transactional
    public int recoverInterrupted() {
        List<Job> interrupted = jdbc.sql("""
                SELECT job.id, job.client_id, job.document_id, job.attempts, document.storage_path
                FROM job JOIN document ON document.client_id = job.client_id AND document.id = job.document_id
                WHERE job.status = 'RUNNING'
                FOR UPDATE OF job
                """).query(Job.class).list();
        for (Job job : interrupted) {
            fail(job, "The app stopped while this file was being processed.");
        }
        return interrupted.size();
    }

    private void setDocumentStatus(long clientId, long documentId, DocumentStatus status) {
        jdbc.sql("UPDATE document SET status = ?, unsupported_reason = NULL WHERE client_id = ? AND id = ?")
                .params(status.name(), clientId, documentId).update();
    }
}
