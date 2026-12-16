-- Processing state is separate from physical blobs and scoped to logical files.
-- A live reference FK cascades deletion of jobs and results, preventing late
-- completion from resurrecting a deleted file. CAS receipts reserve file IDs.
ALTER TABLE riddler_cas_reference ADD CONSTRAINT riddler_cas_reference_tenant_file_unique
    UNIQUE (tenant_id, file_id);

CREATE TABLE riddler_processing_job (
    tenant_id UUID NOT NULL,
    file_id UUID NOT NULL,
    processor_id TEXT NOT NULL CHECK (processor_id ~ '^[a-z][a-z0-9-]{0,63}$'),
    revision TEXT NOT NULL CHECK (revision ~ '^[A-Za-z0-9._-]{1,128}$'),
    status TEXT NOT NULL CHECK (status IN ('PENDING','RUNNING','RETRY','COMPLETED','FAILED','CANCELLED')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    next_attempt_at TIMESTAMPTZ,
    attempt_id UUID,
    lease_until TIMESTAMPTZ,
    engine_version TEXT,
    observed_at TIMESTAMPTZ,
    verdict TEXT CHECK (verdict IN ('NOT_APPLICABLE','CLEAN','INFECTED','INCONCLUSIVE')),
    attributes JSONB,
    PRIMARY KEY (tenant_id, file_id, processor_id, revision),
    FOREIGN KEY (tenant_id, file_id) REFERENCES riddler_cas_reference(tenant_id,file_id) ON DELETE CASCADE,
    CHECK (updated_at >= created_at),
    CHECK ((status = 'RUNNING' AND attempt_id IS NOT NULL AND lease_until IS NOT NULL
           AND lease_until > updated_at AND attempts > 0)
        OR (status <> 'RUNNING' AND attempt_id IS NULL AND lease_until IS NULL)),
    CHECK ((status IN ('PENDING','RETRY') AND next_attempt_at IS NOT NULL AND next_attempt_at >= created_at)
        OR (status NOT IN ('PENDING','RETRY') AND next_attempt_at IS NULL)),
    CHECK (status <> 'PENDING' OR attempts = 0),
    CHECK (status NOT IN ('RETRY','COMPLETED','FAILED') OR attempts > 0),
    CHECK ((status = 'COMPLETED' AND engine_version IS NOT NULL AND length(engine_version) BETWEEN 1 AND 256
           AND observed_at IS NOT NULL AND verdict IS NOT NULL AND attributes IS NOT NULL
           AND jsonb_typeof(attributes) = 'object' AND octet_length(attributes::text) <= 131072)
        OR (status <> 'COMPLETED' AND engine_version IS NULL AND observed_at IS NULL
           AND verdict IS NULL AND attributes IS NULL))
);
CREATE INDEX riddler_processing_due_idx
    ON riddler_processing_job(tenant_id,processor_id,revision,next_attempt_at,file_id)
    WHERE status IN ('PENDING','RETRY');
CREATE INDEX riddler_processing_lease_idx
    ON riddler_processing_job(tenant_id,processor_id,revision,lease_until,file_id)
    WHERE status = 'RUNNING';
