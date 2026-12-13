CREATE TABLE system_setting (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    setting_key VARCHAR(100) NOT NULL UNIQUE,
    setting_value VARCHAR(255) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    version BIGINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO system_setting (setting_key, setting_value) VALUES
    ('collection.default_interval_days', '7'),
    ('collection.concurrency', '3'),
    ('collection.queue_capacity', '100'),
    ('collection.scan_seconds', '60'),
    ('collection.domain_interval_seconds', '10'),
    ('review.manual_interval_days', '30'),
    ('admin.display_timezone', 'Asia/Shanghai');
