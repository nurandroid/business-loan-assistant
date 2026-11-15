ALTER TABLE fact_attempts DROP CONSTRAINT fact_attempts_state_check;
ALTER TABLE fact_attempts ADD CONSTRAINT fact_attempts_state_check
 CHECK(state IN ('COLLECTING','AWAITING_ANSWER','SUMMARY_READY','CONFIRMED','SUPERSEDED'));

CREATE TABLE fact_confirmations (
 confirmation_id uuid PRIMARY KEY,
 application_id uuid NOT NULL,
 attempt_id uuid NOT NULL UNIQUE,
 data_version integer NOT NULL,
 processed_rounds integer NOT NULL CHECK(processed_rounds BETWEEN 0 AND 5),
 operation_id uuid NOT NULL,
 confirmed_at timestamptz NOT NULL,
 actor text NOT NULL CHECK(actor='ENTREPRENEUR_DEMO'),
 changed_facts jsonb NOT NULL CHECK(jsonb_typeof(changed_facts)='array'),
 normalized_request text NOT NULL,
 facts jsonb NOT NULL CHECK(jsonb_typeof(facts)='object'),
 idempotency_key uuid NOT NULL,
 response_status integer NOT NULL DEFAULT 201 CHECK(response_status=201),
 response_location text NOT NULL,
 response_body text NOT NULL,
 UNIQUE(application_id,attempt_id,idempotency_key),
 FOREIGN KEY(application_id,attempt_id,data_version) REFERENCES fact_attempts(application_id,attempt_id,data_version),
 FOREIGN KEY(application_id,attempt_id,operation_id) REFERENCES ai_extractions(application_id,attempt_id,operation_id)
);
CREATE TRIGGER immutable_fact_confirmation BEFORE UPDATE OR DELETE ON fact_confirmations
 FOR EACH ROW EXECUTE FUNCTION reject_application_version_mutation();

-- Retain the entire V6 transition guard for all pre-confirmation transitions.
ALTER FUNCTION guard_fact_dialogue_attempt() RENAME TO guard_fact_dialogue_attempt_v6;
DROP TRIGGER guard_fact_attempt_history ON fact_attempts;
CREATE FUNCTION guard_fact_confirmation_attempt() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Fact attempt history cannot be deleted'; END IF;
 IF OLD.state='CONFIRMED' THEN
   IF NEW IS DISTINCT FROM OLD THEN RAISE EXCEPTION 'Confirmed attempt is immutable'; END IF;
   RETURN NEW;
 END IF;
 IF NEW.state='CONFIRMED' THEN
   IF OLD.state<>'SUMMARY_READY' OR OLD.processed_rounds<>OLD.completed_rounds OR OLD.facts IS NULL
      OR (to_jsonb(NEW)-'state') IS DISTINCT FROM (to_jsonb(OLD)-'state')
      OR NOT EXISTS(SELECT 1 FROM fact_confirmations c JOIN ai_extractions o ON o.operation_id=c.operation_id
         WHERE c.application_id=NEW.application_id AND c.attempt_id=NEW.attempt_id AND c.data_version=NEW.data_version
         AND c.processed_rounds=NEW.processed_rounds AND o.status='SUCCEEDED'
         AND o.data_version=NEW.data_version AND o.expected_round=NEW.processed_rounds AND o.fact_result->'facts'=NEW.facts)
   THEN RAISE EXCEPTION 'Invalid confirmation transition'; END IF;
   RETURN NEW;
 END IF;
 RETURN NEW;
END; $$;
CREATE TRIGGER guard_fact_attempt_v6_update BEFORE UPDATE ON fact_attempts
 FOR EACH ROW WHEN (OLD.state<>'CONFIRMED' AND NEW.state<>'CONFIRMED') EXECUTE FUNCTION guard_fact_dialogue_attempt_v6();
CREATE TRIGGER guard_fact_attempt_v7 BEFORE UPDATE OR DELETE ON fact_attempts
 FOR EACH ROW EXECUTE FUNCTION guard_fact_confirmation_attempt();

CREATE FUNCTION check_fact_confirmation_pair() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM fact_attempts a WHERE a.application_id=NEW.application_id AND a.attempt_id=NEW.attempt_id
    AND a.data_version=NEW.data_version AND a.processed_rounds=NEW.processed_rounds AND a.state='CONFIRMED')
 THEN RAISE EXCEPTION 'Confirmation requires committed confirmed attempt'; END IF;
 RETURN NEW;
END; $$;
CREATE CONSTRAINT TRIGGER fact_confirmation_pair AFTER INSERT ON fact_confirmations
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_fact_confirmation_pair();
