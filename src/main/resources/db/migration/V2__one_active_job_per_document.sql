-- Two jobs for one document could overwrite each other's results.
CREATE UNIQUE INDEX uq_job_active
    ON job (document_id)
    WHERE status IN ('PENDING', 'RUNNING');
