-- A never-published logical identity may be retried with fresh operation and blob IDs.
ALTER TABLE riddler_cas_operation DROP CONSTRAINT riddler_cas_operation_file_id_key;
CREATE UNIQUE INDEX riddler_cas_operation_live_file_idx
    ON riddler_cas_operation(file_id) WHERE state IN ('PENDING','PUBLISHED');
