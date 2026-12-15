-- A batch belongs to one authorized task. No response bodies or raw row dumps.
CREATE TABLE collection_batch (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    task_id BIGINT NOT NULL UNIQUE,
    plan_id BIGINT NOT NULL,
    source_id BIGINT NOT NULL,
    country_id BIGINT NOT NULL,
    type_id BIGINT NOT NULL,
    parser_config_hash CHAR(64) CHARACTER SET ascii NOT NULL,
    status ENUM('STAGING','READY','QUARANTINED') NOT NULL DEFAULT 'STAGING',
    complete BOOLEAN NOT NULL DEFAULT FALSE,
    record_count INT NOT NULL,
    valid_count INT NOT NULL,
    issue_count INT NOT NULL,
    reason VARCHAR(64),
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    FOREIGN KEY (task_id) REFERENCES collection_task(id),
    FOREIGN KEY (plan_id) REFERENCES source_plan(id),
    FOREIGN KEY (source_id) REFERENCES data_source(id),
    FOREIGN KEY (country_id) REFERENCES country(id),
    FOREIGN KEY (type_id) REFERENCES exam_type(id),
    CHECK (record_count=valid_count+issue_count AND valid_count>=0 AND issue_count>=0),
    CHECK ((status='READY')=complete),
    INDEX idx_batch_scope (source_id,country_id,parser_config_hash,status,id),
    INDEX idx_batch_cleanup (status,updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE exam_staging (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    batch_id BIGINT NOT NULL,
    row_number_in_batch INT NOT NULL,
    exam_name VARCHAR(200) NOT NULL,
    exam_date_start DATE,
    exam_date_end DATE,
    city_name VARCHAR(128),
    normalized_data JSON NOT NULL,
    validation_status ENUM('VALID','REVIEW_REQUIRED') NOT NULL,
    issues JSON NOT NULL,
    created_at DATETIME(3) NOT NULL,
    FOREIGN KEY (batch_id) REFERENCES collection_batch(id),
    UNIQUE (batch_id,row_number_in_batch),
    INDEX idx_staging_review (batch_id,validation_status,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Downstream review must additionally recheck the live permission and configuration.
CREATE VIEW reviewable_batch AS
SELECT b.* FROM collection_batch b JOIN collection_task t ON t.id=b.task_id
WHERE b.complete AND b.status='READY' AND t.status='SUCCESS' AND t.purpose='COLLECTION'
  AND t.plan_id=b.plan_id AND t.config_hash=b.parser_config_hash;
