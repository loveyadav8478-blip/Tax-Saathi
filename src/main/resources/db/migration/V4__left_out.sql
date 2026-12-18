-- A person can leave a file out of the books: the second copy of an invoice, or one that is not the client's.
ALTER TABLE document DROP CONSTRAINT document_status_check;
ALTER TABLE document ADD CONSTRAINT document_status_check
    CHECK (status IN ('UPLOADED', 'QUEUED', 'EXTRACTING', 'CLEAN', 'NEEDS_REVIEW', 'UNSUPPORTED',
                      'LEFT_OUT', 'APPROVED', 'EXPORTED'));

ALTER TABLE invoice DROP CONSTRAINT invoice_status_check;
ALTER TABLE invoice ADD CONSTRAINT invoice_status_check
    CHECK (status IN ('CLEAN', 'NEEDS_REVIEW', 'LEFT_OUT', 'APPROVED', 'EXPORTED'));
