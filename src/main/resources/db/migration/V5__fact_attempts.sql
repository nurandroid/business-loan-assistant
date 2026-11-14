CREATE TABLE fact_attempts (
    attempt_id uuid PRIMARY KEY,
    application_id uuid NOT NULL,
    data_version integer NOT NULL,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    state text NOT NULL DEFAULT 'COLLECTING' CHECK (state IN ('COLLECTING', 'SUPERSEDED')),
    completed_rounds integer NOT NULL DEFAULT 0,
    processed_rounds integer NOT NULL DEFAULT 0,
    CHECK (0 <= processed_rounds AND processed_rounds <= completed_rounds AND completed_rounds <= 5),
    UNIQUE (application_id, attempt_id, data_version),
    FOREIGN KEY (application_id, data_version) REFERENCES application_versions(id, data_version)
);
CREATE INDEX fact_attempts_history ON fact_attempts(application_id, created_at, attempt_id);

-- This table is the attempt-creation action namespace. No automatic expiry.
CREATE TABLE fact_attempt_creation_results (
    application_id uuid NOT NULL,
    idempotency_key uuid NOT NULL,
    data_version integer NOT NULL,
    attempt_id uuid NOT NULL UNIQUE,
    response_status integer NOT NULL CHECK (response_status = 201),
    response_location text NOT NULL,
    response_body text NOT NULL,
    PRIMARY KEY (application_id, idempotency_key),
    FOREIGN KEY (application_id, attempt_id, data_version) REFERENCES fact_attempts(application_id, attempt_id, data_version)
        DEFERRABLE INITIALLY DEFERRED,
    FOREIGN KEY (application_id, data_version) REFERENCES application_versions(id, data_version)
);

CREATE FUNCTION guard_fact_attempt_history() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Fact attempt history cannot be deleted';
    END IF;
    IF (NEW.attempt_id, NEW.application_id, NEW.data_version, NEW.created_at,
        NEW.completed_rounds, NEW.processed_rounds) IS DISTINCT FROM
       (OLD.attempt_id, OLD.application_id, OLD.data_version, OLD.created_at,
        OLD.completed_rounds, OLD.processed_rounds)
       OR NOT (OLD.state = 'COLLECTING' AND NEW.state = 'SUPERSEDED') THEN
        RAISE EXCEPTION 'Invalid fact attempt transition';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER guard_fact_attempt_history BEFORE UPDATE OR DELETE ON fact_attempts
    FOR EACH ROW EXECUTE FUNCTION guard_fact_attempt_history();
CREATE TRIGGER immutable_fact_attempt_creation_result BEFORE UPDATE OR DELETE ON fact_attempt_creation_results
    FOR EACH ROW EXECUTE FUNCTION reject_application_version_mutation();
