ALTER TABLE import_operations
    ADD COLUMN IF NOT EXISTS step VARCHAR(16) CHECK (step IN ('STORE_FILE', 'IMPORT_WORKERS', 'DELETE_FILE')),
    ADD COLUMN IF NOT EXISTS source_format VARCHAR(4),
    ADD COLUMN IF NOT EXISTS failure_detail TEXT;

CREATE TABLE IF NOT EXISTS import_sources (
    operation_id BIGINT PRIMARY KEY REFERENCES import_operations(id) ON DELETE CASCADE,
    dispatch_pending BOOLEAN NOT NULL DEFAULT TRUE,
    content BYTEA NOT NULL
);
