ALTER TABLE fact_confirmations ADD COLUMN supersedes_confirmation_id uuid;
ALTER TABLE fact_confirmations DROP CONSTRAINT fact_confirmations_attempt_id_key;
-- PostgreSQL shortens generated multi-column names; identify the old key by columns.
DO $$ DECLARE old_key text;
BEGIN
 SELECT conname INTO STRICT old_key FROM pg_constraint
 WHERE conrelid='fact_confirmations'::regclass AND contype='u'
 AND conkey=ARRAY(SELECT attnum FROM pg_attribute WHERE attrelid='fact_confirmations'::regclass
   AND attname IN ('application_id','attempt_id','idempotency_key') ORDER BY attnum);
 EXECUTE format('ALTER TABLE fact_confirmations DROP CONSTRAINT %I',old_key);
END; $$;
ALTER TABLE fact_confirmations ADD UNIQUE(application_id,attempt_id,data_version,confirmation_id);
ALTER TABLE fact_confirmations ADD FOREIGN KEY(application_id,attempt_id,data_version,supersedes_confirmation_id)
 REFERENCES fact_confirmations(application_id,attempt_id,data_version,confirmation_id);
CREATE UNIQUE INDEX fact_confirmation_root ON fact_confirmations(attempt_id) WHERE supersedes_confirmation_id IS NULL;
CREATE UNIQUE INDEX fact_confirmation_successor ON fact_confirmations(supersedes_confirmation_id) WHERE supersedes_confirmation_id IS NOT NULL;
CREATE UNIQUE INDEX fact_initial_confirmation_key ON fact_confirmations(application_id,attempt_id,idempotency_key) WHERE supersedes_confirmation_id IS NULL;
CREATE UNIQUE INDEX fact_correction_key ON fact_confirmations(application_id,idempotency_key) WHERE supersedes_confirmation_id IS NOT NULL;

-- Lock the same aggregate as PUT, reservations and manager commands. Existing rows
-- are never rewritten; an existing, live parent makes cycles impossible by induction.
CREATE FUNCTION guard_fact_correction() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE d application_drafts; p fact_confirmations; b jsonb;
BEGIN
 SELECT * INTO STRICT d FROM application_drafts WHERE id=NEW.application_id FOR UPDATE;
 IF NEW.supersedes_confirmation_id IS NOT NULL THEN
   SELECT * INTO STRICT p FROM fact_confirmations WHERE confirmation_id=NEW.supersedes_confirmation_id;
   IF (p.application_id,p.attempt_id,p.data_version,p.operation_id,p.processed_rounds) IS DISTINCT FROM
      (NEW.application_id,NEW.attempt_id,NEW.data_version,NEW.operation_id,NEW.processed_rounds)
      OR p.confirmation_id=NEW.confirmation_id
      OR EXISTS(SELECT 1 FROM fact_confirmations WHERE supersedes_confirmation_id=p.confirmation_id)
      OR d.data_version<>NEW.data_version OR d.lifecycle_status<>'DRAFT'
   THEN RAISE EXCEPTION 'Invalid correction parent or live binding'; END IF;
   b=NEW.response_body::jsonb;
   IF b->>'supersedesConfirmationId' IS DISTINCT FROM p.confirmation_id::text
      OR (b-'confirmedAt') IS DISTINCT FROM jsonb_build_object(
        'confirmationId',NEW.confirmation_id,'applicationId',NEW.application_id,'attemptId',NEW.attempt_id,
        'dataVersion',NEW.data_version,'processedRounds',NEW.processed_rounds,'facts',NEW.facts,
        'supersedesConfirmationId',NEW.supersedes_confirmation_id)
      OR NOT(b ? 'confirmedAt') OR (b->>'confirmedAt') IS NULL OR (b->>'confirmedAt')::timestamptz IS DISTINCT FROM NEW.confirmed_at
      OR NEW.response_location<>'/api/applications/'||NEW.application_id||'/fact-attempts/'||NEW.attempt_id||'/confirmations/'||NEW.confirmation_id
      OR jsonb_array_length(NEW.changed_facts)=0
   THEN RAISE EXCEPTION 'Correction response must identify parent'; END IF;
 END IF;
 RETURN NEW;
END; $$;
CREATE TRIGGER guard_fact_correction_insert BEFORE INSERT ON fact_confirmations
 FOR EACH ROW EXECUTE FUNCTION guard_fact_correction();

CREATE OR REPLACE FUNCTION guard_manager_action() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE current_version integer; prior_status text;
BEGIN
 SELECT data_version INTO current_version FROM application_drafts WHERE id=NEW.application_id FOR UPDATE;
 IF current_version IS DISTINCT FROM NEW.data_version OR EXISTS(
   SELECT 1 FROM fact_confirmations WHERE supersedes_confirmation_id=NEW.confirmation_id) OR NOT EXISTS(
   SELECT 1 FROM ai_extractions o WHERE o.operation_id=NEW.analysis_operation_id
   AND o.application_id=NEW.application_id AND o.data_version=NEW.data_version
   AND o.confirmation_id=NEW.confirmation_id AND o.product_version=NEW.product_version
   AND o.purpose='CREDIT_ANALYSIS' AND o.status='SUCCEEDED')
 THEN RAISE EXCEPTION 'Invalid or superseded manager analysis binding'; END IF;
 SELECT to_status INTO prior_status FROM manager_actions
   WHERE analysis_operation_id=NEW.analysis_operation_id ORDER BY action_order DESC LIMIT 1;
 IF NEW.from_status IS DISTINCT FROM coalesce(prior_status,'NEW')
 THEN RAISE EXCEPTION 'Invalid manager transition'; END IF;
 NEW.created_at=clock_timestamp();
 RETURN NEW;
END; $$;

CREATE FUNCTION guard_active_analysis_confirmation() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE current_version integer;
BEGIN
 IF NEW.purpose='CREDIT_ANALYSIS' THEN
   SELECT data_version INTO STRICT current_version FROM application_drafts WHERE id=NEW.application_id FOR UPDATE;
   IF current_version<>NEW.data_version OR EXISTS(
     SELECT 1 FROM fact_confirmations WHERE supersedes_confirmation_id=NEW.confirmation_id)
   THEN RAISE EXCEPTION 'Cannot reserve analysis for historical or superseded confirmation'; END IF;
 END IF;
 RETURN NEW;
END; $$;
-- INSERT only: an already reserved ancestor must still finalize normally.
CREATE TRIGGER guard_active_analysis_insert BEFORE INSERT ON ai_extractions
 FOR EACH ROW EXECUTE FUNCTION guard_active_analysis_confirmation();

CREATE VIEW fact_confirmation_live AS
 WITH RECURSIVE chain AS (
   SELECT confirmation_id,confirmation_id AS root_confirmation_id,supersedes_confirmation_id FROM fact_confirmations WHERE supersedes_confirmation_id IS NULL
   UNION ALL SELECT c.confirmation_id,p.root_confirmation_id,c.supersedes_confirmation_id
     FROM fact_confirmations c JOIN chain p ON c.supersedes_confirmation_id=p.confirmation_id)
 SELECT n.confirmation_id,n.root_confirmation_id,n.supersedes_confirmation_id,
   s.confirmation_id AS immediate_successor_id,t.confirmation_id AS current_confirmation_id
 FROM chain n LEFT JOIN fact_confirmations s ON s.supersedes_confirmation_id=n.confirmation_id
 JOIN chain t ON t.root_confirmation_id=n.root_confirmation_id
 WHERE NOT EXISTS(SELECT 1 FROM fact_confirmations x WHERE x.supersedes_confirmation_id=t.confirmation_id);
