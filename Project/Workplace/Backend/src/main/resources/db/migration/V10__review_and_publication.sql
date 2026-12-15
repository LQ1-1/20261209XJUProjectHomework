-- Claim and disposition change in the same transaction as the session writes.
ALTER TABLE collection_batch
    ADD observed_at DATETIME(3),
    ADD handling ENUM('NEW','WAITING','APPLIED','REJECTED','SUPERSEDED') NOT NULL DEFAULT 'NEW',
    ADD INDEX idx_batch_handling (handling,status,id);
ALTER TABLE source_verification ADD archive_timezone VARCHAR(64);
ALTER TABLE exam_session_source ADD missing_count INT NOT NULL DEFAULT 0,
    ADD INDEX idx_verified_sessions (verification_id,session_id);
ALTER TABLE source_plan
    ADD missing_percent INT, ADD missing_minimum INT, ADD missing_absolute INT,
    ADD CHECK (missing_percent BETWEEN 1 AND 100 AND missing_minimum>0 AND missing_absolute>0);
INSERT INTO system_setting(setting_key,setting_value) VALUES
    ('review.missing_percent','30'), ('review.missing_minimum','5'), ('review.missing_absolute','100');

CREATE TABLE review_task (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    kind ENUM('FIRST_BATCH','BULK_MISSING','ANOMALY','CONFLICT','MISSING','MANUAL_CHECK') NOT NULL,
    subject_key CHAR(64) CHARACTER SET ascii NOT NULL,
    content_hash CHAR(64) CHARACTER SET ascii NOT NULL,
    verification_id BIGINT,
    batch_id BIGINT,
    staging_id BIGINT,
    session_id BIGINT,
    business_version BIGINT NOT NULL,
    reason VARCHAR(256) NOT NULL,
    status ENUM('PENDING','COMPLETED','CANCELLED') NOT NULL DEFAULT 'PENDING',
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    resolved_by BIGINT,
    resolved_at DATETIME(3),
    result VARCHAR(64),
    pending_key CHAR(64) CHARACTER SET ascii GENERATED ALWAYS AS
        (IF(status='PENDING',subject_key,NULL)) STORED UNIQUE,
    INDEX idx_task_pool (status,kind,updated_at),
    INDEX idx_review_history (subject_key,id),
    INDEX idx_review_batch (batch_id),
    INDEX idx_review_session (session_id,status),
    INDEX idx_review_scope (verification_id,status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- A missing source is suspended independently. Other approved citations may still support the session.
CREATE OR REPLACE VIEW public_citation AS
SELECT c.session_id, c.source_id, c.last_verified_at
FROM exam_session_source c
JOIN exam_session s ON s.id=c.session_id
LEFT JOIN collection_scope a ON a.country_id=s.country_id AND a.type_id=s.type_id
LEFT JOIN source_plan p ON p.scope_id=a.id AND p.source_id=c.source_id
LEFT JOIN source_permission r ON r.id=p.live_permission_id AND r.plan_id=p.id
LEFT JOIN source_verification v ON v.id=c.verification_id AND v.source_id=c.source_id
    AND v.country_id=s.country_id AND v.parser_config_hash=p.live_hash
WHERE c.missing_count < 3 AND (a.id IS NULL OR (a.enabled AND (a.recheck_after IS NULL OR c.last_verified_at >= a.recheck_after)))
  AND ((s.entry_type='MANUAL' AND c.verification_id IS NULL)
    OR (p.enabled AND v.state='APPROVED' AND r.allow_display AND r.revoked_at IS NULL
        AND (r.expires_at IS NULL OR r.expires_at > UTC_TIMESTAMP(3))));
CREATE OR REPLACE VIEW reviewable_batch AS
SELECT b.* FROM collection_batch b JOIN collection_task t ON t.id=b.task_id
WHERE b.complete AND b.status='READY' AND t.status='SUCCESS' AND t.purpose='COLLECTION'
  AND t.plan_id=b.plan_id AND t.config_hash=b.parser_config_hash;
