CREATE TABLE center_exam_association (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    center_id BIGINT NOT NULL,
    type_id BIGINT NOT NULL,
    level_id BIGINT,
    source_url VARCHAR(1024) NOT NULL,
    verified_at DATETIME(3) NOT NULL,
    enabled BOOLEAN NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    created_by BIGINT,
    updated_by BIGINT,
    version BIGINT NOT NULL DEFAULT 0,
    active_level BIGINT GENERATED ALWAYS AS (IF(enabled, COALESCE(level_id, 0), NULL)) STORED,
    UNIQUE (center_id, type_id, active_level),
    FOREIGN KEY (center_id) REFERENCES exam_center(id),
    FOREIGN KEY (type_id) REFERENCES exam_type(id),
    FOREIGN KEY (level_id) REFERENCES exam_level(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
