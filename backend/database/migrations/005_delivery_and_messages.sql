ALTER TABLE messages ADD COLUMN edited_at DATETIME(3) NULL;
ALTER TABLE messages ADD COLUMN deleted_at DATETIME(3) NULL;
CREATE TABLE IF NOT EXISTS notification_jobs (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 dedupe_key VARCHAR(150) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
 kind VARCHAR(30) NOT NULL,
 resource_id BIGINT NOT NULL,
 payload JSON NULL,
 attempts INT NOT NULL DEFAULT 0,
 available_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 locked_at DATETIME(3) NULL,
 lock_token CHAR(36) NULL,
 delivered_at DATETIME(3) NULL,
 last_error VARCHAR(100) NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 INDEX idx_job_ready (delivered_at, available_at)
) ENGINE=InnoDB;
