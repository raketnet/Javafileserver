CREATE INDEX riddler_cas_cleaned_generation_idx
    ON riddler_cas_blob (tenant_id, blob_id) WHERE state = 'CLEANED';
