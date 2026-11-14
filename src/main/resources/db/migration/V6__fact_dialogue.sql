ALTER TABLE fact_attempts DROP CONSTRAINT fact_attempts_state_check;
ALTER TABLE fact_attempts ADD CONSTRAINT fact_attempts_state_check
    CHECK (state IN ('COLLECTING','AWAITING_ANSWER','SUMMARY_READY','SUPERSEDED'));
ALTER TABLE fact_attempts ADD COLUMN facts jsonb;
ALTER TABLE fact_attempts ADD CONSTRAINT fact_attempts_app_attempt_unique UNIQUE(application_id,attempt_id);

ALTER TABLE ai_extractions DROP CONSTRAINT ai_extractions_purpose_check;
ALTER TABLE ai_extractions ADD CONSTRAINT ai_extractions_purpose_check
    CHECK (purpose IN ('MONTHLY_REVENUE_EXTRACTION','BUSINESS_FACTS_EXTRACTION','CLARIFICATION_QUESTION'));
ALTER TABLE ai_extractions ADD COLUMN attempt_id uuid;
ALTER TABLE ai_extractions ADD COLUMN expected_round integer;
ALTER TABLE ai_extractions ADD COLUMN fact_result jsonb;
ALTER TABLE ai_extractions ADD CONSTRAINT ai_extractions_fact_refs CHECK (
    (purpose = 'MONTHLY_REVENUE_EXTRACTION' AND attempt_id IS NULL AND expected_round IS NULL)
 OR (purpose = 'BUSINESS_FACTS_EXTRACTION' AND attempt_id IS NOT NULL AND expected_round IS NOT NULL AND expected_round = 0)
 OR (purpose = 'CLARIFICATION_QUESTION' AND attempt_id IS NOT NULL AND expected_round IS NOT NULL AND expected_round BETWEEN 1 AND 5));
ALTER TABLE ai_extractions ADD CONSTRAINT ai_extractions_fact_result_shape CHECK (
    attempt_id IS NULL OR (status='SUCCEEDED' AND fact_result IS NOT NULL)
    OR (status IN ('RUNNING','FAILED') AND fact_result IS NULL));
CREATE INDEX ai_extractions_attempt_history ON ai_extractions(application_id,attempt_id,created_at,operation_id)
    WHERE attempt_id IS NOT NULL;
CREATE UNIQUE INDEX ai_extractions_fact_key ON ai_extractions(application_id,attempt_id,idempotency_key)
    WHERE attempt_id IS NOT NULL;
ALTER TABLE ai_extractions DROP CONSTRAINT ai_extractions_application_id_idempotency_key_key;
CREATE UNIQUE INDEX ai_extractions_monthly_key ON ai_extractions(application_id,idempotency_key)
    WHERE purpose='MONTHLY_REVENUE_EXTRACTION';
ALTER TABLE ai_extractions ADD CONSTRAINT ai_extractions_attempt_fk
    FOREIGN KEY(application_id,attempt_id,data_version) REFERENCES fact_attempts(application_id,attempt_id,data_version);
ALTER TABLE ai_extractions ADD CONSTRAINT ai_extractions_fact_identity UNIQUE(application_id,attempt_id,operation_id);

CREATE TABLE fact_advance_results (
    operation_id uuid PRIMARY KEY REFERENCES ai_extractions(operation_id),
    response_status integer NOT NULL CHECK(response_status=201),
    response_location text NOT NULL,
    response_body text NOT NULL
);
CREATE TRIGGER immutable_fact_advance_result BEFORE UPDATE OR DELETE ON fact_advance_results
    FOR EACH ROW EXECUTE FUNCTION reject_application_version_mutation();

CREATE TABLE fact_answers (
    application_id uuid NOT NULL,
    attempt_id uuid NOT NULL,
    round integer NOT NULL CHECK (round BETWEEN 1 AND 5),
    question_id uuid NOT NULL,
    question text NOT NULL,
    operation_id uuid NOT NULL UNIQUE,
    original_answer text NOT NULL,
    normalized_answer text NOT NULL,
    idempotency_key uuid NOT NULL,
    request_fingerprint text NOT NULL,
    accepted_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY(application_id,attempt_id,round),
    UNIQUE(application_id,attempt_id,idempotency_key),
    FOREIGN KEY(application_id,attempt_id) REFERENCES fact_attempts(application_id,attempt_id)
);

CREATE TABLE fact_answer_results (
    application_id uuid NOT NULL,
    attempt_id uuid NOT NULL,
    idempotency_key uuid NOT NULL,
    response_status integer NOT NULL CHECK(response_status=201),
    response_location text NOT NULL,
    response_body text NOT NULL,
    PRIMARY KEY(application_id,attempt_id,idempotency_key),
    FOREIGN KEY(application_id,attempt_id,idempotency_key)
        REFERENCES fact_answers(application_id,attempt_id,idempotency_key)
);
CREATE TRIGGER immutable_fact_answer_result BEFORE UPDATE OR DELETE ON fact_answer_results
    FOR EACH ROW EXECUTE FUNCTION reject_application_version_mutation();

CREATE TABLE fact_questions (
    application_id uuid NOT NULL,
    attempt_id uuid NOT NULL,
    round integer NOT NULL CHECK(round BETWEEN 1 AND 5),
    question_id uuid NOT NULL UNIQUE,
    question text NOT NULL,
    operation_id uuid NOT NULL UNIQUE,
    published_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY(application_id,attempt_id,round),
    UNIQUE(application_id,attempt_id,round,question_id,operation_id),
    FOREIGN KEY(application_id,attempt_id) REFERENCES fact_attempts(application_id,attempt_id),
    FOREIGN KEY(application_id,attempt_id,operation_id) REFERENCES ai_extractions(application_id,attempt_id,operation_id)
);
ALTER TABLE fact_answers ADD CONSTRAINT fact_answers_question_fk
    FOREIGN KEY(application_id,attempt_id,round,question_id,operation_id)
    REFERENCES fact_questions(application_id,attempt_id,round,question_id,operation_id);

CREATE TABLE fact_advance_keys (
    application_id uuid NOT NULL,
    attempt_id uuid NOT NULL,
    idempotency_key uuid NOT NULL,
    request_fingerprint text NOT NULL,
    operation_id uuid NOT NULL UNIQUE,
    PRIMARY KEY(application_id,attempt_id,idempotency_key),
    FOREIGN KEY(application_id,attempt_id) REFERENCES fact_attempts(application_id,attempt_id),
    FOREIGN KEY(application_id,attempt_id,operation_id) REFERENCES ai_extractions(application_id,attempt_id,operation_id)
);

-- V5's guard allowed only supersession; this guard permits bounded progress while
-- keeping attempt identity/version/creation time immutable and forbidding rollback.
DROP TRIGGER guard_fact_attempt_history ON fact_attempts;
CREATE FUNCTION guard_fact_dialogue_attempt() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Fact attempt history cannot be deleted'; END IF;
  IF (NEW.attempt_id,NEW.application_id,NEW.data_version,NEW.created_at) IS DISTINCT FROM
     (OLD.attempt_id,OLD.application_id,OLD.data_version,OLD.created_at) THEN
    RAISE EXCEPTION 'Fact attempt identity is immutable';
  END IF;
  IF NEW.completed_rounds < OLD.completed_rounds OR NEW.processed_rounds < OLD.processed_rounds
     OR NEW.processed_rounds > NEW.completed_rounds OR NEW.completed_rounds > 5 THEN
    RAISE EXCEPTION 'Fact attempt counters cannot move backwards or exceed bounds';
  END IF;
  IF OLD.state='SUPERSEDED' AND NEW IS DISTINCT FROM OLD THEN RAISE EXCEPTION 'Superseded attempt is immutable'; END IF;
  IF OLD.state='SUMMARY_READY' AND NEW.state NOT IN ('SUMMARY_READY','SUPERSEDED') THEN
    RAISE EXCEPTION 'Invalid summary transition';
  END IF;
  IF OLD.state='AWAITING_ANSWER' AND NEW.state NOT IN ('AWAITING_ANSWER','COLLECTING','SUPERSEDED') THEN
    RAISE EXCEPTION 'Invalid answer transition';
  END IF;
  IF OLD.facts IS NOT NULL AND NEW.facts IS NULL THEN RAISE EXCEPTION 'Facts cannot be cleared'; END IF;
  IF NEW IS NOT DISTINCT FROM OLD THEN RETURN NEW; END IF;
  IF NEW.state='SUPERSEDED' AND NEW.completed_rounds=OLD.completed_rounds
      AND NEW.processed_rounds=OLD.processed_rounds AND NEW.facts IS NOT DISTINCT FROM OLD.facts THEN RETURN NEW; END IF;
  IF OLD.state='AWAITING_ANSWER' AND NEW.state='COLLECTING'
      AND NEW.completed_rounds=OLD.completed_rounds+1 AND NEW.processed_rounds=OLD.processed_rounds
      AND NEW.facts IS NOT DISTINCT FROM OLD.facts AND EXISTS(
        SELECT 1 FROM fact_answers a WHERE a.application_id=NEW.application_id AND a.attempt_id=NEW.attempt_id AND a.round=NEW.completed_rounds
      ) THEN RETURN NEW; END IF;
  IF OLD.state='COLLECTING' AND NEW.state IN ('AWAITING_ANSWER','SUMMARY_READY')
      AND NEW.completed_rounds=OLD.completed_rounds AND NEW.processed_rounds=NEW.completed_rounds
      AND NEW.facts IS NOT NULL AND EXISTS(
        SELECT 1 FROM ai_extractions o WHERE o.application_id=NEW.application_id AND o.attempt_id=NEW.attempt_id
          AND o.data_version=NEW.data_version AND o.expected_round=NEW.completed_rounds AND o.status='SUCCEEDED'
          AND o.fact_result->'facts'=NEW.facts
      ) AND (NEW.state<>'AWAITING_ANSWER' OR NEW.completed_rounds<5) THEN RETURN NEW; END IF;
  RAISE EXCEPTION 'Invalid fact dialogue transition';
END; $$;
CREATE TRIGGER guard_fact_attempt_history BEFORE UPDATE OR DELETE ON fact_attempts
  FOR EACH ROW EXECUTE FUNCTION guard_fact_dialogue_attempt();

CREATE FUNCTION guard_fact_answer_history() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Accepted answers are immutable'; END; $$;
CREATE TRIGGER immutable_fact_answer BEFORE UPDATE OR DELETE ON fact_answers
  FOR EACH ROW EXECUTE FUNCTION guard_fact_answer_history();
CREATE TRIGGER immutable_fact_question BEFORE UPDATE OR DELETE ON fact_questions
  FOR EACH ROW EXECUTE FUNCTION guard_fact_answer_history();
CREATE TRIGGER immutable_fact_advance_key BEFORE UPDATE OR DELETE ON fact_advance_keys
  FOR EACH ROW EXECUTE FUNCTION guard_fact_answer_history();
CREATE FUNCTION guard_fact_operation_history() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  -- Existing monthly persistence and its test-time expiry seam retain V4 behavior.
  IF OLD.purpose='MONTHLY_REVENUE_EXTRACTION' THEN
    IF TG_OP='DELETE' THEN RETURN OLD; END IF;
    RETURN NEW;
  END IF;
  IF TG_OP='DELETE' THEN RAISE EXCEPTION 'AI operation history cannot be deleted'; END IF;
  IF OLD.status <> 'RUNNING' OR NEW.status NOT IN ('SUCCEEDED','FAILED') THEN
    RAISE EXCEPTION 'AI operation result is immutable';
  END IF;
  IF (NEW.operation_id,NEW.application_id,NEW.data_version,NEW.purpose,NEW.attempt_id,NEW.expected_round,
      NEW.idempotency_key,NEW.mode,NEW.created_at,NEW.reserved_usd,NEW.pricing_version,
      NEW.input_usd_per_million,NEW.output_usd_per_million)
     IS DISTINCT FROM
     (OLD.operation_id,OLD.application_id,OLD.data_version,OLD.purpose,OLD.attempt_id,OLD.expected_round,
      OLD.idempotency_key,OLD.mode,OLD.created_at,OLD.reserved_usd,OLD.pricing_version,
      OLD.input_usd_per_million,OLD.output_usd_per_million) THEN
    RAISE EXCEPTION 'AI operation reservation is immutable';
  END IF;
  RETURN NEW;
END; $$;
CREATE TRIGGER guard_ai_operation_history BEFORE UPDATE OR DELETE ON ai_extractions
  FOR EACH ROW EXECUTE FUNCTION guard_fact_operation_history();
