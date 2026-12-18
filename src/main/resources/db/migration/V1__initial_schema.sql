-- Every business table carries client_id. Composite foreign keys such as
-- (client_id, document_id) make the database reject rows that mix two clients.

CREATE TABLE client (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name        VARCHAR(200) NOT NULL,
    gstin       VARCHAR(15)  NOT NULL UNIQUE CHECK (length(gstin) = 15),
    state_code  VARCHAR(2)   NOT NULL CHECK (state_code = left(gstin, 2)),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE filing_period (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    client_id   BIGINT      NOT NULL REFERENCES client (id),
    period      VARCHAR(7)  NOT NULL CHECK (period ~ '^[0-9]{4}-(0[1-9]|1[0-2])$'),
    status      VARCHAR(10) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'LOCKED')),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (client_id, period),
    UNIQUE (client_id, id)
);

CREATE TABLE document (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    client_id           BIGINT       NOT NULL,
    filing_period_id    BIGINT       NOT NULL,
    filename            VARCHAR(255) NOT NULL,
    storage_path        VARCHAR(500) NOT NULL,
    sha256              VARCHAR(64)  NOT NULL CHECK (sha256 ~ '^[0-9a-f]{64}$'),
    page_count          INTEGER      CHECK (page_count > 0),
    status              VARCHAR(20)  NOT NULL DEFAULT 'UPLOADED'
        CHECK (status IN ('UPLOADED', 'QUEUED', 'EXTRACTING', 'CLEAN',
                          'NEEDS_REVIEW', 'UNSUPPORTED', 'APPROVED', 'EXPORTED')),
    unsupported_reason  VARCHAR(500),
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (client_id, sha256),
    UNIQUE (client_id, id),
    FOREIGN KEY (client_id, filing_period_id) REFERENCES filing_period (client_id, id),
    -- Nothing hidden: an unsupported file always says why.
    CHECK (status <> 'UNSUPPORTED' OR unsupported_reason IS NOT NULL)
);

CREATE INDEX ix_document_period_status ON document (client_id, filing_period_id, status);

CREATE TABLE job (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    client_id    BIGINT      NOT NULL,
    document_id  BIGINT      NOT NULL,
    status       VARCHAR(10) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'RUNNING', 'DONE', 'FAILED')),
    attempts     INTEGER     NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    locked_at    TIMESTAMPTZ,
    run_after    TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_error   TEXT,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    FOREIGN KEY (client_id, document_id) REFERENCES document (client_id, id)
);

CREATE INDEX ix_job_pending ON job (run_after) WHERE status = 'PENDING';

CREATE TABLE extraction_run (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    client_id       BIGINT       NOT NULL,
    document_id     BIGINT       NOT NULL,
    model_name      VARCHAR(100) NOT NULL,
    prompt_version  VARCHAR(50)  NOT NULL,
    raw_output      JSONB        NOT NULL,
    duration_ms     BIGINT       NOT NULL CHECK (duration_ms >= 0),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    FOREIGN KEY (client_id, document_id) REFERENCES document (client_id, id)
);

CREATE INDEX ix_extraction_run_document ON extraction_run (client_id, document_id);

-- What the AI said is never edited.
CREATE FUNCTION reject_extraction_run_update() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'extraction_run rows are immutable';
END;
$$;

CREATE TRIGGER extraction_run_immutable
    BEFORE UPDATE ON extraction_run
    FOR EACH ROW EXECUTE FUNCTION reject_extraction_run_update();

-- Extracted fields are nullable because the AI may miss them.
CREATE TABLE invoice (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    client_id        BIGINT        NOT NULL,
    document_id      BIGINT        NOT NULL,
    supplier_gstin   VARCHAR(15),
    supplier_name    VARCHAR(200),
    invoice_number   VARCHAR(50),
    invoice_date     DATE,
    place_of_supply  VARCHAR(2),
    taxable_value    NUMERIC(14,2),
    cgst             NUMERIC(14,2),
    sgst             NUMERIC(14,2),
    igst             NUMERIC(14,2),
    cess             NUMERIC(14,2),
    round_off        NUMERIC(14,2),
    total            NUMERIC(14,2),
    financial_year   VARCHAR(7)    CHECK (financial_year ~ '^[0-9]{4}-[0-9]{2}$'),
    status           VARCHAR(20)   NOT NULL
        CHECK (status IN ('CLEAN', 'NEEDS_REVIEW', 'APPROVED', 'EXPORTED')),
    version          INTEGER       NOT NULL DEFAULT 0,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    UNIQUE (client_id, document_id),
    UNIQUE (client_id, id),
    FOREIGN KEY (client_id, document_id) REFERENCES document (client_id, id),
    -- The unique index below ignores NULLs, so an approved invoice must have a full key.
    CHECK (status NOT IN ('APPROVED', 'EXPORTED')
           OR (supplier_gstin IS NOT NULL
               AND invoice_number IS NOT NULL
               AND financial_year IS NOT NULL))
);

-- Normalisation ignores case and spaces only.
CREATE UNIQUE INDEX uq_invoice_approved
    ON invoice (client_id, supplier_gstin, replace(upper(invoice_number), ' ', ''), financial_year)
    WHERE status IN ('APPROVED', 'EXPORTED');

CREATE TABLE invoice_line (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    client_id      BIGINT        NOT NULL,
    invoice_id     BIGINT        NOT NULL,
    line_number    INTEGER       NOT NULL CHECK (line_number > 0),
    description    VARCHAR(500),
    hsn_sac        VARCHAR(8),
    quantity       NUMERIC(14,3),
    rate           NUMERIC(14,4),
    taxable_value  NUMERIC(14,2),
    gst_rate       NUMERIC(5,2),
    cgst           NUMERIC(14,2),
    sgst           NUMERIC(14,2),
    igst           NUMERIC(14,2),
    cess           NUMERIC(14,2),
    UNIQUE (invoice_id, line_number),
    FOREIGN KEY (client_id, invoice_id) REFERENCES invoice (client_id, id)
);

CREATE TABLE validation_issue (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    client_id   BIGINT       NOT NULL,
    invoice_id  BIGINT       NOT NULL,
    rule_code   VARCHAR(50)  NOT NULL,
    severity    VARCHAR(10)  NOT NULL CHECK (severity IN ('ERROR', 'WARNING')),
    field       VARCHAR(100),
    expected    VARCHAR(500),
    actual      VARCHAR(500),
    resolved    BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    FOREIGN KEY (client_id, invoice_id) REFERENCES invoice (client_id, id)
);

CREATE INDEX ix_validation_issue_invoice ON validation_issue (client_id, invoice_id);

CREATE TABLE field_correction (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    client_id        BIGINT       NOT NULL,
    invoice_id       BIGINT       NOT NULL,
    field_path       VARCHAR(100) NOT NULL,
    ai_value         TEXT,
    corrected_value  TEXT,
    corrected_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    FOREIGN KEY (client_id, invoice_id) REFERENCES invoice (client_id, id)
);

CREATE INDEX ix_field_correction_invoice ON field_correction (client_id, invoice_id);
