DROP TABLE import_sources;
ALTER TABLE import_operations
    DROP COLUMN step,
    DROP COLUMN source_format,
    DROP COLUMN failure_detail;
