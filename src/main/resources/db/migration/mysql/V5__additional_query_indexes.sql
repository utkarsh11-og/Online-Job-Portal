-- V5__additional_query_indexes.sql (MySQL 8+)
-- Non-redundant indexes for role grouping, admin approval queue, application status aggregation, and activity breakdown.

CREATE INDEX idx_users_role
    ON users (role);

CREATE INDEX idx_job_listings_approval_created
    ON job_listings (approval_status, created_at);

CREATE INDEX idx_applications_status
    ON applications (status);

CREATE INDEX idx_activity_logs_action_timestamp
    ON activity_logs (action, timestamp);
