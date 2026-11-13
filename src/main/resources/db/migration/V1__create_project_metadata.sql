CREATE TABLE project_metadata (
    metadata_key VARCHAR(100) PRIMARY KEY,
    metadata_value VARCHAR(255) NOT NULL
);
INSERT INTO project_metadata (metadata_key, metadata_value)
VALUES ('project_name', 'business-loan-assistant');
