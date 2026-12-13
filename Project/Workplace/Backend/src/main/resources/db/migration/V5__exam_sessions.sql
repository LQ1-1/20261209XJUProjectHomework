CREATE TABLE exam_session (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    type_id BIGINT NOT NULL,
    level_id BIGINT,
    country_id BIGINT NOT NULL,
    city_id BIGINT,
    center_id BIGINT,
    parent_session_id BIGINT,
    exam_date_start DATE NOT NULL,
    exam_date_end DATE,
    timezone VARCHAR(64) NOT NULL,
    archive_at DATETIME(3) NOT NULL,
    status ENUM('SCHEDULED','POSTPONED','CANCELLED','RESCHEDULED') NOT NULL,
    published BOOLEAN NOT NULL,
    entry_type ENUM('MANUAL','AUTOMATIC') NOT NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    created_by BIGINT,
    updated_by BIGINT,
    version BIGINT NOT NULL DEFAULT 0,
    FOREIGN KEY (type_id) REFERENCES exam_type(id),
    FOREIGN KEY (level_id) REFERENCES exam_level(id),
    FOREIGN KEY (country_id) REFERENCES country(id),
    FOREIGN KEY (city_id) REFERENCES city(id),
    FOREIGN KEY (center_id) REFERENCES exam_center(id),
    FOREIGN KEY (parent_session_id) REFERENCES exam_session(id),
    CHECK (exam_date_end IS NULL OR exam_date_end > exam_date_start),
    CHECK (center_id IS NULL OR city_id IS NOT NULL),
    INDEX idx_session_dates (published, exam_date_start, id),
    INDEX idx_session_archive (archive_at),
    INDEX idx_session_match (type_id, country_id, exam_date_start, city_id, center_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE registration_window (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id BIGINT NOT NULL,
    slot_key VARCHAR(64) NOT NULL,
    label VARCHAR(128) NOT NULL,
    opening_mode ENUM('FIXED_DATE','NOT_ANNOUNCED','ROLLING','ALREADY_OPEN','CONTACT_CENTER','UNKNOWN') NOT NULL,
    start_date DATE,
    start_time TIME,
    timezone VARCHAR(64),
    method ENUM('ONLINE','EMAIL','IN_PERSON','PHONE','POSTAL','OTHER','UNKNOWN') NOT NULL,
    address VARCHAR(1024),
    inheritable BOOLEAN NOT NULL DEFAULT FALSE,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    active_key VARCHAR(64) GENERATED ALWAYS AS (IF(deleted, NULL, slot_key)) STORED,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (session_id, active_key),
    FOREIGN KEY (session_id) REFERENCES exam_session(id),
    CHECK ((opening_mode = 'FIXED_DATE') = (start_date IS NOT NULL)),
    CHECK (start_time IS NULL OR start_date IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

-- An official citation is not authorization to fetch that URL.
CREATE TABLE data_source (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    source_url VARCHAR(1024) NOT NULL,
    url_hash BINARY(32) GENERATED ALWAYS AS (UNHEX(SHA2(source_url, 256))) STORED UNIQUE,
    enabled BOOLEAN NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE exam_session_source (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id BIGINT NOT NULL,
    source_id BIGINT NOT NULL,
    last_verified_at DATETIME(3) NOT NULL,
    UNIQUE (session_id, source_id),
    FOREIGN KEY (session_id) REFERENCES exam_session(id),
    FOREIGN KEY (source_id) REFERENCES data_source(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE exam_change_history (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    actor_id BIGINT,
    snapshot JSON NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE (session_id, version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
