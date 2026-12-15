-- A plan's cadence is independent of the shared URL and host budgets.
CREATE TABLE collection_schedule (
    plan_id BIGINT PRIMARY KEY,
    next_run_at DATETIME(3),
    priority TINYINT NOT NULL DEFAULT 2,
    last_success_at DATETIME(3),
    consecutive_failures INT NOT NULL DEFAULT 0,
    paused_reason VARCHAR(48),
    FOREIGN KEY (plan_id) REFERENCES source_plan(id),
    INDEX due (next_run_at, plan_id)
) ENGINE=InnoDB;

-- Existing V7 plans have no recorded execution history. Do not backfill a poll.
INSERT INTO collection_schedule(plan_id,next_run_at,priority)
SELECT p.id, TIMESTAMPADD(DAY,s.interval_days,UTC_TIMESTAMP(3)),3
FROM source_plan p JOIN collection_scope s ON s.id=p.scope_id
WHERE p.enabled AND s.enabled;

CREATE TABLE source_request_state (
    normalized_url_hash CHAR(64) CHARACTER SET ascii PRIMARY KEY,
    last_attempt_at DATETIME(3) NOT NULL,
    last_success_at DATETIME(3),
    next_allowed_at DATETIME(3) NOT NULL,
    last_http_status SMALLINT,
    last_task_id BIGINT NOT NULL,
    accepting BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL DEFAULT 0
) ENGINE=InnoDB;

CREATE TABLE collection_host (
    host VARCHAR(253) CHARACTER SET ascii PRIMARY KEY,
    running_task_id BIGINT,
    next_allowed_at DATETIME(3) NOT NULL
) ENGINE=InnoDB;

-- One consumer per plan and purpose. A single request_id can serve several consumers.
CREATE TABLE collection_task (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    plan_id BIGINT NOT NULL,
    purpose ENUM('ONLINE_TEST','COLLECTION') NOT NULL,
    plan_version BIGINT NOT NULL,
    scope_version BIGINT NOT NULL,
    config_hash CHAR(64) CHARACTER SET ascii NOT NULL,
    permission_id BIGINT NOT NULL,
    normalized_url_hash CHAR(64) CHARACTER SET ascii NOT NULL,
    host VARCHAR(253) CHARACTER SET ascii NOT NULL,
    priority TINYINT NOT NULL,
    scheduled_at DATETIME(3) NOT NULL,
    status ENUM('PENDING','RUNNING','SUCCESS','FAILED','CANCELLED','SKIPPED','INTERRUPTED') NOT NULL DEFAULT 'PENDING',
    phase ENUM('INITIALIZING','FETCHING','PARSING','STAGING','VALIDATING','PUBLISHING','FINISHED') NOT NULL DEFAULT 'INITIALIZING',
    request_id BIGINT,
    reason VARCHAR(48),
    finished_at DATETIME(3),
    active_slot TINYINT GENERATED ALWAYS AS (IF(status IN ('PENDING','RUNNING'),1,NULL)) STORED,
    UNIQUE (plan_id,purpose,active_slot),
    INDEX ready (status,scheduled_at,priority),
    INDEX participants (normalized_url_hash,status),
    INDEX inflight (request_id,status),
    FOREIGN KEY (plan_id) REFERENCES source_plan(id),
    CHECK (priority BETWEEN 1 AND 3)
) ENGINE=InnoDB;
