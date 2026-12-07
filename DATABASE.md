# JobSphere Database Documentation

## 1. Entities & Tables

| Entity (`com.company.jobportal.model`) | Table Name | Key Columns |
|---|---|---|
| `User` | `users` | `id`, `name`, `email` (unique), `password`, `role`, `headline`, `skills`, `phone`, `resume_url`, `created_at` |
| `JobListing` | `job_listings` | `id`, `title`, `company_name`, `description` (2000), `requirements` (1000), `salary`, `location`, `job_type`, `status` (`ACTIVE`/`INACTIVE`/`FILLED`), `approval_status` (`PENDING`/`APPROVED`/`REJECTED`), `employer_id`, `created_at`, `updated_at` |
| `Application` | `applications` | `id`, `job_listing_id`, `job_seeker_id`, `status` (`PENDING`/`REVIEWED`/`SHORTLISTED`/`ACCEPTED`/`REJECTED`), `cover_letter` (2000), `resume_url`, `applied_at`, `updated_at` |
| `Message` | `messages` | `id`, `sender_id`, `receiver_id`, `job_listing_id` (nullable), `content` (3000), `is_read` (default `false`), `sent_at` |
| `ActivityLog` | `activity_logs` | `id`, `user_email`, `user_role`, `action`, `details` (1000), `timestamp` |
| `SystemSetting` | `system_settings` | `id`, `setting_key` (unique), `setting_value`, `description`, `updated_at` |
| `UploadedFile` | `uploaded_files` | `id`, `stored_file_name` (unique), `original_file_name`, `content_type`, `file_size`, `owner_id`, `created_at` |

Entity `equals`/`hashCode` methods use ID equality (`id != null && id.equals(other.id)`) and `Hibernate.getClass(this).hashCode()` to remain safe across transient entities and Hibernate proxies without triggering lazy initialization.

---

## 2. Relationships & Fetch Strategy

- `JobListing.employer` (`@ManyToOne(fetch = FetchType.LAZY)`) -> `users.id`
- `Application.jobListing` (`@ManyToOne(fetch = FetchType.LAZY)`) -> `job_listings.id`
- `Application.jobSeeker` (`@ManyToOne(fetch = FetchType.LAZY)`) -> `users.id`
- `Message.sender` (`@ManyToOne(fetch = FetchType.LAZY)`) -> `users.id`
- `Message.receiver` (`@ManyToOne(fetch = FetchType.LAZY)`) -> `users.id`
- `Message.jobListing` (`@ManyToOne(fetch = FetchType.LAZY)`) -> `job_listings.id` (nullable; detached on job deletion)
- `UploadedFile.owner` (`@ManyToOne(fetch = FetchType.LAZY)`) -> `users.id`

Because `spring.jpa.open-in-view=false` is enabled globally, repositories use explicit `@EntityGraph` declarations where DTO mappers access related entities.

---

## 3. Constraints

- `users.email`: `UNIQUE`
- `system_settings.setting_key`: `UNIQUE`
- `uploaded_files.stored_file_name`: `UNIQUE`
- `applications`: `UNIQUE CONSTRAINT uk_applications_job_seeker (job_listing_id, job_seeker_id)` enforced at both JPA (`@Table(uniqueConstraints = ...)`) and database migration (`V3`) levels to prevent duplicate applications even under concurrent transactions.
- **Referential deletion protections:** Deleting users or jobs with dependent applications/jobs returns `409 Conflict` rather than cascading blind deletes; messages and unreferenced files are cleaned/detached safely.

---

## 4. Performance Indexes (`V4` & `V5`)

| Migration | Index Name | Table / Columns | Purpose |
|---|---|---|---|
| `V4` | `idx_applications_seeker_applied_at` | `applications(job_seeker_id, applied_at DESC)` | Seeker application history & sorting |
| `V4` | `idx_applications_job_listing_id` | `applications(job_listing_id)` | Employer applicant lookups & counts |
| `V4` | `idx_job_listings_employer_id` | `job_listings(employer_id)` | Employer owned listings & stats |
| `V4` | `idx_job_listings_status_approval_created` | `job_listings(status, approval_status, created_at DESC)` | Public job listing & recommendations |
| `V4` | `idx_messages_sender_receiver_sent` | `messages(sender_id, receiver_id, sent_at)` | Conversation queries |
| `V4` | `idx_messages_receiver_sent` | `messages(receiver_id, sent_at DESC)` | User inbox queries |
| `V4` | `idx_messages_job_listing_id` | `messages(job_listing_id)` | Job detachment on job delete |
| `V4` | `idx_uploaded_files_owner_id` | `uploaded_files(owner_id)` | Owner file authorization & cleanup |
| `V4` | `idx_activity_logs_timestamp` | `activity_logs(timestamp DESC)` | Admin activity feed & date trends |
| `V5` | `idx_users_role` | `users(role)` | Admin user grouping & counts |
| `V5` | `idx_job_listings_approval_created` | `job_listings(approval_status, created_at DESC)` | Admin pending approvals queue |
| `V5` | `idx_applications_status` | `applications(status)` | Application status aggregations |
| `V5` | `idx_activity_logs_action_timestamp` | `activity_logs(action, timestamp DESC)` | Action breakdown stats |

---

## 5. Flyway Migrations (`V1`–`V5`)

Separate vendor-specific SQL scripts exist under `src/main/resources/db/migration/postgresql/` and `src/main/resources/db/migration/mysql/`:
- `V1__baseline_schema.sql`: Core 6 tables (`users`, `job_listings`, `applications`, `messages`, `activity_logs`, `system_settings`).
- `V2__uploaded_files.sql`: Adds `uploaded_files` ownership metadata table.
- `V3__Add_application_unique_constraint.sql`: Adds `uk_applications_job_seeker` unique constraint on `(job_listing_id, job_seeker_id)`.
- `V4__performance_indexes.sql`: Adds primary query indexes across all workflow tables.
- `V5__additional_query_indexes.sql`: Adds secondary dashboard/moderation indexes.

### Legacy Schema Safety (`JobPortalFlywayMigrationStrategy`)
- Automatically inspects unbaselined legacy schemas before allowing Flyway `baseline(1)`:
  - `PostgreSqlBaselineSchemaVerifier` verifies vendor-aware schema/catalog structure (`public` schema for PostgreSQL; catalog/schema semantics for MySQL), rejecting partial or conflicting schemas.
  - `ApplicationUniqueConstraintMigrationHelper` checks for duplicate `(job_listing_id, job_seeker_id)` rows or conflicting unique constraints before migration.

---

## 6. Database Profiles & Verification Scope

| Profile | Driver | Hibernate DDL | Flyway | Demo Data | Verification Status |
|---|---|---|---|---|---|
| *(default)* | H2 (`jdbc:h2:mem:jobportal`) | `update` | Disabled | Enabled | Verified via 163 automated tests + live browser E2E |
| `prod` | PostgreSQL (`org.postgresql.Driver`) | `validate` | Enabled (`postgresql`) | Disabled | Compatibility-tested via H2 PostgreSQL mode; **not** runtime-tested on live PostgreSQL 17 |
| `mysql` | MySQL (`com.mysql.cj.jdbc.Driver`) | `validate` | Enabled (`mysql`) | Disabled | Config & verifier unit-tested; **not** runtime-tested on live MySQL 8 |
