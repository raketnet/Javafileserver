# HTTP API

Default base URL: `http://127.0.0.1:7070`.

JWT mode is the default and requires secured CAS or CAS-S3 configuration.
Development mode is explicitly unsecured; never expose it to untrusted clients.

| Method | Path | JWT permission |
| --- | --- | --- |
| GET | /health/live | Public liveness |
| GET | /health/ready | Development only |
| GET | /swagger | Development only |
| GET | /openapi.yaml | Development only |
| POST | /api/v1/files | files:write |
| GET | /api/v1/files?limit=20&offset=0 | files:read |
| GET | /api/v1/files/{id}/metadata | files:read |
| GET | /api/v1/files/{id} | files:read |
| DELETE | /api/v1/files/{id} | files:delete |
| GET | /api/v1/files/{id}/processing?limit=16&offset=0 | files:read (secured CAS only) |

Upload multipart field `file` returns 201, Location and JSON FileRecord
(id, name, contentType, size, checksum, createdAt). Download is served as
an attachment with nosniff. Successful deletion returns 204.
See [security deployment](security-deployment.md), [token profile](jwt-access-token-profile.md)
and [README](../README.md) for configuration and error handling.
