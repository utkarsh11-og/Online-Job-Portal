# JobSphere REST & WebSocket API Reference

All REST endpoints live under `/api` (plus `/hello` health check and `/ws/activity` WebSocket). Authenticated endpoints require `Authorization: Bearer <jwt-token>`.

---

## 1. Endpoints by Domain

### Authentication (`/api/auth`)
| Method | Path | Auth | Request DTO | Response DTO |
|---|---|---|---|---|
| `POST` | `/api/auth/register` | Public (if `ALLOW_REGISTRATION=true`) | `RegisterRequest` | `UserSummaryResponse` / `201` |
| `POST` | `/api/auth/login` | Public | `LoginRequest` | `AuthLoginResponse` (`token`, `user`) |

### Users & Profiles (`/api/users`)
| Method | Path | Auth | Request DTO | Response DTO |
|---|---|---|---|---|
| `GET` | `/api/users/me` | Authenticated | — | `UserProfileResponse` |
| `PUT` | `/api/users/profile` | Authenticated | `ProfileUpdateRequest` | `UserProfileResponse` |
| `PUT` | `/api/users/password` | Authenticated | `ChangePasswordRequest` | `{"message": "..."}` |
| `GET` | `/api/users` | `ADMIN` | Optional `page`, `size` | `List<AdminUserResponse>` or `PagedResponse<AdminUserResponse>` |
| `GET` | `/api/users/{id}` | `ADMIN` | — | `AdminUserResponse` |
| `GET` | `/api/users/email/{email}` | `ADMIN` | — | `AdminUserResponse` |
| `POST` | `/api/users` | `ADMIN` | `AdminCreateUserRequest` | `AdminUserMutationResponse` |
| `PUT` | `/api/users/{id}` | `ADMIN` | `AdminUpdateUserRequest` | `AdminUserMutationResponse` |
| `DELETE` | `/api/users/{id}` | `ADMIN` | — | `200` / `409` if FK-blocked |

### Job Listings (`/api/jobs`)
| Method | Path | Auth | Request / Query | Response DTO |
|---|---|---|---|---|
| `GET` | `/api/jobs` | `ADMIN` | Optional `page`, `size` | `List<JobListingResponse>` or `PagedResponse<JobListingResponse>` |
| `GET` | `/api/jobs/public` | Public | Optional `page`, `size` | `List<JobListingResponse>` or `PagedResponse<JobListingResponse>` (`ACTIVE`+`APPROVED`, sorted `createdAt DESC, id DESC`) |
| `GET` | `/api/jobs/search` | Public | `keyword`, `location`, `jobType`, optional `page`, `size` | `List<JobListingResponse>` or `PagedResponse<JobListingResponse>` |
| `GET` | `/api/jobs/recommendations` | `JOB_SEEKER`, `ADMIN` | — | `List<JobListingResponse>` (`ACTIVE`+`APPROVED` ranked by skills/headline) |
| `GET` | `/api/jobs/my` | `EMPLOYER`, `ADMIN` | Optional `page`, `size` | `List<JobListingResponse>` or `PagedResponse<JobListingResponse>` |
| `GET` | `/api/jobs/employer/stats` | `EMPLOYER`, `ADMIN` | — | Employer KPI counts & funnel breakdown |
| `GET` | `/api/jobs/seeker/stats` | `JOB_SEEKER`, `ADMIN` | — | Seeker KPI counts (`availableJobs` = `ACTIVE` + `APPROVED`) |
| `GET` | `/api/jobs/{id}` | Public (approved) / Owner / `ADMIN` | — | `JobListingResponse` |
| `GET` | `/api/jobs/employer/{employerId}` | `EMPLOYER` (self), `ADMIN` | — | `List<JobListingResponse>` |
| `GET` | `/api/jobs/status/{status}` | `ADMIN` | — | `List<JobListingResponse>` |
| `POST` | `/api/jobs` | `EMPLOYER`, `ADMIN` | `JobCreateRequest` | `JobListingResponse` (`201`) |
| `PUT` | `/api/jobs/{id}` | Owner `EMPLOYER`, `ADMIN` | `JobUpdateRequest` | `JobListingResponse` |
| `DELETE` | `/api/jobs/{id}` | Owner `EMPLOYER`, `ADMIN` | — | `200` / `409` if applications exist |

### Applications (`/api/applications`)
| Method | Path | Auth | Request / Query | Response DTO |
|---|---|---|---|---|
| `POST` | `/api/applications` | `JOB_SEEKER` | `ApplicationRequest` | `ApplicationResponse` (`201`) |
| `GET` | `/api/applications/seeker` | `JOB_SEEKER` | Optional `page`, `size` | `List<ApplicationResponse>` or `PagedResponse<ApplicationResponse>` |
| `GET` | `/api/applications/employer` | `EMPLOYER`, `ADMIN` | Optional `page`, `size` | `List<ApplicationResponse>` or `PagedResponse<ApplicationResponse>` |
| `GET` | `/api/applications/job/{jobId}` | Owner `EMPLOYER`, `ADMIN` | Optional `page`, `size` | `List<ApplicationResponse>` or `PagedResponse<ApplicationResponse>` |
| `GET` | `/api/applications/{id}` | Applicant, Job Owner, `ADMIN` | — | `ApplicationResponse` |
| `PUT` | `/api/applications/{id}/status` | Owner `EMPLOYER`, `ADMIN` | `ApplicationStatusUpdateRequest` | `ApplicationResponse` |
| `GET` | `/api/applications/check/{jobId}` | `JOB_SEEKER` | — | `{"hasApplied": boolean}` |
| `DELETE` | `/api/applications/{id}` | Applicant, `ADMIN` | — | `200` |

### Files (`/api/files`)
| Method | Path | Auth | Request | Response |
|---|---|---|---|---|
| `POST` | `/api/files/upload` | `JOB_SEEKER`, `ADMIN` | `multipart/form-data` (`file`) | `FileUploadResponse` (`fileName`, `fileUrl`, `fileSize`, etc.) |
| `GET` | `/api/files/{fileName}` | Authenticated + authorized | — | Binary `Resource` (`Content-Disposition: attachment`) |

### Messages (`/api/messages`)
| Method | Path | Auth | Request / Query | Response DTO |
|---|---|---|---|---|
| `POST` | `/api/messages` | Authenticated | `MessageRequest` (`receiverId`, optional `jobListingId`, `content`) | `MessageResponse` (`201`, `read: false`) |
| `GET` | `/api/messages/conversation/{otherUserId}` | Authenticated | — | `List<MessageResponse>` (between current user and `otherUserId`) |
| `GET` | `/api/messages/contacts` | Authenticated | — | `List<UserSummaryResponse>` |
| `GET` | `/api/messages/inbox` | Authenticated | Optional `page`, `size` | `List<MessageResponse>` or `PagedResponse<MessageResponse>` |

> **Known API Gaps:** No mark-as-read endpoint exists (`MessageResponse.read` remains `false`). `POST /api/messages` currently permits sending a message to one's own user ID (`receiverId == currentUser.id`).

### Admin & System Settings (`/api/admin`, `/api/settings`)
| Method | Path | Auth | Request / Query | Response |
|---|---|---|---|---|
| `POST` | `/api/admin/ws-ticket` | `ADMIN` | — | `{"ticket": "...", "expiresInSeconds": 30}` |
| `GET` | `/api/admin/stats` | `ADMIN` | — | Platform stats, action breakdown, 7-day trends |
| `GET` | `/api/admin/activities` (alias `/activity-logs`) | `ADMIN` | Optional `page`, `size` | `List<ActivityLogResponse>` or `PagedResponse<ActivityLogResponse>` |
| `GET` | `/api/admin/jobs/pending` | `ADMIN` | — | `List<JobListingResponse>` |
| `PUT` | `/api/admin/jobs/{id}/approval` | `ADMIN` | `JobApprovalUpdateRequest` | `JobListingResponse` |
| `GET` | `/api/admin/applications` | `ADMIN` | Optional `page`, `size` | `List<ApplicationResponse>` or `PagedResponse<ApplicationResponse>` |
| `PUT` | `/api/admin/applications/{id}/status` | `ADMIN` | `ApplicationStatusUpdateRequest` | `ApplicationResponse` (supports terminal override) |
| `GET` | `/api/admin/users`, `GET/POST/PUT/DELETE /api/admin/users/{id}` | `ADMIN` | Same as `/api/users` | Admin user DTOs |
| `GET` | `/api/settings` & `GET /api/settings/{key}` | `ADMIN` | — | `List<SystemSettingResponse>` / `SystemSettingResponse` |
| `PUT` | `/api/settings/{key}` | `ADMIN` | `SystemSettingUpdateRequest` | `SystemSettingResponse` |
| `POST` | `/api/settings/bulk` | `ADMIN` | `Map<String, String>` | `List<SystemSettingResponse>` |

### WebSocket & Health
- `GET /hello`: Returns greeting/health response.
- `WS /ws/activity?ticket=<single-use-ticket>`: Admin-only real-time `ActivityLogResponse` stream.

---

## 2. Standardized Error Response Format (`ApiErrorResponse`)

Handled centrally by `GlobalExceptionHandler`:
```json
{
  "timestamp": "2026-12-07T14:15:00.123",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "error": "Validation failed",
  "message": "Request validation failed",
  "path": "/api/auth/register",
  "fieldErrors": {
    "password": "Password must be between 6 and 100 characters"
  }
}
```
Common status mappings: `400` validation / bad input / invalid upload, `401`/`403` auth/RBAC/disabled registration, `404` missing entity or static resource (`NoResourceFoundException`), `409` duplicate email/application/FK deletion/invalid state transition, `413` upload > 10 MB, `500` unexpected error (generic message only; no stack traces).

---

## 3. Pagination Behavior (`PaginationUtils`)

- **Backward compatibility:** When both `page` and `size` query parameters are omitted, endpoints return a plain JSON array (`List<...>`) to preserve existing frontend compatibility.
- **Paginated requests:** Providing `page` and/or `size` returns `PagedResponse<T>` (`content`, `page`, `size`, `totalElements`, `totalPages`, `first`, `last`, `hasNext`, `hasPrevious`).
- **Bounds:** `DEFAULT_PAGE = 0`, `DEFAULT_SIZE = 20`, `MAX_SIZE = 100` (requests > 100 are clamped to 100; negative `page` or `size < 1` throw `IllegalArgumentException` -> `400`).
- **Deterministic sorting:** Key paginated endpoints apply explicit database-level tie-breakers (e.g., `createdAt DESC, id DESC` on `/api/jobs/public`; `id ASC` on `/api/users` and `/api/admin/users`; `appliedAt DESC, id DESC` on `/api/admin/applications`).
