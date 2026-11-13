ALTER TABLE application_drafts DROP CONSTRAINT application_drafts_data_version_check;
ALTER TABLE application_drafts ADD CHECK (data_version >= 1);

CREATE TABLE application_versions (LIKE application_drafts INCLUDING DEFAULTS INCLUDING CONSTRAINTS);
ALTER TABLE application_versions ADD PRIMARY KEY (id, data_version);
ALTER TABLE application_versions ADD FOREIGN KEY (id) REFERENCES application_drafts(id);
INSERT INTO application_versions SELECT * FROM application_drafts;
ALTER TABLE application_drafts ADD FOREIGN KEY (id, data_version)
    REFERENCES application_versions(id, data_version) DEFERRABLE INITIALLY DEFERRED;

ALTER TABLE application_creation_keys ADD COLUMN result_version integer NOT NULL DEFAULT 1 CHECK (result_version = 1);
ALTER TABLE application_creation_keys ADD FOREIGN KEY (application_id, result_version)
    REFERENCES application_versions(id, data_version) DEFERRABLE INITIALLY DEFERRED;

CREATE TABLE application_edit_keys (
    application_id uuid NOT NULL,
    idempotency_key uuid NOT NULL,
    expected_version integer NOT NULL CHECK (expected_version >= 1),
    result_version integer NOT NULL CHECK (result_version >= 1),
    PRIMARY KEY (application_id, idempotency_key),
    FOREIGN KEY (application_id, result_version) REFERENCES application_versions(id, data_version)
        DEFERRABLE INITIALLY DEFERRED
);

-- Snapshots are append-only, even if a future repository accidentally tries to mutate one.
CREATE FUNCTION reject_application_version_mutation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Application versions are immutable';
END;
$$;
CREATE TRIGGER immutable_application_version BEFORE UPDATE OR DELETE ON application_versions
    FOR EACH ROW EXECUTE FUNCTION reject_application_version_mutation();
