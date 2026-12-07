-- V4__performance_indexes.sql (PostgreSQL)
-- Indexes supporting DM-03 safe-deletion reference checks, DM-04 daily-limit queries, and feed lookups.

CREATE INDEX IF NOT EXISTS idx_applications_seeker_applied_at
    ON applications (job_seeker_id, applied_at);

CREATE INDEX IF NOT EXISTS idx_applications_job_listing_id
    ON applications (job_listing_id);

CREATE INDEX IF NOT EXISTS idx_job_listings_employer_id
    ON job_listings (employer_id);

CREATE INDEX IF NOT EXISTS idx_job_listings_status_approval_created
    ON job_listings (status, approval_status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_messages_sender_receiver_sent
    ON messages (sender_id, receiver_id, sent_at);

CREATE INDEX IF NOT EXISTS idx_messages_receiver_sent
    ON messages (receiver_id, sent_at DESC);

CREATE INDEX IF NOT EXISTS idx_messages_job_listing_id
    ON messages (job_listing_id);

CREATE INDEX IF NOT EXISTS idx_uploaded_files_owner_id
    ON uploaded_files (owner_id);

CREATE INDEX IF NOT EXISTS idx_activity_logs_timestamp
    ON activity_logs (timestamp DESC);
