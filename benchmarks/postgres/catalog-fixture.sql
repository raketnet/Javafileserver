\set ON_ERROR_STOP on
-- Disposable catalog only. Deterministic UUIDs; one generation per operation.
-- Half the published receipts are historical (no live reference).
BEGIN;
INSERT INTO riddler_cas_blob(blob_id,tenant_id,state,size_bytes,checksum)
SELECT md5('blob-'||n)::uuid, '11111111-1111-4111-8111-111111111111',
       CASE WHEN n%2=0 THEN 'ACTIVE' ELSE 'CLEANED' END, 4096,
       md5('content-'||n)||md5('checksum-'||n)
FROM generate_series(1,:rows) n;
INSERT INTO riddler_cas_active(tenant_id,checksum,size_bytes,blob_id)
SELECT tenant_id,checksum,size_bytes,blob_id FROM riddler_cas_blob WHERE state='ACTIVE';
INSERT INTO riddler_cas_operation(operation_id,tenant_id,file_id,candidate_id,name,content_type,created_at,state,published_blob_id)
SELECT md5('op-'||n)::uuid,'11111111-1111-4111-8111-111111111111',
       md5('file-'||n)::uuid,md5('blob-'||n)::uuid,'fixture-'||n,'application/octet-stream',
       TIMESTAMPTZ '2026-01-01 00:00:00+00' + ((n-1)/20) * INTERVAL '1 second','PUBLISHED',md5('blob-'||n)::uuid
FROM generate_series(1,:rows) n;
INSERT INTO riddler_cas_reference(tenant_id,file_id,blob_id)
SELECT o.tenant_id,o.file_id,o.published_blob_id FROM riddler_cas_operation o
JOIN riddler_cas_active a ON a.blob_id=o.published_blob_id;
COMMIT;
VACUUM (ANALYZE) riddler_cas_blob;
VACUUM (ANALYZE) riddler_cas_operation;
VACUUM (ANALYZE) riddler_cas_active;
VACUUM (ANALYZE) riddler_cas_reference;
