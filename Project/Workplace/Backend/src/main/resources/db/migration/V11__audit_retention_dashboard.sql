ALTER TABLE operation_log
    ADD category ENUM('OPERATION','LOGIN') NOT NULL DEFAULT 'OPERATION',
    ADD status ENUM('SUCCESS','FAILED') NOT NULL DEFAULT 'SUCCESS',
    ADD INDEX idx_operation_actor (actor_id,created_at),
    ADD INDEX idx_operation_filter (category,status,created_at);

CREATE TABLE scheduled_task_log (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    action VARCHAR(64) NOT NULL,
    status ENUM('SUCCESS','FAILED') NOT NULL,
    actor_id BIGINT,
    affected BIGINT NOT NULL,
    details JSON,
    created_at DATETIME(3) NOT NULL,
    INDEX idx_job_time (created_at),
    INDEX idx_job_filter (action,status,created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Project the terminal task state once. Recovery can still correct an interrupted task.
ALTER TABLE collection_task
    ADD actor_id BIGINT,
    ADD http_status SMALLINT,
    ADD log_retired BOOLEAN NOT NULL DEFAULT FALSE,
    ADD INDEX idx_task_finished (log_retired,finished_at),
    ADD INDEX idx_task_actor (actor_id,finished_at);
CREATE VIEW collection_log AS
SELECT id,plan_id,actor_id,purpose,status,phase,reason,http_status,request_id,finished_at AS created_at
FROM collection_task WHERE finished_at IS NOT NULL AND active_slot IS NULL AND NOT log_retired;

CREATE VIEW audit_event AS
SELECT id,category,action,status,actor_id,target_id,NULL AS request_id,NULL AS http_status,
       NULL AS phase,NULL AS reason,NULL AS affected,NULL AS details,created_at FROM operation_log
UNION ALL
SELECT id,'COLLECTION',purpose,status,actor_id,plan_id,request_id,http_status,phase,reason,NULL,NULL,created_at
FROM collection_log
UNION ALL
SELECT id,'SCHEDULE',action,status,actor_id,NULL,NULL,NULL,NULL,NULL,affected,CAST(details AS CHAR),created_at
FROM scheduled_task_log;

ALTER TABLE source_plan ADD staging_limit_days INT, ADD CHECK (staging_limit_days > 0);
ALTER TABLE collection_batch
    ADD removed_rows INT NOT NULL DEFAULT 0,
    ADD purged_at DATETIME(3),
    ADD INDEX idx_purge (purged_at,updated_at);
ALTER TABLE review_task ADD INDEX idx_review_retention (batch_id,status,resolved_at);

CREATE TABLE retention_policy (
    id BIGINT PRIMARY KEY,
    published_days INT NOT NULL DEFAULT 7,
    rejected_days INT NOT NULL DEFAULT 30,
    batch_days INT NOT NULL DEFAULT 180,
    collection_days INT NOT NULL DEFAULT 180,
    schedule_days INT NOT NULL DEFAULT 90,
    login_days INT NOT NULL DEFAULT 180,
    operation_days INT NOT NULL DEFAULT 365,
    application_days INT NOT NULL DEFAULT 30,
    error_days INT NOT NULL DEFAULT 90,
    schedule_zone VARCHAR(64) NOT NULL DEFAULT 'Asia/Shanghai',
    last_cleanup_date DATE,
    updated_by BIGINT,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    version BIGINT NOT NULL DEFAULT 0,
    CHECK (id=1 AND published_days>0 AND rejected_days>0 AND batch_days>=GREATEST(published_days,rejected_days)
           AND collection_days>0 AND schedule_days>0 AND login_days>0 AND operation_days>0
           AND application_days>0 AND error_days>0)
) ENGINE=InnoDB;
INSERT INTO retention_policy(id) VALUES(1);

-- Counts and drill-downs share the same eligibility rules.
CREATE VIEW active_scope AS
SELECT a.id,a.country_id,a.type_id,t.brand_id FROM collection_scope a
JOIN country c ON c.id=a.country_id AND c.enabled
JOIN exam_type t ON t.id=a.type_id AND t.enabled
JOIN exam_brand b ON b.id=t.brand_id AND b.enabled
JOIN exam_language l ON l.id=t.language_id AND l.enabled
WHERE a.enabled;

CREATE OR REPLACE VIEW reviewable_batch AS
SELECT b.* FROM collection_batch b JOIN collection_task t ON t.id=b.task_id
WHERE b.complete AND b.status='READY' AND b.purged_at IS NULL AND t.status='SUCCESS' AND t.purpose='COLLECTION'
  AND t.plan_id=b.plan_id AND t.config_hash=b.parser_config_hash;
