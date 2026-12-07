# JobSphere Security Guide

## 1. JWT Authentication

- `JwtUtils` signs and validates tokens using HMAC-SHA (`jjwt` 0.11.5) with `jwt.expiration=86400000` (24 hours).
- On startup (`validateJwtConfiguration`), `JwtUtils` decodes `jwt.secret` from Base64 and enforces a minimum decoded length of **32 bytes (256 bits)**.
- `application-prod.properties` and `application-mysql.properties` specify `jwt.secret=${JWT_SECRET}` with **no fallback** — startup fails immediately if `JWT_SECRET` is absent or weak.
- `JwtFilter` extracts `Authorization: Bearer <token>`, validates signature & expiration, and sets `SecurityContextHolder`.

---

## 2. Role-Based Authorization

- Public registration (`POST /api/auth/register`) enforces a strict role allowlist (`JOB_SEEKER` or `EMPLOYER` only); attempting `ADMIN` or `ROLE_ADMIN` returns `400 Bad Request`.
- Endpoint and `@PreAuthorize` rules separate `ROLE_JOB_SEEKER`, `ROLE_EMPLOYER`, and `ROLE_ADMIN`:
  - `/api/admin/**` and `/api/settings/**` require `ROLE_ADMIN`.
  - `/api/users` CRUD requires `ROLE_ADMIN`; `/api/users/me`, `/api/users/profile`, `/api/users/password` require authentication and derive identity from `SecurityContextHolder`.
  - `POST /api/applications` and `GET /api/applications/check/{jobId}` require `JOB_SEEKER`.
  - `POST /api/jobs` requires `EMPLOYER` or `ADMIN`.

---

## 3. Password Security

- All passwords are hashed with `BCryptPasswordEncoder` (`SecurityConfig`).
- Password hashes are **never** serialized in any DTO (`AuthLoginResponse`, `UserProfileResponse`, `AdminUserResponse`, `UserSummaryResponse`).
- Profile updates (`PUT /api/users/profile`) never alter passwords.
- Admin updates (`PUT /api/users/{id}` / `/api/admin/users/{id}`) preserve the existing hash when `password` is null or blank.
- Self-service password changes (`PUT /api/users/password`) require verification of `currentPassword` before hashing `newPassword`.

---

## 4. File Upload & Download Validation

`FileUploadServiceImpl` and `FileUploadController` enforce:
- **Role restriction:** Only `JOB_SEEKER` and `ADMIN` can upload (`POST /api/files/upload`).
- **Size limit:** 10 MB max (`spring.servlet.multipart.max-file-size=10MB` and `MAX_FILE_SIZE_BYTES`).
- **Extension & MIME allowlist:** `.pdf` (`application/pdf`), `.doc` (`application/msword`), `.docx` (`application/vnd.openxmlformats-officedocument.wordprocessingml.document`).
- **Content signature inspection:** Inspects actual magic bytes (`%PDF-`, OLE2 header, ZIP `PK\x03\x04`) and caps `.docx` ZIP entries at `MAX_ZIP_ENTRIES = 1000`.
- **Path traversal protection:** Rejects `..`, `/`, `\`, null bytes, and resolves paths strictly within normalized `fileStorageLocation`.
- **Download authorization (`isAuthorizedToDownload`):** Restricted to `ADMIN`, the file's `UploadedFile.owner`, or an `EMPLOYER` whose owned job listing received an application referencing that file. Responses include `Content-Disposition: attachment`.

---

## 5. Frontend XSS & URL Security

- `dom-utils.js` provides `escapeHtml()` (escaping `&`, `<`, `>`, `"`, `'`, `` ` ``), `safeClassToken()`, `createToastElement()` (`textContent`), and `createActivityItemElement()` (`textContent`).
- Dynamic tables/cards escape all backend fields; action buttons (`Apply`, `Message`, `Resume Download`) use `data-*` attributes + delegated click handlers rather than inline `onclick` JS string interpolation.
- `api-client.js` `resolveSafeDownloadTarget(rawUrl, baseOrigin)` parses URLs, rejects control characters, `javascript:`, `data:`, `vbscript:`, `file:`, and malformed schemes without calling `window.open()`, routes `/api/files/` through `this.api(...)` (preserving JWT), and enforces `'noopener,noreferrer'` on external `http:`/`https:` links.

---

## 6. WebSocket Ticket Security

- Clients never pass long-lived JWTs in WebSocket URLs.
- Admins request a short-lived opaque ticket via `POST /api/admin/ws-ticket` (`32` random bytes via `SecureRandom`, Base64URL, `30s` TTL).
- `WebSocketTicketServiceImpl` enforces single-use atomic consumption (`tickets.remove(ticket)`), strict character/length validation (`<= 128`), `MAX_TICKETS_PER_USER = 20` (FIFO eviction by expiration + sequence), and `MAX_OUTSTANDING_TICKETS = 1000`.
- Ticket values are never logged in backend services or frontend console output.
- `WebSocketConfig` enforces explicit non-wildcard `websocket.allowed-origins`, and `AuthenticationHandshakeInterceptor` re-verifies the user still holds `ROLE_ADMIN` during handshake.

---

## 7. Ownership & State-Machine Restrictions

- Employers can only edit/delete their own jobs (`403`/`AccessDeniedException` otherwise) and can only update statuses on applications to their own jobs.
- Employers cannot transition applications out of terminal states (`ACCEPTED`, `REJECTED`); only `ADMIN` can override via `/api/admin/applications/{id}/status`.
- Seekers cannot apply to inactive/unapproved jobs, their own jobs, or duplicate `(job_listing_id, job_seeker_id)` pairs, and cannot attach another user's `/api/files/...` resume.
- Message conversations (`GET /api/messages/conversation/{otherUserId}`) always bind one participant to the authenticated user's ID, preventing third-party eavesdropping.
