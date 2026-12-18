\set ON_ERROR_STOP on
-- Match repository projections, joins, predicates and ordering.
\echo === metadata lookup ===
EXPLAIN (ANALYZE, BUFFERS, SETTINGS, FORMAT JSON)
SELECT o.*,b.blob_id,b.size_bytes,b.checksum
FROM riddler_cas_operation o JOIN riddler_cas_blob b
ON b.tenant_id=o.tenant_id AND b.blob_id=o.published_blob_id
JOIN riddler_cas_reference r ON r.tenant_id=o.tenant_id AND r.file_id=o.file_id AND r.blob_id=b.blob_id
WHERE o.state='PUBLISHED' AND o.tenant_id='11111111-1111-4111-8111-111111111111'
AND o.file_id=md5('file-2')::uuid;
\echo === first list page ===
EXPLAIN (ANALYZE, BUFFERS, SETTINGS, FORMAT JSON)
SELECT o.*,b.blob_id,b.size_bytes,b.checksum
FROM riddler_cas_operation o JOIN riddler_cas_blob b
ON b.tenant_id=o.tenant_id AND b.blob_id=o.published_blob_id
JOIN riddler_cas_reference r ON r.tenant_id=o.tenant_id AND r.file_id=o.file_id AND r.blob_id=b.blob_id
WHERE o.state='PUBLISHED' AND o.tenant_id='11111111-1111-4111-8111-111111111111'
ORDER BY o.created_at DESC,o.file_id LIMIT 20 OFFSET 0;
\echo === deep list page ===
EXPLAIN (ANALYZE, BUFFERS, SETTINGS, FORMAT JSON)
SELECT o.*,b.blob_id,b.size_bytes,b.checksum
FROM riddler_cas_operation o JOIN riddler_cas_blob b
ON b.tenant_id=o.tenant_id AND b.blob_id=o.published_blob_id
JOIN riddler_cas_reference r ON r.tenant_id=o.tenant_id AND r.file_id=o.file_id AND r.blob_id=b.blob_id
WHERE o.state='PUBLISHED' AND o.tenant_id='11111111-1111-4111-8111-111111111111'
ORDER BY o.created_at DESC,o.file_id LIMIT 20 OFFSET :deep_offset;
-- Obtain the preceding page's last key outside measured plans.
SELECT o.created_at AS cursor_time,o.file_id AS cursor_id
FROM riddler_cas_operation o JOIN riddler_cas_reference r
ON r.tenant_id=o.tenant_id AND r.file_id=o.file_id
WHERE o.state='PUBLISHED' AND o.tenant_id='11111111-1111-4111-8111-111111111111'
ORDER BY o.created_at DESC,o.file_id LIMIT 1 OFFSET (:deep_offset - 1) \gset
-- Compare exact ordered page identities, not merely row counts.
WITH offset_page AS (SELECT o.file_id,o.created_at
FROM riddler_cas_operation o JOIN riddler_cas_blob b
ON b.tenant_id=o.tenant_id AND b.blob_id=o.published_blob_id
JOIN riddler_cas_reference r ON r.tenant_id=o.tenant_id AND r.file_id=o.file_id AND r.blob_id=b.blob_id
WHERE o.state='PUBLISHED' AND o.tenant_id='11111111-1111-4111-8111-111111111111'
ORDER BY o.created_at DESC,o.file_id LIMIT 20 OFFSET :deep_offset),
cursor_page AS (SELECT o.file_id,o.created_at
FROM riddler_cas_operation o JOIN riddler_cas_blob b
ON b.tenant_id=o.tenant_id AND b.blob_id=o.published_blob_id
JOIN riddler_cas_reference r ON r.tenant_id=o.tenant_id AND r.file_id=o.file_id AND r.blob_id=b.blob_id
WHERE o.state='PUBLISHED' AND o.tenant_id='11111111-1111-4111-8111-111111111111'
AND (o.created_at < :'cursor_time'::timestamptz
     OR (o.created_at = :'cursor_time'::timestamptz AND o.file_id > :'cursor_id'::uuid))
ORDER BY o.created_at DESC,o.file_id LIMIT 20),
seek_page AS (SELECT o.file_id,o.created_at
FROM riddler_cas_operation o JOIN riddler_cas_blob b
ON b.tenant_id=o.tenant_id AND b.blob_id=o.published_blob_id
JOIN riddler_cas_reference r ON r.tenant_id=o.tenant_id AND r.file_id=o.file_id AND r.blob_id=b.blob_id
WHERE o.state='PUBLISHED' AND o.tenant_id='11111111-1111-4111-8111-111111111111'
AND o.created_at <= :'cursor_time'::timestamptz
AND (o.created_at < :'cursor_time'::timestamptz OR o.file_id > :'cursor_id'::uuid)
ORDER BY o.created_at DESC,o.file_id LIMIT 20)
SELECT (SELECT array_agg(file_id ORDER BY created_at DESC,file_id) FROM offset_page)
 = (SELECT array_agg(file_id ORDER BY created_at DESC,file_id) FROM cursor_page)
 AND (SELECT array_agg(file_id ORDER BY created_at DESC,file_id) FROM offset_page)
 = (SELECT array_agg(file_id ORDER BY created_at DESC,file_id) FROM seek_page) AS same_page
\gset
\if :same_page
\else
  \echo Cursor page mismatch
  SELECT 1/0;
\endif
\echo === cursor list page ===
EXPLAIN (ANALYZE, BUFFERS, SETTINGS, FORMAT JSON)
SELECT o.*,b.blob_id,b.size_bytes,b.checksum
FROM riddler_cas_operation o JOIN riddler_cas_blob b
ON b.tenant_id=o.tenant_id AND b.blob_id=o.published_blob_id
JOIN riddler_cas_reference r ON r.tenant_id=o.tenant_id AND r.file_id=o.file_id AND r.blob_id=b.blob_id
WHERE o.state='PUBLISHED' AND o.tenant_id='11111111-1111-4111-8111-111111111111'
AND (o.created_at < :'cursor_time'::timestamptz
     OR (o.created_at = :'cursor_time'::timestamptz AND o.file_id > :'cursor_id'::uuid))
ORDER BY o.created_at DESC,o.file_id LIMIT 20;
\echo === bounded cursor list page ===
EXPLAIN (ANALYZE, BUFFERS, SETTINGS, FORMAT JSON)
SELECT o.*,b.blob_id,b.size_bytes,b.checksum
FROM riddler_cas_operation o JOIN riddler_cas_blob b
ON b.tenant_id=o.tenant_id AND b.blob_id=o.published_blob_id
JOIN riddler_cas_reference r ON r.tenant_id=o.tenant_id AND r.file_id=o.file_id AND r.blob_id=b.blob_id
WHERE o.state='PUBLISHED' AND o.tenant_id='11111111-1111-4111-8111-111111111111'
AND o.created_at <= :'cursor_time'::timestamptz
AND (o.created_at < :'cursor_time'::timestamptz OR o.file_id > :'cursor_id'::uuid)
ORDER BY o.created_at DESC,o.file_id LIMIT 20;
\echo === active content lookup ===
EXPLAIN (ANALYZE, BUFFERS, SETTINGS, FORMAT JSON)
SELECT * FROM riddler_cas_active
WHERE tenant_id='11111111-1111-4111-8111-111111111111'
AND checksum=md5('content-2')||md5('checksum-2') AND size_bytes=4096;
\echo === cleaned generation page ===
EXPLAIN (ANALYZE, BUFFERS, SETTINGS, FORMAT JSON)
SELECT blob_id FROM riddler_cas_blob WHERE tenant_id='11111111-1111-4111-8111-111111111111'
AND state='CLEANED' ORDER BY blob_id LIMIT 100;
\echo === relation sizes ===
SELECT relname,pg_relation_size(relid),pg_indexes_size(relid),n_live_tup
FROM pg_stat_user_tables WHERE relname LIKE 'riddler_cas_%' ORDER BY relname;
