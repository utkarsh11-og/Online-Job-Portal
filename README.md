# JobSphere — Enterprise Online Job Portal

JobSphere is a full-stack web application built with **Spring Boot 4.1.1**, **Spring Security**, **Spring Data JPA / Hibernate**, **Flyway**, **WebSocket**, and a modular **Vanilla JavaScript (ES6+)** frontend. It provides role-specific portals for **Job Seekers**, **Employers**, and **System Administrators**, with real-time admin activity monitoring and Chart.js analytics.

> **Verification Status Note:** Local H2 execution and 172 automated tests (163 Java + 9 Node.js) have been verified. Live PostgreSQL 17 and MySQL 8 database engines have **not** yet been runtime-tested against this codebase; do not treat compatibility-mode H2 tests as full production database verification.

---

## Key Features

### Role-Based Access Control
- **Stateless JWT Authentication** (`io.jsonwebtoken:jjwt` 0.11.5) with role enforcement (`ROLE_JOB_SEEKER`, `ROLE_EMPLOYER`, `ROLE_ADMIN`).
- **BCrypt Password Hashing** via `BCryptPasswordEncoder`.
- **Strict Registration Allowlist**: Public registration permits only `JOB_SEEKER` and `EMPLOYER` (never `ADMIN`) and respects the `ALLOW_REGISTRATION` system setting.

### Job Seeker Portal
- **Job Search & Filtering**: Filter approved active jobs by keyword, location, and job type (`/api/jobs/public`, `/api/jobs/search`).
- **Personalized Recommendations**: Skill and headline keyword matching across `ACTIVE` + `APPROVED` listings (`/api/jobs/recommendations`).
- **Profile & Resume Management**: Update profile details, upload resumes (`.pdf`, `.doc`, `.docx` up to 10 MB), and download resumes securely via authenticated blob fetch or validated HTTP/HTTPS links.
- **Job Applications & Tracking**: Apply with cover letter and resume, guarded by a database unique constraint (`(job_listing_id, job_seeker_id)`) and daily limit (`MAX_APPLICATIONS_PER_DAY`), with live status visibility (`PENDING`, `REVIEWED`, `SHORTLISTED`, `ACCEPTED`, `REJECTED`).
- **Direct Messaging**: View recent employer contacts and conversation threads.

### Employer Portal
- **Job Lifecycle Management**: Create, edit, and delete owned job listings; material edits reset `approvalStatus` to `PENDING` for re-moderation.
- **Applicant Pipeline**: View applicants for owned jobs, download attached resumes (authorization-checked), update application statuses (`PENDING -> REVIEWED -> SHORTLISTED -> ACCEPTED/REJECTED`, with terminal lock for non-admins), and message candidates.
- **Dashboard Metrics & Charts**: Funnel and per-job applicant statistics via Chart.js.

### Administrator Portal
- **User Governance**: Paginated/list user directory, user creation, editing (preserving password hash when password is blank), and referential-integrity-safe deletion.
- **Job & Application Moderation**: Approve or reject pending job listings (`/api/admin/jobs/{id}/approval`) and override terminal application statuses (`/api/admin/applications/{id}/status`).
- **Dynamic System Settings**: Manage `SITE_NAME`, `ADMIN_EMAIL`, `AUTO_APPROVE_JOBS`, `ALLOW_REGISTRATION`, and `MAX_APPLICATIONS_PER_DAY`.
- **Real-Time Activity Feed**: Live admin WebSocket stream (`/ws/activity`) authenticated with single-use 30-second opaque tickets, falling back to polling when WebSockets are unavailable.

---

## Technology Stack

| Layer | Technologies |
|---|---|
| **Backend** | Spring Boot 4.1.1, Java 21 bytecode target (verified on JDK 27.0.1; compatible with JDK 21/26+), Spring Web, Jakarta Bean Validation |
| **Security** | Spring Security, JJWT 0.11.5, BCrypt |
| **Persistence** | Spring Data JPA, Hibernate ORM 7.4.5, HikariCP, H2 (dev/test), PostgreSQL & MySQL drivers + Flyway (`postgresql` / `mysql` locations) |
| **Real-Time** | Spring WebSocket (`/ws/activity` raw WebSocket handler + single-use ticket handshake) |
| **Frontend** | HTML5, CSS3, Vanilla ES6+ (`dom-utils.js`, `api-client.js`, `ws-activity.js`, `app.js`), Chart.js |
| **Testing & Build** | Apache Maven 3.10.0, JUnit 5, Mockito, Spring MockMvc (163 Java tests), Node.js `node:test` (9 JS security tests) |

---

## Screenshots

The repository includes an interactive SPA served from `src/main/resources/static/index.html` with four primary views verified locally on `http://localhost:8081/`:
- **Public Job Board & Search**: Approved job cards, keyword/location/type filters, and application modal.
- **Job Seeker Dashboard**: KPI cards (`Available Opportunities`, `Applications Submitted`, `Under Review`, `Shortlisted & Offers`), Personalized Recommendations, Application Tracker, Profile/Resume manager, and Employer Messages.
- **Employer Dashboard**: KPI cards, Chart.js applicant funnel & per-job breakdown, My Job Listings, Candidate Applications with status transitions & resume download, and Candidate Messages.
- **Admin Dashboard**: 6 KPI cards, 4 Chart.js analytics charts, Users CRUD, Pending Job Approvals, Application Management, System Settings, and Live WebSocket Activity Feed.

*(Static screenshot PNGs are not committed to the repository; you can inspect the live views locally after starting the H2 development server below.)*

---

## Installation and Execution

1. **Prerequisites**
   - JDK 21+ (Java 26+ / 27 supported; see [SETUP.md](SETUP.md))
   - Apache Maven 3.8+
   - Node.js 18+ (optional, for running frontend security unit tests)

2. **Build and Run (Local H2 Development Mode)**
   ```powershell
   mvn spring-boot:run
   ```
   To isolate uploaded files into a temporary directory during local testing:
   ```powershell
   mvn spring-boot:run '-Dspring-boot.run.arguments=--file.upload-dir=target/test-uploads'
   ```

3. **Access the Application**
   - Web Portal: `http://localhost:8080` (use `--server.port=8081` if port `8080` is occupied on your host)
   - H2 Console (dev mode only): `http://localhost:8080/h2-console` (`jdbc:h2:mem:jobportal`, user `sa`, password `password`)

---

## Demo Credentials (Local H2 Only)

Seeded automatically by `DataInitializer` **only** when running against H2 with `!prod & !mysql` and `app.demo-data.enabled=true`:

| Role | Email | Password | Seeded Profile |
|---|---|---|---|
| `ADMIN` | `admin@jobportal.com` | `admin123` | System Administrator |
| `EMPLOYER` | `employer@techcorp.com` | `employer123` | TechCorp Solutions |
| `EMPLOYER` | `hr@innovatelabs.io` | `employer123` | Innovate Labs |
| `JOB_SEEKER` | `seeker@example.com` | `seeker123` | Alex Morgan |
| `JOB_SEEKER` | `sarah@example.com` | `seeker123` | Sarah Chen |

---

## Testing Instructions

Run the complete automated verification suite:

```powershell
# Backend JUnit + Spring MockMvc suite (163 tests across 32 classes)
mvn test

# Frontend Node.js security & module tests (9 tests)
node --test src/test/js/frontend-security.test.js

# Whitespace & patch sanity check
git diff --check
```

---

## Known Functional Gaps & Limitations

- **Message read status (`Message.isRead`):** Messages initialize with `isRead = false` and serialize `"read": false` in `MessageResponse`, but there is currently no mark-as-read API endpoint or UI action.
- **Self-messaging:** `POST /api/messages` currently accepts `receiverId` equal to the authenticated sender's own user ID (`201 Created`).
- **Auto-approval default:** `AUTO_APPROVE_JOBS` defaults to `"true"`, so newly created employer jobs start `APPROVED` unless toggled off by an admin or edited by the employer (which resets `approvalStatus` to `PENDING`).
- **Production DB runtime unverified:** Flyway V1–V5 migrations and Hibernate validation have been tested in H2 compatibility mode, not against live PostgreSQL 17 or MySQL 8 servers.

---

## Additional Documentation
- [SETUP.md](SETUP.md) — Environment, Java/Maven, H2, PostgreSQL, and MySQL setup
- [ARCHITECTURE.md](ARCHITECTURE.md) — System design, DTOs, WebSockets, and file flows
- [DATABASE.md](DATABASE.md) — Schema, constraints, indexes, Flyway V1–V5, and profiles
- [API.md](API.md) — REST endpoints, DTOs, error schema, and pagination
- [SECURITY.md](SECURITY.md) — Auth, RBAC, upload/XSS defenses, and WS tickets
- [TROUBLESHOOTING.md](TROUBLESHOOTING.md) — Common startup, DB, port, upload, and UI issues
