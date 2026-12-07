# JobSphere Architecture

## 1. High-Level Application Architecture

JobSphere is a monolithic Spring Boot application serving both a REST/WebSocket backend and a static Single-Page Application (`src/main/resources/static/`) from the same origin.

```text
Browser SPA (index.html + dom-utils.js + api-client.js + ws-activity.js + app.js)
   │
   ├── HTTP/REST (/api/**)  ──► JwtFilter ──► Controllers ──► Services ──► Repositories ──► DB (H2 / PG / MySQL)
   │                                              │               │
   │                                              ▼               ▼ (TransactionalEventListener AFTER_COMMIT)
   │                                       GlobalExceptionHandler ActivityLogEvent / FileDeletedEvent
   │                                                              │
   └── WebSocket (/ws/activity?ticket=...) ◄──────────────────────┘
           │
           └──► AuthenticationHandshakeInterceptor ──► ActivityWebSocketHandler
```

---

## 2. Frontend / Backend Communication

The frontend is split into modular ES5/ES6 scripts loaded in order in `src/main/resources/static/index.html`:
1. `js/dom-utils.js` (`window.JobSphereDom`): `escapeHtml`, `safeClassToken`, `createToastElement`, `createActivityItemElement`.
2. `js/api-client.js` (`window.JobSphereApi`):
   - `resolveApiBase(window)`: checks `window.JOBSPHERE_CONFIG.apiBase` and `<meta name="jobsphere-api-base">`, falls back to `http://localhost:8080/api` on `file:`, and defaults to same-origin `/api` on `http:` / `https:`.
   - `resolveWsBase(window, apiBase)`: resolves `ws://` or `wss://` matching the resolved API origin or `window.location.host`.
   - `createApiClient(...)`: automatically attaches `Authorization: Bearer <token>`, preserves browser `FormData` boundaries by omitting `Content-Type`, applies `application/json` for JSON requests, and triggers `logout()` on `401`.
   - `extractApiErrorMessage(res, fallback)`: parses `ApiErrorResponse` (`fieldErrors`, `message`, `error`) or plain text bodies.
   - `resolveSafeDownloadTarget(rawUrl, baseOrigin)`: parses URLs, rejects unsafe schemes, routes `/api/files/` to authenticated API fetches, and restricts external targets to `http:` / `https:`.
3. `js/ws-activity.js` (`window.JobSphereActivityWs`): manages admin WebSocket connections, polling fallback, exponential backoff reconnects, and cleanup.
4. `js/app.js`: UI state, view routing, Chart.js dashboards, and delegated click handlers (`.js-apply-job-btn`, `.js-start-chat-btn`, `.js-download-resume-btn`).

---

## 3. Authentication & Authorization

- **Stateless Security Filter Chain (`WebSecurityConfig`):**
  - CSRF disabled (`SessionCreationPolicy.STATELESS`).
  - Public routes: `/`, `/index.html`, `/css/**`, `/js/**`, `/assets/**`, `/favicon.ico`, `/api/auth/**`, `/h2-console/**`, `/ws/**`, `/api/jobs/public`, `/api/jobs/search`, `GET /api/jobs/{id}`.
  - Role-restricted routes: `/api/admin/**` and `/api/settings/**` require `ROLE_ADMIN`; `/api/users/**` requires `ROLE_ADMIN` (except `/me`, `/profile`, `/password` which require authentication); `/api/files/upload` requires `JOB_SEEKER` or `ADMIN`.
  - Method-level `@PreAuthorize` guards on controllers enforce granular role checks (`JOB_SEEKER`, `EMPLOYER`, `ADMIN`).
- **`JwtFilter` & `JwtUtils`:** Parses `Bearer <token>`, validates HMAC-SHA signature and expiration, loads `UserDetailsImpl`, and populates `SecurityContextHolder`.

---

## 4. Service & Repository Structure

- **Controllers (`com.company.jobportal.controller`):** Thin HTTP adapters (`AuthController`, `UserController`, `JobListingController`, `ApplicationController`, `MessageController`, `FileUploadController`, `SystemSettingController`, `AdminController`, `HelloController`).
- **Services (`com.company.jobportal.service`):** Business rules, state machines (`JobStatus`, `ApprovalStatus`, `ApplicationStatus`), ownership checks, transaction boundaries, and event publication (`AuthServiceImpl`, `UserServiceImpl`, `UserAccountServiceImpl`, `JobListingServiceImpl`, `ApplicationServiceImpl`, `MessageServiceImpl`, `FileUploadServiceImpl`, `SystemSettingServiceImpl`, `DashboardStatsServiceImpl`, `ActivityLogServiceImpl`, `WebSocketTicketServiceImpl`).
- **Repositories (`com.company.jobportal.repository`):** Spring Data JPA interfaces with `@EntityGraph` fetch plans, database-level pagination/sorting, and aggregate `COUNT`/`GROUP BY` queries (`UserRepository`, `JobListingRepository`, `ApplicationRepository`, `MessageRepository`, `ActivityLogRepository`, `SystemSettingRepository`, `UploadedFileRepository`).
- **Transactional Domain Events (`com.company.jobportal.event`):**
  - `ActivityLoggedEvent` -> `ActivityWebSocketBroadcaster` (`@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)`) ensures WebSocket activity broadcasts only emit after DB commit and never roll back committed transactions.
  - `FileDeletedEvent` -> `FileCleanupListener` (`AFTER_COMMIT`) deletes physical files only after DB transactions succeed.

---

## 5. DTO Architecture

REST controllers never return JPA entities directly; `DtoMapper` (`com.company.jobportal.mapper.DtoMapper`) converts entities to dedicated response DTOs (`dto/response/*`) and accepts validated request DTOs (`dto/request/*` and `dto/*Request`). This prevents password hash exposure, controls nested fields, and prevents lazy-loading serialization failures under `spring.jpa.open-in-view=false`.

---

## 6. WebSocket Architecture

1. Authenticated `ADMIN` calls `POST /api/admin/ws-ticket`.
2. `WebSocketTicketServiceImpl` generates a 32-byte `SecureRandom` Base64URL ticket with a 30-second TTL, enforcing `MAX_TICKETS_PER_USER = 20` (FIFO eviction) and `MAX_OUTSTANDING_TICKETS = 1000`.
3. Browser connects to `/ws/activity?ticket=<opaque-ticket>`.
4. `WebSocketConfig` enforces explicit `websocket.allowed-origins` (rejecting blank or `*` configurations at startup).
5. `AuthenticationHandshakeInterceptor` validates and atomically consumes the single-use ticket (`consumeTicket`), verifies the user is still an `ADMIN`, and attaches `wsUserEmail` / `wsUserRole` / `wsAuthenticated` to session attributes.
6. `ActivityWebSocketHandler` broadcasts committed `ActivityLogResponse` payloads to active `ADMIN` sessions.
7. On the frontend, `ws-activity.js` stops fallback polling in `ws.onopen`, avoids permanent lockout on transient non-`1008` closes, obtains a fresh ticket on each reconnect attempt, and cleans up timers/sockets on `logout()` and `beforeunload`.

---

## 7. File Upload & Download Flow

1. **Upload (`POST /api/files/upload`):** `JOB_SEEKER` or `ADMIN` uploads a multipart file (`max-file-size=10MB`). `FileUploadServiceImpl` validates filename safety, allowed extension (`.pdf`, `.doc`, `.docx`), MIME type, magic-byte file signature (`%PDF-`, OLE2, ZIP), and ZIP entry count (`<= 1000` for `.docx`). It writes to a UUID-prefixed path inside `file.upload-dir`, persists `UploadedFile` metadata, and rolls back physical files if metadata persistence fails.
2. **Download (`GET /api/files/{fileName}`):** Authenticated users pass filename/path-traversal validation and ownership/employer-applicant/admin authorization (`FileUploadServiceImpl.isAuthorizedToDownload`). The frontend downloads `/api/files/...` via `this.api(...)` (`Authorization: Bearer ...`) as a `Blob` and triggers a client download without exposing raw filesystem paths.
