CREATE TABLE loan_product_versions (
 version text PRIMARY KEY CHECK(version ~ '^[A-Za-z0-9._-]{1,64}$'),
 terms jsonb NOT NULL CHECK(jsonb_typeof(terms)='object')
);
CREATE TRIGGER immutable_loan_product BEFORE UPDATE OR DELETE ON loan_product_versions
 FOR EACH ROW EXECUTE FUNCTION reject_application_version_mutation();

ALTER TABLE fact_confirmations ADD UNIQUE(application_id,data_version,confirmation_id);
ALTER TABLE ai_extractions DROP CONSTRAINT ai_extractions_purpose_check;
ALTER TABLE ai_extractions ADD CHECK(purpose IN ('MONTHLY_REVENUE_EXTRACTION','BUSINESS_FACTS_EXTRACTION','CLARIFICATION_QUESTION','CREDIT_ANALYSIS'));
ALTER TABLE ai_extractions ADD COLUMN confirmation_id uuid;
ALTER TABLE ai_extractions ADD COLUMN product_version text REFERENCES loan_product_versions(version);
ALTER TABLE ai_extractions ADD COLUMN repayment_plan jsonb;
ALTER TABLE ai_extractions ADD COLUMN analysis_result jsonb;
ALTER TABLE ai_extractions ADD FOREIGN KEY(application_id,data_version,confirmation_id)
 REFERENCES fact_confirmations(application_id,data_version,confirmation_id);
ALTER TABLE ai_extractions DROP CONSTRAINT ai_extractions_fact_refs;
ALTER TABLE ai_extractions ADD CONSTRAINT ai_extractions_fact_refs CHECK (
 (purpose IN ('MONTHLY_REVENUE_EXTRACTION','CREDIT_ANALYSIS') AND attempt_id IS NULL AND expected_round IS NULL)
 OR (purpose='BUSINESS_FACTS_EXTRACTION' AND attempt_id IS NOT NULL AND expected_round IS NOT NULL AND expected_round=0)
 OR (purpose='CLARIFICATION_QUESTION' AND attempt_id IS NOT NULL AND expected_round IS NOT NULL AND expected_round BETWEEN 1 AND 5));
ALTER TABLE ai_extractions ADD CHECK (
 (purpose='CREDIT_ANALYSIS' AND confirmation_id IS NOT NULL AND product_version IS NOT NULL
  AND repayment_plan IS NOT NULL AND jsonb_typeof(repayment_plan)='object' AND fact_result IS NULL
  AND revenue_rub IS NULL AND evidence IS NULL
  AND ((status='SUCCEEDED' AND analysis_result IS NOT NULL AND jsonb_typeof(analysis_result)='object')
       OR (status IN ('RUNNING','FAILED') AND analysis_result IS NULL)))
 OR (purpose<>'CREDIT_ANALYSIS' AND confirmation_id IS NULL AND product_version IS NULL
     AND repayment_plan IS NULL AND analysis_result IS NULL));
CREATE UNIQUE INDEX ai_analysis_key ON ai_extractions(application_id,idempotency_key) WHERE purpose='CREDIT_ANALYSIS';
CREATE UNIQUE INDEX ai_analysis_success ON ai_extractions(confirmation_id,product_version) WHERE purpose='CREDIT_ANALYSIS' AND status='SUCCEEDED';
CREATE INDEX ai_analysis_history ON ai_extractions(application_id,created_at,operation_id) WHERE purpose='CREDIT_ANALYSIS';
CREATE TABLE analysis_http_results (
 operation_id uuid PRIMARY KEY REFERENCES ai_extractions(operation_id),
 response_status integer NOT NULL CHECK(response_status=201),
 response_location text NOT NULL,
 response_body text NOT NULL
);
CREATE TRIGGER immutable_analysis_http_result BEFORE UPDATE OR DELETE ON analysis_http_results
 FOR EACH ROW EXECUTE FUNCTION reject_application_version_mutation();
CREATE FUNCTION guard_analysis_binding() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF OLD.purpose='CREDIT_ANALYSIS' AND
   (NEW.confirmation_id,NEW.product_version,NEW.repayment_plan,NEW.model,NEW.instruction_version,NEW.schema_version) IS DISTINCT FROM
   (OLD.confirmation_id,OLD.product_version,OLD.repayment_plan,OLD.model,OLD.instruction_version,OLD.schema_version)
 THEN RAISE EXCEPTION 'Analysis binding and repayment plan are immutable'; END IF;
 RETURN NEW;
END; $$;
CREATE TRIGGER guard_analysis_reservation BEFORE UPDATE ON ai_extractions
 FOR EACH ROW EXECUTE FUNCTION guard_analysis_binding();
