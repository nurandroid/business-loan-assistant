-- TASK-024: forward-only per-send provider usage ledger. Existing ai_extractions rows, prices and
-- reservations are not touched; historical operations simply have no ledger rows.
-- A row is written (and committed) BEFORE each possible provider send, so a crash cannot erase the
-- fact that a send may have happened. Only safe identifiers, timing and token counts are stored:
-- never request/response text, source text, credentials or raw errors.
CREATE TABLE ai_provider_sends (
    operation_id uuid NOT NULL REFERENCES ai_extractions(operation_id),
    send_no integer NOT NULL CHECK (send_no BETWEEN 1 AND 2),
    -- STARTED: the request may have reached the provider; outcome/usage not established (stays UNKNOWN).
    -- RESPONDED: a response was received; NULL token counts mean usage was unavailable, never zero.
    outcome text NOT NULL CHECK (outcome IN ('STARTED', 'RESPONDED')),
    started_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    completed_at timestamptz,
    input_tokens bigint CHECK (input_tokens >= 0),
    output_tokens bigint CHECK (output_tokens >= 0),
    PRIMARY KEY (operation_id, send_no),
    CHECK ((outcome = 'STARTED' AND completed_at IS NULL AND input_tokens IS NULL AND output_tokens IS NULL)
        OR (outcome = 'RESPONDED' AND completed_at IS NOT NULL))
);

-- A late callback can neither add nor change a send of a terminal operation, and a recorded send
-- can never be deleted or rewritten once it has responded.
CREATE FUNCTION guard_provider_send() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Provider send records are immutable';
    END IF;
    IF TG_OP = 'UPDATE' AND (OLD.outcome <> 'STARTED'
            OR (NEW.operation_id, NEW.send_no, NEW.started_at) IS DISTINCT FROM (OLD.operation_id, OLD.send_no, OLD.started_at)) THEN
        RAISE EXCEPTION 'Provider send records are immutable';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM ai_extractions WHERE operation_id = NEW.operation_id AND status = 'RUNNING') THEN
        RAISE EXCEPTION 'Provider sends can only be recorded for a running operation';
    END IF;
    RETURN NEW;
END; $$;
CREATE TRIGGER guard_provider_send BEFORE INSERT OR UPDATE OR DELETE ON ai_provider_sends
    FOR EACH ROW EXECUTE FUNCTION guard_provider_send();
