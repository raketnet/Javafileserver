-- Separate phase 4 catalog; phase 3 tables and providers are unchanged.
CREATE TABLE riddler_cas_blob (
    blob_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    state TEXT NOT NULL CHECK (state IN ('CANDIDATE','ACTIVE','RETIRED','CLEANED')),
    size_bytes BIGINT,
    checksum TEXT,
    CHECK ((size_bytes IS NULL AND checksum IS NULL AND state <> 'ACTIVE')
        OR (size_bytes IS NOT NULL AND size_bytes >= 0 AND checksum IS NOT NULL
            AND checksum ~ '^[0-9a-f]{64}$')),
    UNIQUE (tenant_id, blob_id),
    UNIQUE (tenant_id, blob_id, state, checksum, size_bytes)
);

-- A generation must be ACTIVE to appear in the content-address index.
CREATE TABLE riddler_cas_active (
    tenant_id UUID NOT NULL,
    checksum TEXT NOT NULL,
    size_bytes BIGINT NOT NULL,
    blob_id UUID NOT NULL UNIQUE,
    state TEXT NOT NULL DEFAULT 'ACTIVE' CHECK (state = 'ACTIVE'),
    PRIMARY KEY (tenant_id, checksum, size_bytes),
    UNIQUE (tenant_id, blob_id),
    FOREIGN KEY (tenant_id, blob_id, state, checksum, size_bytes)
        REFERENCES riddler_cas_blob (tenant_id, blob_id, state, checksum, size_bytes)
);

-- Permanent identity reservations and publication receipts.
CREATE TABLE riddler_cas_operation (
    operation_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    file_id UUID NOT NULL UNIQUE,
    candidate_id UUID NOT NULL UNIQUE,
    name TEXT NOT NULL CHECK (length(name) > 0),
    content_type TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    state TEXT NOT NULL CHECK (state IN ('PENDING','PUBLISHED','ABANDONED')),
    published_blob_id UUID,
    CHECK ((state = 'PUBLISHED') = (published_blob_id IS NOT NULL)),
    FOREIGN KEY (tenant_id, candidate_id) REFERENCES riddler_cas_blob (tenant_id, blob_id),
    FOREIGN KEY (tenant_id, published_blob_id) REFERENCES riddler_cas_blob (tenant_id, blob_id),
    UNIQUE (tenant_id, file_id, published_blob_id)
);

-- Authoritative live references. A receipt survives removal of this row.
CREATE TABLE riddler_cas_reference (
    tenant_id UUID NOT NULL,
    file_id UUID PRIMARY KEY,
    blob_id UUID NOT NULL,
    FOREIGN KEY (tenant_id, file_id, blob_id)
        REFERENCES riddler_cas_operation (tenant_id, file_id, published_blob_id),
    FOREIGN KEY (tenant_id, blob_id)
        REFERENCES riddler_cas_active (tenant_id, blob_id)
);
CREATE INDEX riddler_cas_reference_blob_idx ON riddler_cas_reference (tenant_id, blob_id);
CREATE INDEX riddler_cas_operation_pending_idx ON riddler_cas_operation (tenant_id, operation_id)
    WHERE state = 'PENDING';
CREATE INDEX riddler_cas_operation_list_idx ON riddler_cas_operation (tenant_id, created_at DESC, file_id)
    WHERE state = 'PUBLISHED';

-- RETIRED is the durable cleanup obligation. CLEANED retains identity tombstones.
CREATE INDEX riddler_cas_cleanup_idx ON riddler_cas_blob (tenant_id, blob_id)
    WHERE state = 'RETIRED';
