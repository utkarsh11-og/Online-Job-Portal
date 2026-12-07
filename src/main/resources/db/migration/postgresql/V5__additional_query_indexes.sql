-- V5__additional_query_indexes.sql (PostgreSQL)
-- Non-redundant indexes for role grouping, admin approval queue, application status aggregation, and activity breakdown.

CREATE INDEX IF NOT EXISTS idx_users_role
    ON users (role);

CREATE INDEX IF NOT EXISTS idx_job_listings_approval_created
    ON job_listings (approval_status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_applications_status
    ON applications (status);

CREATE INDEX IF NOT EXISTS idx_activity_logs_action_timestamp
    ON activity_logs (action, timestamp);
