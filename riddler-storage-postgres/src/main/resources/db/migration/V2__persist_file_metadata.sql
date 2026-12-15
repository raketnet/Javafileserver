ALTER TABLE files ADD COLUMN size_bytes BIGINT, ADD COLUMN checksum VARCHAR(64);
UPDATE files SET size_bytes = octet_length(data), checksum = encode(sha256(data), 'hex');
ALTER TABLE files ALTER COLUMN size_bytes SET NOT NULL, ALTER COLUMN checksum SET NOT NULL;
ALTER TABLE files ADD CONSTRAINT files_size_nonnegative CHECK (size_bytes >= 0), ADD CONSTRAINT files_checksum_format CHECK (checksum ~ '^[0-9a-f]{64}$');
