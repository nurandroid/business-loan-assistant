ALTER TABLE application_drafts DROP CONSTRAINT application_drafts_ai_status_check;
ALTER TABLE application_drafts ADD CONSTRAINT application_drafts_ai_status_check CHECK (ai_status IN ('IDLE', 'RUNNING'));

CREATE TABLE ai_budget (
    id integer PRIMARY KEY CHECK (id = 1),
    limit_usd numeric(18,6) NOT NULL CHECK (limit_usd >= 0)
);
INSERT INTO ai_budget (id, limit_usd) VALUES (1, 5.000000);

CREATE TABLE ai_extractions (
    operation_id uuid PRIMARY KEY,
    application_id uuid NOT NULL,
    data_version integer NOT NULL,
    idempotency_key uuid NOT NULL,
    purpose text NOT NULL DEFAULT 'MONTHLY_REVENUE_EXTRACTION' CHECK (purpose = 'MONTHLY_REVENUE_EXTRACTION'),
    mode text NOT NULL CHECK (mode IN ('DEMO', 'REAL')),
    status text NOT NULL CHECK (status IN ('RUNNING', 'SUCCEEDED', 'FAILED')),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    completed_at timestamptz,
    duration_millis bigint CHECK (duration_millis >= 0),
    revenue_rub numeric CHECK (revenue_rub >= 0 AND revenue_rub = trunc(revenue_rub, 2)),
    evidence text,
    error_code text,
    error_message text,
    model text,
    instruction_version text,
    schema_version text,
    sends integer CHECK (sends BETWEEN 0 AND 2),
    input_tokens bigint CHECK (input_tokens >= 0),
    output_tokens bigint CHECK (output_tokens >= 0),
    accounting_status text NOT NULL CHECK (accounting_status IN ('NOT_APPLICABLE', 'RESERVED', 'SETTLED', 'UNKNOWN')),
    reserved_usd numeric(18,6),
    estimated_usd numeric(18,6),
    pricing_version text,
    input_usd_per_million numeric(18,6),
    output_usd_per_million numeric(18,6),
    UNIQUE (application_id, idempotency_key),
    FOREIGN KEY (application_id, data_version) REFERENCES application_versions(id, data_version),
    CHECK ((status = 'RUNNING' AND completed_at IS NULL AND error_code IS NULL)
        OR (status = 'SUCCEEDED' AND completed_at IS NOT NULL AND error_code IS NULL)
        OR (status = 'FAILED' AND completed_at IS NOT NULL AND error_code IS NOT NULL)),
    CHECK ((revenue_rub IS NULL AND evidence IS NULL) OR (revenue_rub IS NOT NULL AND evidence IS NOT NULL))
);
CREATE UNIQUE INDEX ai_extractions_one_running ON ai_extractions(application_id) WHERE status = 'RUNNING';
