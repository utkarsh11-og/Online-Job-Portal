# JobSphere Troubleshooting Guide

---

## 1. Startup Errors

### `Web server failed to start. Port 8080 was already in use.`
- **Cause:** Another host process (such as `steamwebhelper.exe` or a previous Java instance) is listening on port `8080`.
- **Fix:** Identify the process (`Get-NetTCPConnection -LocalPort 8080`) or start JobSphere on an alternate port (e.g., `8081`, which is pre-approved in `websocket.allowed-origins`):
  ```powershell
  mvn spring-boot:run '-Dspring-boot.run.arguments=--server.port=8081'
  ```

### `JWT_SECRET` startup failure in `prod` or `mysql` profile
- **Cause:** `JwtUtils.validateJwtConfiguration` rejects missing, blank, invalid Base64, or `< 32`-byte secrets.
- **Fix:** Generate and export a 32+-byte Base64 secret before starting:
  ```powershell
  $bytes = New-Object byte[] 32
  [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
  $env:JWT_SECRET = [Convert]::ToBase64String($bytes)
  ```

### `websocket.allowed-origins must not be null or blank` / wildcard rejection
- **Cause:** `WebSocketConfig` rejects empty origins or `*` wildcards at startup.
- **Fix:** Set `WS_ALLOWED_ORIGINS` to a comma-separated list of explicit origins (e.g., `http://localhost:8080,http://127.0.0.1:8080`).

---

## 2. Database Connection & Flyway Issues

### `Non-H2 database detected without 'prod' or 'mysql' Spring profile active`
- **Cause:** `DATABASE_URL` or `PGHOST` is set while running the default dev profile (`ddl-auto=update`, Flyway disabled).
- **Fix:** Unset external DB env vars for local H2 testing, or activate `-Dspring-boot.run.profiles=prod` (PostgreSQL) / `mysql` (MySQL).

### Flyway legacy baseline verification errors (`PostgreSqlBaselineSchemaVerifier` / `ApplicationUniqueConstraintMigrationHelper`)
- **Cause:** Attempting to baseline a partial schema (`< 6` core tables), conflicting schema name, or existing duplicate `(job_listing_id, job_seeker_id)` rows in `applications`.
- **Fix:** Deduplicate `applications` rows and ensure all core tables exist in the expected schema (`public` for PostgreSQL; configured catalog/schema for MySQL) before starting with Flyway enabled.

---

## 3. PowerShell `mvn spring-boot:run` Argument Splitting

### `Unknown lifecycle phase ".run.arguments=..."`
- **Cause:** Windows PowerShell 5.1 splits unquoted `-Dspring-boot.run.arguments=...` at the dot.
- **Fix:** Wrap the `-D` argument in single quotes:
  ```powershell
  mvn spring-boot:run '-Dspring-boot.run.arguments=--server.port=8081 --file.upload-dir=target/test-uploads'
  ```

---

## 4. File Upload Problems

### `400 Bad Request` when uploading `.pdf` / `.docx`
- **Causes:**
  - File extension is not `.pdf`, `.doc`, or `.docx`.
  - Content magic bytes do not match the extension (e.g., plain text renamed to `.pdf`).
  - `.docx` archive exceeds `1000` ZIP entries.
- **Fix:** Upload a genuine PDF, DOC, or DOCX file under 10 MB.

### `413 Payload Too Large`
- **Cause:** File exceeds `10MB` (`spring.servlet.multipart.max-file-size=10MB`).

### Test uploads cluttering the workspace
- **Fix:** Override upload storage when launching locally: `--file.upload-dir=target/test-uploads`.

---

## 5. Frontend & WebSocket Troubleshooting

### Registration blocked with `403` (`Public registration is currently disabled`)
- **Cause:** `ALLOW_REGISTRATION` system setting was set to `false` by an admin.
- **Fix:** Sign in as `admin@jobportal.com`, open **System Settings**, set `ALLOW_REGISTRATION` to `true`, and save.

### WebSocket `/ws/activity` fails to connect (`403` or `1008`)
- **Causes:**
  - Browser origin (`http://localhost:<port>`) is not listed in `websocket.allowed-origins`.
  - User is not `ROLE_ADMIN`.
  - Ticket expired (> 30s) or was already consumed.
- **Fix:** Ensure the browser origin matches `WS_ALLOWED_ORIGINS` and sign in as an `ADMIN`. `ws-activity.js` automatically falls back to polling or reconnects with a fresh ticket on transient closes.

### Browser `file://` origin vs HTTP server
- **Cause:** Opening `index.html` directly from disk (`file://`) falls back to `http://localhost:8080/api`.
- **Fix:** Always access the portal via the running Spring Boot server (`http://localhost:8080/` or `http://localhost:8081/`) so same-origin `/api` and `/ws/activity` work seamlessly.
