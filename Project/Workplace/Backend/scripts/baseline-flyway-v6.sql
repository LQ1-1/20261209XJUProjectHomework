-- ExamTracker / MySQL，手工执行过 V1–V6 的本地库专用。空库直接启动后端即可。
-- 先备份并停下后端。请在同一连接中运行整个文件，不要选中单条执行。
-- 此脚本只创建历史表和一条 V6 基线。已存在历史表时跳过，不修复或覆盖历史。
USE examtracker;

-- 按表核对列名及顺序，避免仅凭表的数量判断版本。
SET @et_structure_ok = 0, @et_seeds_ok = 0;
SELECT COUNT(*) = 19 INTO @et_structure_ok
FROM (
    SELECT t.table_name AS tbl, t.table_type AS kind,
           GROUP_CONCAT(c.column_name ORDER BY c.ordinal_position) AS cols
    FROM information_schema.tables t
    JOIN information_schema.columns c
      ON c.table_schema = t.table_schema AND c.table_name = t.table_name
    WHERE t.table_schema = 'examtracker'
    GROUP BY t.table_name, t.table_type
) AS actual
WHERE (kind = 'BASE TABLE' AND (tbl, cols) IN (
    ('system_setting', 'id,setting_key,setting_value,created_at,updated_at,version'),
    ('admin_account', 'id,username,password_hash,role,super_slot,enabled,must_change_password,created_at,updated_at,created_by,updated_by,version'),
    ('operation_log', 'id,actor_id,action,target_id,created_at'),
    ('country', 'id,code,name_zh,name_en,name_de,name_local,enabled,created_at,updated_at,created_by,updated_by,version'),
    ('city', 'id,country_id,name_zh,name_en,name_de,name_local,timezone,enabled,created_at,updated_at,created_by,updated_by,version'),
    ('city_alias', 'id,city_id,alias_name,created_at,updated_at,created_by,updated_by,version'),
    ('exam_center', 'id,city_id,center_name,official_url,timezone,enabled,created_at,updated_at,created_by,updated_by,version'),
    ('exam_language', 'id,code,name_zh,name_en,name_de,name_local,enabled,created_at,updated_at,created_by,updated_by,version'),
    ('exam_brand', 'id,name,enabled,created_at,updated_at,created_by,updated_by,version'),
    ('exam_level', 'id,name,enabled,created_at,updated_at,created_by,updated_by,version'),
    ('exam_type', 'id,brand_id,language_id,name,enabled,created_at,updated_at,created_by,updated_by,version'),
    ('exam_type_level', 'id,type_id,level_id'),
    ('exam_session', 'id,type_id,level_id,country_id,city_id,center_id,parent_session_id,exam_date_start,exam_date_end,timezone,archive_at,status,published,entry_type,created_at,updated_at,created_by,updated_by,version'),
    ('registration_window', 'id,session_id,slot_key,label,opening_mode,start_date,start_time,timezone,method,address,inheritable,deleted,active_key,version'),
    ('data_source', 'id,source_url,url_hash,enabled'),
    ('exam_session_source', 'id,session_id,source_id,last_verified_at'),
    ('exam_change_history', 'id,session_id,version,actor_id,snapshot,created_at')
)) OR (kind = 'VIEW' AND (tbl, cols) IN (
    ('visible_exam', 'id,type_id,level_id,country_id,city_id,center_id,parent_session_id,exam_date_start,exam_date_end,timezone,archive_at,status,published,entry_type,created_at,updated_at,created_by,updated_by,version,brand_id,language_id,exam_name,brand_name,language_code,level_name,country_code,city_name,center_name'),
    ('effective_window', 'target_id,id,session_id,slot_key,label,opening_mode,start_date,start_time,timezone,method,address,inheritable,deleted,active_key,version')
));

SET @et_has_history = EXISTS (
    SELECT 1 FROM information_schema.tables
    WHERE table_schema = 'examtracker' AND table_name = 'flyway_schema_history'
);

-- 表或视图缺失时，不引用尚未创建的字典。
SET @et_check = IF(DATABASE() = 'examtracker' AND NOT @et_has_history AND @et_structure_ok,
    'SELECT (SELECT COUNT(*) FROM examtracker.system_setting) >= 7
        AND (SELECT COUNT(*) FROM examtracker.country) >= 249
        AND (SELECT COUNT(*) FROM examtracker.exam_language) >= 184
        AND (SELECT COUNT(*) FROM examtracker.exam_brand) >= 6
        AND (SELECT COUNT(*) FROM examtracker.exam_level) >= 6
        AND (SELECT COUNT(*) FROM examtracker.exam_type) >= 3
        AND (SELECT COUNT(*) FROM examtracker.exam_type_level) >= 6
        INTO @et_seeds_ok',
    'SET @et_seeds_ok = 0');
PREPARE et_check FROM @et_check;
EXECUTE et_check;
DEALLOCATE PREPARE et_check;

-- 对应 Flyway 12.4.0 MySQL 的基线格式。建表、索引和基线写入在同一条 DDL 中完成。
-- 不将手工导入伪装成六次由 Flyway 执行的 SQL 迁移。
SET @et_sql = CASE
    WHEN @et_has_history THEN 'SELECT ''SKIPPED_HISTORY_EXISTS'' AS result'
    WHEN DATABASE() <=> 'examtracker' AND @et_structure_ok AND @et_seeds_ok THEN
    'CREATE TABLE examtracker.flyway_schema_history (
        installed_rank INT NOT NULL PRIMARY KEY,
        version VARCHAR(50),
        description VARCHAR(200) NOT NULL,
        type VARCHAR(20) NOT NULL,
        script VARCHAR(1000) NOT NULL,
        checksum INT,
        installed_by VARCHAR(100) NOT NULL,
        installed_on TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
        execution_time INT NOT NULL,
        success BOOL NOT NULL,
        INDEX flyway_schema_history_s_idx (success)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
    AS SELECT 1 AS installed_rank, ''6'' AS version,
              ''<< Flyway Baseline >>'' AS description, ''BASELINE'' AS type,
              ''<< Flyway Baseline >>'' AS script, NULL AS checksum,
              SUBSTRING_INDEX(CURRENT_USER(), ''@'', 1) AS installed_by,
              CURRENT_TIMESTAMP AS installed_on, 0 AS execution_time, TRUE AS success'
    ELSE 'SELECT ''STOP_CHECK_V1_TO_V6'' AS result'
END;
PREPARE et_baseline FROM @et_sql;
EXECUTE et_baseline;
DEALLOCATE PREPARE et_baseline;

SET @et_verify = IF(EXISTS (
    SELECT 1 FROM information_schema.tables
    WHERE table_schema = 'examtracker' AND table_name = 'flyway_schema_history'
), 'SELECT installed_rank, version, type, description, success
    FROM examtracker.flyway_schema_history ORDER BY installed_rank',
   'SELECT @et_structure_ok AS structure_ok, @et_seeds_ok AS seeds_ok');
PREPARE et_verify FROM @et_verify;
EXECUTE et_verify;
DEALLOCATE PREPARE et_verify;
