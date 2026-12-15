CREATE TABLE riddler_metadata (
    file_id UUID PRIMARY KEY,
    blob_id UUID NOT NULL UNIQUE,
    state VARCHAR(20) NOT NULL CHECK (state IN ('UPLOAD_PENDING', 'PUBLISHED', 'CLEANUP_PENDING')),
    name TEXT NOT NULL,
    content_type TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    size_bytes BIGINT,
    checksum VARCHAR(64),
    CHECK ((size_bytes IS NULL AND checksum IS NULL) OR
           (size_bytes IS NOT NULL AND size_bytes >= 0 AND checksum IS NOT NULL AND checksum ~ '^[0-9a-f]{64}$')),
    CHECK (state <> 'PUBLISHED' OR size_bytes IS NOT NULL),
    CHECK (state <> 'UPLOAD_PENDING' OR size_bytes IS NULL)
);
CREATE INDEX riddler_metadata_published_idx ON riddler_metadata (created_at DESC, file_id)
    WHERE state = 'PUBLISHED';
CREATE INDEX riddler_metadata_state_idx ON riddler_metadata (state);
