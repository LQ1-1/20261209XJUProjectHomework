CREATE TABLE admin_account (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    role ENUM('ADMIN','SUPER_ADMIN') NOT NULL,
    super_slot TINYINT GENERATED ALWAYS AS (IF(role = 'SUPER_ADMIN', 1, NULL)) STORED UNIQUE,
    enabled BOOLEAN NOT NULL,
    must_change_password BOOLEAN NOT NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    created_by BIGINT,
    updated_by BIGINT,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT super_enabled CHECK (role <> 'SUPER_ADMIN' OR enabled = TRUE)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE operation_log (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    actor_id BIGINT,
    action VARCHAR(64) NOT NULL,
    target_id BIGINT,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_operation_time (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
