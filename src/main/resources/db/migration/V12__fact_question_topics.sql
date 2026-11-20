-- Additive: each published question records the backend-chosen canonical topic.
-- Pre-existing rows receive LEGACY_UNCLASSIFIED through the column default of the
-- ADD COLUMN (no UPDATE, so the append-only trigger and history stay untouched);
-- the default is then dropped so every new row must name its topic explicitly.
ALTER TABLE fact_questions ADD COLUMN topic text NOT NULL DEFAULT 'LEGACY_UNCLASSIFIED';
ALTER TABLE fact_questions ALTER COLUMN topic DROP DEFAULT;
ALTER TABLE fact_questions ADD CONSTRAINT fact_questions_topic_check CHECK (topic IN
    ('MONTHLY_REVENUE','OPERATING_EXPENSES','EXISTING_OBLIGATION_PAYMENTS','REPAYMENT_SOURCE','LEGACY_UNCLASSIFIED'));
-- A canonical topic is asked at most once per attempt; legacy rows are not guessed or deduplicated.
CREATE UNIQUE INDEX fact_questions_topic_once ON fact_questions(application_id,attempt_id,topic)
    WHERE topic<>'LEGACY_UNCLASSIFIED';
