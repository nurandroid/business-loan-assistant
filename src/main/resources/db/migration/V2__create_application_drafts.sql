CREATE TABLE application_drafts (
    id uuid PRIMARY KEY,
    business_name text NOT NULL,
    industry text NOT NULL,
    business_age_months integer NOT NULL CHECK (business_age_months >= 0),
    requested_amount numeric NOT NULL CHECK (
        requested_amount BETWEEN 300000 AND 5000000 AND requested_amount = trunc(requested_amount, 2)),
    term_months integer NOT NULL CHECK (term_months BETWEEN 6 AND 36),
    loan_purpose text NOT NULL,
    business_description text NOT NULL,
    data_version integer NOT NULL DEFAULT 1 CHECK (data_version = 1),
    lifecycle_status text NOT NULL DEFAULT 'DRAFT' CHECK (lifecycle_status = 'DRAFT'),
    ai_status text NOT NULL DEFAULT 'IDLE' CHECK (ai_status = 'IDLE'),
    ai_verdict text CHECK (ai_verdict IS NULL),
    currency text NOT NULL DEFAULT 'RUB' CHECK (currency = 'RUB'),
    created_at timestamptz NOT NULL
);

-- A reservation exists only within an uncommitted creation transaction.
-- The deferred FK disallows committing a key without its completed application.
CREATE TABLE application_creation_keys (
    idempotency_key uuid PRIMARY KEY,
    application_id uuid NOT NULL UNIQUE REFERENCES application_drafts(id) DEFERRABLE INITIALLY DEFERRED
);
