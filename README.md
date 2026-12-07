# JobSphere — Full-Stack Job Portal

JobSphere is a full-stack recruitment and career management platform built with **Spring Boot 4.1.1**, **Spring Security**, **Spring Data JPA / Hibernate**, **Flyway**, **WebSocket**, and a **Vanilla JavaScript (ES6+)** Single-Page Application. It provides dedicated portals for **Job Seekers**, **Employers**, and **System Administrators**, backed by transactional integrity, strict DTO separation, and real-time admin activity monitoring.

- **Live Demo:** https://jobsphere.antideploy.app *(hosted preview; not verified against the current local working tree)*

---

## Screenshots

### Public Job Board
![Public Job Board](docs/images/public-job-board.png)

### Job Seeker Dashboard
![Job Seeker Dashboard](docs/images/job-seeker-dashboard.png)

### Employer Dashboard
![Employer Dashboard](docs/images/employer-dashboard.png)

### Admin Dashboard
![Admin Dashboard](docs/images/admin-dashboard.png)

---

## Core Capabilities

### Role-Based Security & Real-Time Updates
- **Stateless JWT & BCrypt Security:** Token-based authentication with expiration controls, BCrypt password hashing, and role-based access enforcement (`JOB_SEEKER`, `EMPLOYER`, `ADMIN`).
- **Registration & Ownership Controls:** Public signups are restricted to Job Seekers and Employers, honor administrator registration toggles, and enforce cross-user ownership checks.
- **Upload, XSS & WebSocket Hardening:** Content-validated resume uploads, escaped DOM rendering with safe download URL checks, and single-use opaque WebSocket tickets with polling fallback.

### For Job Seekers
- **Dynamic Job Search & Recommendations:** Search and filter approved listings by keyword, location, and job type, plus skill-matched recommendations.
- **Profile & Resume Management:** Update profile details, upload resumes (`.pdf`, `.doc`, `.docx` up to 10 MB), and download attached files securely.
- **Application Tracking & Messaging:** Submit applications with duplicate and daily-limit protection, track live status stages (`PENDING`, `REVIEWED`, `SHORTLISTED`, `ACCEPTED`, `REJECTED`), and message employers directly.

### For Employers
- **Job Posting & Lifecycle Management:** Create, edit, and manage owned job listings with moderation approval checks on updates.
- **Applicant Pipeline & Resumes:** Review candidate applications, download applicant resumes, advance hiring statuses (with terminal status locks), and message candidates.
- **Hiring Analytics:** Interactive Chart.js funnel and per-job applicant metrics.

### For Administrators
- **User Governance & Moderation:** Create, edit, and safely delete user accounts, approve or reject pending job listings, and override application statuses when needed.
- **System Settings:** Configure platform behavior dynamically (`SITE_NAME`, `ADMIN_EMAIL`, `AUTO_APPROVE_JOBS`, `ALLOW_REGISTRATION`, `MAX_APPLICATIONS_PER_DAY`).
- **Real-Time Activity Monitoring:** Live WebSocket activity feed paired with Chart.js platform engagement and trend charts.

---

## Architecture Overview

```mermaid
flowchart TD
    SPA["Static SPA (index.html, dom-utils.js, api-client.js, ws-activity.js, app.js)"]
    Sec["JwtFilter & WebSecurityConfig"]
    Rest["REST Controllers (DTO Request/Response via DtoMapper)"]
    Svc["Service Layer & State Machines"]
    Repo["JPA Repositories (@EntityGraph & Aggregations)"]
    DB[("Database (H2 Dev / PostgreSQL / MySQL)")]
    Events["AFTER_COMMIT Listeners (ActivityLog & FileCleanup)"]
    WS["WebSocket (/ws/activity) + AuthenticationHandshakeInterceptor"]

    SPA -->|"HTTPS / REST (/api/**)"| Sec
    Sec --> Rest
    Rest --> Svc
    Svc --> Repo
    Repo --> DB
    Svc -->|"Transaction Commit"| Events
    Events -->|"Admin Broadcast"| WS
    SPA <-->|"Single-Use Ticket WS"| WS
```

---

## Technology Stack

| Layer | Technologies |
|---|---|
| **Backend** | Spring Boot `4.1.1`, Java 21 bytecode target (builds and tests verified on JDK 26 and JDK 27), Spring Web, Jakarta Bean Validation |
| **Security** | Spring Security, `io.jsonwebtoken:jjwt` `0.11.5`, BCrypt |
| **Persistence** | Spring Data JPA, Hibernate ORM, HikariCP, H2 (local dev/test), PostgreSQL & MySQL drivers, Flyway (`V1`–`V5`) |
| **Real-Time** | Spring WebSocket (`/ws/activity` raw handler with single-use ticket handshake) |
| **Frontend** | HTML5, CSS3, modular Vanilla ES6+ (`dom-utils.js`, `api-client.js`, `ws-activity.js`, `app.js`), Chart.js |
| **Testing** | JUnit 5, Mockito, Spring MockMvc (`163` Java tests), Node.js `node:test` (`9` JS security tests) |

---

## Quick Demo Access

For local evaluation against the seeded H2 development database (`app.demo-data.enabled=true`), use the **Quick Demo** button in the top navigation bar to open the one-click **Quick Demo Access** dialog and sign in directly as **Admin**, **Employer**, or **Job Seeker**.

> Demo seeding runs only in local H2 development mode (`!prod & !mysql`) and is disabled in `prod` and `mysql` profiles.

---

## Running Locally (H2 Development Mode)

### Prerequisites
- **JDK 21+** (`pom.xml` targets Java 21 bytecode; full builds and tests were verified on **JDK 26** and **JDK 27**)
- **Apache Maven 3.8+**
- **Node.js 18+** *(optional, for frontend security unit tests)*

### Start the Application
```powershell
mvn spring-boot:run
```

To run on an alternate port with an isolated temporary upload directory:
```powershell
mvn spring-boot:run '-Dspring-boot.run.arguments=--server.port=8081 --file.upload-dir=target/test-uploads'
```

Open `http://localhost:8080` (or `http://localhost:8081` if overridden).

### Run Automated Tests
```powershell
# Backend JUnit + MockMvc suite (163 tests)
mvn clean test

# Frontend security & module tests (9 tests)
node --test src/test/js/frontend-security.test.js

# Package executable JAR
mvn clean package
```

---

## Known Limitations & Verification Scope

- **Production database engines not runtime-tested:** Flyway `V1`–`V5` migrations and Hibernate schema validation have been verified in H2 compatibility mode, **not** against live PostgreSQL 17 or MySQL 8 servers. Legacy resume migration and live production environment checks remain unexecuted.
- **Unverified automated browser checks:** Live Chrome DevTools MCP verification covered core UI workflows, but `upload_file` (multipart `<input type="file">` upload, browser duplicate-apply rejection, and blob resume download) and `evaluate_script` (forced WebSocket disconnect/reconnect state inspection and `javascript:` `resumeUrl` UI rejection) were blocked by MCP sandbox permissions; these behaviors are covered in backend MockMvc and Node.js unit tests.
- **Message read status (`Message.isRead`):** Messages initialize with `read: false` in `MessageResponse`, but no mark-as-read endpoint or UI transition is implemented.
- **Self-messaging permitted:** `POST /api/messages` currently accepts `receiverId` equal to the authenticated sender's own ID.

---

## Supporting Documentation

- [SETUP.md](SETUP.md) — Java, Maven, H2, PostgreSQL (`prod`), MySQL (`mysql`), and environment variable setup
- [ARCHITECTURE.md](ARCHITECTURE.md) — System layers, frontend modules, DTOs, `AFTER_COMMIT` events, WebSockets, and file flows
- [DATABASE.md](DATABASE.md) — Entities, relationships, constraints, indexes, Flyway `V1`–`V5`, and database profiles
- [API.md](API.md) — REST & WebSocket endpoints, DTOs, `ApiErrorResponse` format, and pagination rules
- [SECURITY.md](SECURITY.md) — JWT validation, RBAC, password integrity, upload/XSS defenses, and WS tickets
- [TROUBLESHOOTING.md](TROUBLESHOOTING.md) — Common startup, database, PowerShell, upload, and WebSocket issues
