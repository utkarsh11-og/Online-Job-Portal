-- V1__baseline_schema.sql (MySQL 8+)
-- Pre-DM-01 / Pre-JS-006 six-table baseline.

CREATE TABLE users (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    email VARCHAR(255) NOT NULL,
    password VARCHAR(255) NOT NULL,
    role VARCHAR(255) NOT NULL,
    headline VARCHAR(255),
    skills VARCHAR(1000),
    resume_url VARCHAR(255),
    phone VARCHAR(255),
    created_at DATETIME(6),
    updated_at DATETIME(6),
    CONSTRAINT uk_users_email UNIQUE (email)
) ENGINE=InnoDB;

CREATE TABLE job_listings (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(255) NOT NULL,
    description VARCHAR(3000) NOT NULL,
    requirements VARCHAR(2000) NOT NULL,
    salary DOUBLE NOT NULL,
    company_name VARCHAR(255),
    location VARCHAR(255),
    job_type VARCHAR(255),
    employer_id BIGINT NOT NULL,
    status VARCHAR(255) NOT NULL,
    approval_status VARCHAR(255) NOT NULL,
    created_at DATETIME(6),
    updated_at DATETIME(6),
    CONSTRAINT fk_job_listings_employer FOREIGN KEY (employer_id) REFERENCES users (id)
) ENGINE=InnoDB;

CREATE TABLE applications (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    job_seeker_id BIGINT NOT NULL,
    job_listing_id BIGINT NOT NULL,
    resume_url VARCHAR(255),
    cover_letter VARCHAR(2000),
    status VARCHAR(255) NOT NULL,
    applied_at DATETIME(6),
    updated_at DATETIME(6),
    CONSTRAINT fk_applications_job_seeker FOREIGN KEY (job_seeker_id) REFERENCES users (id),
    CONSTRAINT fk_applications_job_listing FOREIGN KEY (job_listing_id) REFERENCES job_listings (id)
) ENGINE=InnoDB;

CREATE TABLE messages (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    sender_id BIGINT NOT NULL,
    receiver_id BIGINT NOT NULL,
    job_listing_id BIGINT,
    content VARCHAR(3000) NOT NULL,
    is_read BIT(1) NOT NULL DEFAULT 0,
    sent_at DATETIME(6),
    CONSTRAINT fk_messages_sender FOREIGN KEY (sender_id) REFERENCES users (id),
    CONSTRAINT fk_messages_receiver FOREIGN KEY (receiver_id) REFERENCES users (id),
    CONSTRAINT fk_messages_job_listing FOREIGN KEY (job_listing_id) REFERENCES job_listings (id)
) ENGINE=InnoDB;

CREATE TABLE activity_logs (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_email VARCHAR(255),
    user_role VARCHAR(255),
    action VARCHAR(255) NOT NULL,
    details VARCHAR(1000) NOT NULL,
    timestamp DATETIME(6)
) ENGINE=InnoDB;

CREATE TABLE system_settings (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    setting_key VARCHAR(255) NOT NULL,
    setting_value VARCHAR(1000) NOT NULL,
    description VARCHAR(255),
    updated_at DATETIME(6),
    CONSTRAINT uk_system_settings_key UNIQUE (setting_key)
) ENGINE=InnoDB;
