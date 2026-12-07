-- V2__uploaded_files.sql (MySQL 8+)
-- Adds uploaded_files metadata table.

CREATE TABLE IF NOT EXISTS uploaded_files (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    stored_file_name VARCHAR(255) NOT NULL,
    original_file_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(255) NOT NULL,
    file_size BIGINT NOT NULL,
    owner_id BIGINT NOT NULL,
    uploaded_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_uploaded_files_stored_name UNIQUE (stored_file_name),
    CONSTRAINT fk_uploaded_files_owner FOREIGN KEY (owner_id) REFERENCES users (id)
) ENGINE=InnoDB;
