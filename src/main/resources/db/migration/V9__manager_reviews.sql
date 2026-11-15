-- Reviews are derived from successful immutable analyses, including pre-V9 rows.
CREATE INDEX manager_review_queue ON ai_extractions(completed_at,operation_id)
 WHERE purpose='CREDIT_ANALYSIS' AND status='SUCCEEDED';

CREATE TABLE manager_actions (
 action_id uuid PRIMARY KEY,
 action_order bigint GENERATED ALWAYS AS IDENTITY UNIQUE,
 application_id uuid NOT NULL REFERENCES application_drafts(id),
 analysis_operation_id uuid NOT NULL REFERENCES ai_extractions(operation_id),
 data_version integer NOT NULL CHECK(data_version>0),
 confirmation_id uuid NOT NULL,
 product_version text NOT NULL REFERENCES loan_product_versions(version),
 action text NOT NULL CHECK(action IN ('TAKE','CLOSE')),
 from_status text NOT NULL,
 to_status text NOT NULL,
 comment text CHECK(comment IS NULL OR char_length(comment) BETWEEN 1 AND 2000),
 actor text NOT NULL DEFAULT 'MANAGER_DEMO' CHECK(actor='MANAGER_DEMO'),
 created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 UNIQUE(analysis_operation_id,action),
 UNIQUE(application_id,analysis_operation_id,action_id),
 FOREIGN KEY(application_id,data_version,confirmation_id)
   REFERENCES fact_confirmations(application_id,data_version,confirmation_id),
 CHECK((action='TAKE' AND from_status='NEW' AND to_status='IN_PROGRESS') OR
       (action='CLOSE' AND from_status IN ('NEW','IN_PROGRESS') AND to_status='CLOSED' AND comment IS NOT NULL))
);

-- This table is the applicationId + MANAGER_ACTION + key namespace. Only completed
-- responses can exist; the deferred reverse constraint prevents orphan actions.
CREATE TABLE manager_action_results (
 application_id uuid NOT NULL,
 idempotency_key uuid NOT NULL,
 analysis_operation_id uuid NOT NULL,
 action_id uuid NOT NULL UNIQUE,
 response_status integer NOT NULL CHECK(response_status=201),
 response_location text NOT NULL,
 response_body text NOT NULL CHECK(jsonb_typeof(response_body::jsonb)='object'),
 PRIMARY KEY(application_id,idempotency_key),
 FOREIGN KEY(application_id,analysis_operation_id,action_id)
   REFERENCES manager_actions(application_id,analysis_operation_id,action_id)
);

CREATE FUNCTION guard_manager_action() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE current_version integer; prior_status text;
BEGIN
 SELECT data_version INTO current_version FROM application_drafts WHERE id=NEW.application_id FOR UPDATE;
 IF current_version IS DISTINCT FROM NEW.data_version OR NOT EXISTS(
   SELECT 1 FROM ai_extractions o WHERE o.operation_id=NEW.analysis_operation_id
   AND o.application_id=NEW.application_id AND o.data_version=NEW.data_version
   AND o.confirmation_id=NEW.confirmation_id AND o.product_version=NEW.product_version
   AND o.purpose='CREDIT_ANALYSIS' AND o.status='SUCCEEDED')
 THEN RAISE EXCEPTION 'Invalid manager analysis binding'; END IF;
 SELECT to_status INTO prior_status FROM manager_actions
   WHERE analysis_operation_id=NEW.analysis_operation_id ORDER BY action_order DESC LIMIT 1;
 IF NEW.from_status IS DISTINCT FROM coalesce(prior_status,'NEW')
 THEN RAISE EXCEPTION 'Invalid manager transition'; END IF;
 NEW.created_at=clock_timestamp();
 RETURN NEW;
END; $$;
CREATE TRIGGER guard_manager_action_insert BEFORE INSERT ON manager_actions
 FOR EACH ROW EXECUTE FUNCTION guard_manager_action();

CREATE FUNCTION guard_manager_result() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE a manager_actions; b jsonb;
BEGIN
 SELECT * INTO STRICT a FROM manager_actions WHERE action_id=NEW.action_id;
 b=NEW.response_body::jsonb;
 IF NEW.response_location <> '/api/manager/applications/'||a.application_id||'/reviews/'||a.analysis_operation_id||'/actions/'||a.action_id
 OR (b-'createdAt') IS DISTINCT FROM jsonb_build_object(
   'actionId',a.action_id,'applicationId',a.application_id,'analysisOperationId',a.analysis_operation_id,
   'dataVersion',a.data_version,'confirmationId',a.confirmation_id,'productVersion',a.product_version,
   'action',a.action,'fromStatus',a.from_status,'toStatus',a.to_status,'comment',a.comment,'actor',a.actor)
 OR NOT (b ? 'createdAt') OR (b->>'createdAt') IS NULL
 OR (b->>'createdAt')::timestamptz IS DISTINCT FROM a.created_at
 THEN RAISE EXCEPTION 'Invalid manager replay result'; END IF;
 RETURN NEW;
END; $$;
CREATE TRIGGER guard_manager_result_insert BEFORE INSERT ON manager_action_results
 FOR EACH ROW EXECUTE FUNCTION guard_manager_result();

CREATE FUNCTION require_manager_result() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM manager_action_results WHERE action_id=NEW.action_id)
 THEN RAISE EXCEPTION 'Manager action requires completed replay result'; END IF;
 RETURN NEW;
END; $$;
CREATE CONSTRAINT TRIGGER manager_action_completed AFTER INSERT ON manager_actions
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION require_manager_result();
CREATE TRIGGER immutable_manager_action BEFORE UPDATE OR DELETE ON manager_actions
 FOR EACH ROW EXECUTE FUNCTION reject_application_version_mutation();
CREATE TRIGGER immutable_manager_result BEFORE UPDATE OR DELETE ON manager_action_results
 FOR EACH ROW EXECUTE FUNCTION reject_application_version_mutation();
