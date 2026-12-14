-- An existing citation never creates a collection scope or a grant.
CREATE TABLE collection_scope (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    country_id BIGINT NOT NULL,
    type_id BIGINT NOT NULL,
    interval_days INT NOT NULL DEFAULT 7,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    recheck_after DATETIME(3),
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    created_by BIGINT NOT NULL,
    updated_by BIGINT NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (country_id, type_id),
    FOREIGN KEY (country_id) REFERENCES country(id),
    FOREIGN KEY (type_id) REFERENCES exam_type(id),
    CHECK (interval_days > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- One independent binding per citation and country/exam combination.
CREATE TABLE source_plan (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    scope_id BIGINT NOT NULL,
    source_id BIGINT NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    config_snapshot JSON,
    draft_config JSON,
    draft_by BIGINT,
    draft_at DATETIME(3),
    ignored_version INT,
    live_permission_id BIGINT,
    live_hash CHAR(64) CHARACTER SET ascii,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    created_by BIGINT NOT NULL,
    updated_by BIGINT NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (scope_id,source_id),
    FOREIGN KEY (scope_id) REFERENCES collection_scope(id),
    FOREIGN KEY (source_id) REFERENCES data_source(id),
    CHECK (NOT enabled OR (config_snapshot IS NOT NULL AND live_hash IS NOT NULL AND live_permission_id IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE source_permission (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    plan_id BIGINT NOT NULL,
    target_hash CHAR(64) CHARACTER SET ascii NOT NULL,
    allow_access BOOLEAN NOT NULL,
    allow_extract BOOLEAN NOT NULL,
    allow_storage BOOLEAN NOT NULL,
    allow_display BOOLEAN NOT NULL,
    evidence VARCHAR(2000) NOT NULL,
    restrictions VARCHAR(2000) NOT NULL,
    minimum_days INT NOT NULL,
    expires_at DATETIME(3),
    reviewed_by BIGINT NOT NULL,
    reviewed_at DATETIME(3) NOT NULL,
    revoked_at DATETIME(3),
    FOREIGN KEY (plan_id) REFERENCES source_plan(id),
    CHECK (minimum_days >= 1),
    INDEX idx_plan_permission (plan_id, target_hash)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE source_plan ADD FOREIGN KEY (live_permission_id) REFERENCES source_permission(id);

CREATE TABLE source_verification (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    source_id BIGINT NOT NULL,
    country_id BIGINT NOT NULL,
    parser_config_hash CHAR(64) CHARACTER SET ascii NOT NULL,
    state ENUM('PENDING_FIRST_RECORD','PENDING_REVIEW','APPROVED') NOT NULL,
    created_at DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (source_id,country_id,parser_config_hash),
    FOREIGN KEY (source_id) REFERENCES data_source(id),
    FOREIGN KEY (country_id) REFERENCES country(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- B08 must bind an automatic citation to the actual reviewed configuration.
ALTER TABLE exam_session_source ADD COLUMN verification_id BIGINT,
    ADD FOREIGN KEY (verification_id) REFERENCES source_verification(id);

CREATE VIEW public_citation AS
SELECT c.session_id, c.source_id, c.last_verified_at
FROM exam_session_source c
JOIN exam_session s ON s.id=c.session_id
LEFT JOIN collection_scope a ON a.country_id=s.country_id AND a.type_id=s.type_id
LEFT JOIN source_plan p ON p.scope_id=a.id AND p.source_id=c.source_id
LEFT JOIN source_permission r ON r.id=p.live_permission_id AND r.plan_id=p.id
LEFT JOIN source_verification v ON v.id=c.verification_id AND v.source_id=c.source_id
    AND v.country_id=s.country_id AND v.parser_config_hash=p.live_hash
WHERE (a.id IS NULL OR (a.enabled AND (a.recheck_after IS NULL OR c.last_verified_at >= a.recheck_after)))
  AND ((s.entry_type='MANUAL' AND c.verification_id IS NULL)
    OR (p.enabled AND v.state='APPROVED' AND r.allow_display AND r.revoked_at IS NULL
        AND (r.expires_at IS NULL OR r.expires_at > UTC_TIMESTAMP(3))));

CREATE OR REPLACE ALGORITHM=TEMPTABLE VIEW visible_exam AS
SELECT s.*, t.brand_id, t.language_id, t.name AS exam_name, b.name AS brand_name,
       l.code AS language_code, g.name AS level_name, n.code AS country_code,
       c.name_en AS city_name, e.center_name
FROM exam_session s
JOIN exam_type t ON t.id = s.type_id AND t.enabled
JOIN exam_brand b ON b.id = t.brand_id AND b.enabled
JOIN exam_language l ON l.id = t.language_id AND l.enabled
JOIN country n ON n.id = s.country_id AND n.enabled
LEFT JOIN exam_level g ON g.id = s.level_id
LEFT JOIN city c ON c.id = s.city_id
LEFT JOIN exam_center e ON e.id = s.center_id
WHERE s.published
  AND (s.level_id IS NULL OR g.enabled)
  AND (s.city_id IS NULL OR c.enabled)
  AND (s.center_id IS NULL OR e.enabled)
  AND EXISTS (SELECT 1 FROM public_citation src WHERE src.session_id = s.id);
