-- AI Rezeption 验收前置数据（仅用于独立空库 examtracker_acceptance，不要对生产库或共享联调库执行）。
--
-- 用法（先备份；脚本会清空下列业务表后重建固定样例）：
--   mysql --default-character-set=utf8mb4 -u root -p examtracker_acceptance < acceptance/seed.sql
--
-- 数据范围保持 V12 生产口径：仅中国以外（DE/AT/CH/FR/GB/CA）的 Goethe-Zertifikat。
-- 不修改 supported_scope、国家启用状态或任何生产视图；上海雅思仅作为范围边界公开目录校验。
--
-- 相对日期在“运行 seed.sql 时的北京时间”生成：
--   NEXT_WEEK  = 下周一至下周日（周一开始）
--   NEXT_MONTH = 下一个自然月 1 日至月末
-- 用例中的相对日期数量（德国 B1 下周 2、下月 2、柏林下周 1、德国报名开放下月 2 等）：
--   * 下周 2 条固定为柏林 3001（下周一）与慕尼黑 3009（下周三）；
--   * 下月考试共 2 条：柏林、慕尼黑各 1 条。3001/3009 若本身落在下个月（月末跨月），
--     对应城市的 3002/3010 就移到下个月之后；否则 3002/3010 放在下个月。
--     这样任何日期运行，柏林下月 1 条、德国下月 2 条，且下周仍为 2 条；
--   * 报名窗口 3002/3010/3013 始终落在下个月，因此报名开放下月 2 条、柏林 B2 1 条不受影响。
-- 固定历史区间用例（2020-01-01..2020-01-31）与此无关。
--
-- 固定 ID 约定（便于报告核对）：
--   城市    1001 柏林 DE / 1002 慕尼黑 DE / 1003 维也纳 AT / 1004 苏黎世 CH
--           1005 伦敦 GB / 1006 伦敦 CA
--   考点    2001 Goethe-Institut Berlin / 2002 Goethe-Institut München
--           2003 Goethe-Institut Wien / 2004 Goethe-Institut Zürich / 2005 Goethe-Institut London
--   来源    4001 https://example.org/schedule
--   场次    3001-3008 柏林 B1（含下周 3001、下月 3002） / 3009-3012 慕尼黑 B1（含下周 3009、下月 3010）
--           3013 柏林 B2（下月开放报名） / 3020 维也纳 B1 / 3030 伦敦 B1
--   关联    5001 苏黎世 B1：https://example.org/zurich-association
--   报名窗口：3002、3010（德国 B1 下月开放，共 2 条）；3013（柏林 B2 下月开放，1 条）

SET time_zone = '+08:00';
SET @today = DATE(NOW());
SET @next_week_mon = DATE_ADD(@today, INTERVAL (7 - WEEKDAY(@today)) DAY);
SET @next_week_wed = DATE_ADD(@next_week_mon, INTERVAL 2 DAY);
SET @next_month_first = DATE_ADD(LAST_DAY(@today), INTERVAL 1 DAY);
SET @next_month_last = LAST_DAY(@next_month_first);
-- 3001/3009 是否已落在下个月；若是，对应城市的 3002/3010 移出下个月，保证每城下月恰好 1 条。
SET @berlin_next_month = @next_week_mon >= @next_month_first AND @next_week_mon <= @next_month_last;
SET @munich_next_month = @next_week_wed >= @next_month_first AND @next_week_wed <= @next_month_last;

SET @de = (SELECT id FROM country WHERE code = 'DE');
SET @at = (SELECT id FROM country WHERE code = 'AT');
SET @ch = (SELECT id FROM country WHERE code = 'CH');
SET @fr = (SELECT id FROM country WHERE code = 'FR');
SET @gb = (SELECT id FROM country WHERE code = 'GB');
SET @ca = (SELECT id FROM country WHERE code = 'CA');
SET @goethe = (SELECT id FROM exam_type WHERE name = 'Goethe-Zertifikat');
SET @b1 = (SELECT id FROM exam_level WHERE name = 'B1');
SET @b2 = (SELECT id FROM exam_level WHERE name = 'B2');

-- 清空样例业务表（保留国家、考试字典、admin 与 Flyway 历史）。
DELETE FROM registration_window;
DELETE FROM exam_session_source;
DELETE FROM center_exam_association;
DELETE FROM exam_session;
DELETE FROM exam_center;
DELETE FROM city_alias;
DELETE FROM city;
DELETE FROM data_source;

INSERT INTO city (id, country_id, name_zh, name_en, name_de, name_local, timezone, enabled) VALUES
  (1001, @de, '柏林', 'Berlin', 'Berlin', 'Berlin', 'Europe/Berlin', 1),
  (1002, @de, '慕尼黑', 'Munich', 'München', 'München', 'Europe/Berlin', 1),
  (1003, @at, '维也纳', 'Vienna', 'Wien', 'Wien', 'Europe/Vienna', 1),
  (1004, @ch, '苏黎世', 'Zürich', 'Zürich', 'Zürich', 'Europe/Zurich', 1),
  (1005, @gb, '伦敦', 'London', 'London', 'London', 'Europe/London', 1),
  (1006, @ca, '伦敦', 'London', 'London', 'London', 'America/Toronto', 1);

INSERT INTO exam_center (id, city_id, center_name, official_url, timezone, enabled) VALUES
  (2001, 1001, 'Goethe-Institut Berlin', 'https://example.org/goethe-berlin', 'Europe/Berlin', 1),
  (2002, 1002, 'Goethe-Institut München', 'https://example.org/goethe-munich', 'Europe/Berlin', 1),
  (2003, 1003, 'Goethe-Institut Wien', 'https://example.org/goethe-vienna', 'Europe/Vienna', 1),
  (2004, 1004, 'Goethe-Institut Zürich', 'https://example.org/goethe-zurich', 'Europe/Zurich', 1),
  (2005, 1005, 'Goethe-Institut London', 'https://example.org/goethe-london', 'Europe/London', 1);

INSERT INTO data_source (id, source_url, enabled) VALUES
  (4001, 'https://example.org/schedule', 1);

-- 全部场次均为已发布、有效状态、尚未归档的 MANUAL 记录，并配有公开来源引用。
INSERT INTO exam_session
  (id, type_id, level_id, country_id, city_id, center_id, exam_date_start, exam_date_end,
   timezone, archive_at, status, published, entry_type, created_at, updated_at, version)
VALUES
  -- 柏林 B1（8 条：下周 1、下月 1、其他日期 6）
  (3001, @goethe, @b1, @de, 1001, 2001, @next_week_mon, NULL,
   'Europe/Berlin', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 365 DAY), 'SCHEDULED', 1, 'MANUAL', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), 0),
  (3002, @goethe, @b1, @de, 1001, 2001,
   IF(@berlin_next_month, DATE_ADD(@next_month_last, INTERVAL 40 DAY), DATE_ADD(@next_month_first, INTERVAL 19 DAY)), NULL,
   'Europe/Berlin', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 365 DAY), 'SCHEDULED', 1, 'MANUAL', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), 0),
  (3003, @goethe, @b1, @de, 1001, 2001, DATE_ADD(@next_month_last, INTERVAL 10 DAY), NULL,
   'Europe/Berlin', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 365 DAY), 'SCHEDULED', 1, 'MANUAL', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), 0),
  (3004, @goethe, @b1, @de, 1001, 2001, DATE_ADD(@next_month_last, INTERVAL 20 DAY), NULL,
   'Europe/Berlin', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 365 DAY), 'SCHEDULED', 1, 'MANUAL', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), 0),
  (3005, @goethe, @b1, @de, 1001, 2001, DATE_ADD(@next_month_last, INTERVAL 30 DAY), NULL,
   'Europe/Berlin', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 365 DAY), 'SCHEDULED', 1, 'MANUAL', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), 0),
  (3006, @goethe, @b1, @de, 1001, 2001, DATE_ADD(@next_month_last, INTERVAL 40 DAY), NULL,
   'Europe/Berlin', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 365 DAY), 'SCHEDULED', 1, 'MANUAL', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), 0),
  (3007, @goethe, @b1, @de, 1001, 2001, DATE_ADD(@next_month_last, INTERVAL 50 DAY), NULL,
   'Europe/Berlin', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 365 DAY), 'SCHEDULED', 1, 'MANUAL', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), 0),
  (3008, @goethe, @b1, @de, 1001, 2001, DATE_ADD(@next_month_last, INTERVAL 60 DAY), NULL,
   'Europe/Berlin', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 365 DAY), 'SCHEDULED', 1, 'MANUAL', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), 0),
  -- 慕尼黑 B1（4 条：下周 1、下月 1、其他日期 2）
  (3009, @goethe, @b1, @de, 1002, 2002, DATE_ADD(@next_week_mon, INTERVAL 2 DAY), NULL,
   'Europe/Berlin', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 365 DAY), 'SCHEDULED', 1, 'MANUAL', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), 0),
  (3010, @goethe, @b1, @de, 1002, 2002,
   IF(@munich_next_month, DATE_ADD(@next_month_last, INTERVAL 42 DAY), DATE_ADD(@next_month_first, INTERVAL 21 DAY)), NULL,
   'Europe/Berlin', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 365 DAY), 'SCHEDULED', 1, 'MANUAL', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), 0),
  (3011, @goethe, @b1, @de, 1002, 2002, DATE_ADD(@next_month_last, INTERVAL 15 DAY), NULL,
   'Europe/Berlin', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 365 DAY), 'SCHEDULED', 1, 'MANUAL', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), 0),
  (3012, @goethe, @b1, @de, 1002, 2002, DATE_ADD(@next_month_last, INTERVAL 25 DAY), NULL,
   'Europe/Berlin', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 365 DAY), 'SCHEDULED', 1, 'MANUAL', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), 0),
  -- 柏林 B2（1 条；下月开放报名窗口）
  (3013, @goethe, @b2, @de, 1001, 2001, DATE_ADD(@next_month_last, INTERVAL 35 DAY), NULL,
   'Europe/Berlin', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 365 DAY), 'SCHEDULED', 1, 'MANUAL', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), 0),
  -- 维也纳 B1（1 条）
  (3020, @goethe, @b1, @at, 1003, 2003, DATE_ADD(@next_month_last, INTERVAL 12 DAY), NULL,
   'Europe/Vienna', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 365 DAY), 'SCHEDULED', 1, 'MANUAL', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), 0),
  -- 伦敦（英国）B1（1 条）
  (3030, @goethe, @b1, @gb, 1005, 2005, DATE_ADD(@next_month_last, INTERVAL 18 DAY), NULL,
   'Europe/London', DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 365 DAY), 'SCHEDULED', 1, 'MANUAL', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3), 0);

-- 所有场次都有公开来源引用（entry_type=MANUAL 且 verification_id IS NULL），用于通过 visible_exam。
INSERT INTO exam_session_source (session_id, source_id, last_verified_at, missing_count)
SELECT id, 4001, UTC_TIMESTAMP(3), 0 FROM exam_session;

-- 下月开放报名的 B1 共 2 条（3002、3010），柏林 B2 共 1 条（3013）。
INSERT INTO registration_window
  (session_id, slot_key, label, opening_mode, start_date, start_time, timezone, method, address, inheritable, deleted)
VALUES
  (3002, 'opening', '公开报名', 'FIXED_DATE', DATE_ADD(@next_month_first, INTERVAL 4 DAY), NULL,
   'Europe/Berlin', 'ONLINE', 'https://example.org/register/berlin-b1', 0, 0),
  (3010, 'opening', '公开报名', 'FIXED_DATE', DATE_ADD(@next_month_first, INTERVAL 6 DAY), NULL,
   'Europe/Berlin', 'ONLINE', 'https://example.org/register/munich-b1', 0, 0),
  (3013, 'opening', '公开报名', 'FIXED_DATE', DATE_ADD(@next_month_first, INTERVAL 9 DAY), NULL,
   'Europe/Berlin', 'ONLINE', 'https://example.org/register/berlin-b2', 0, 0);

-- 瑞士没有当前场次；仅苏黎世有一条约定的 B1 关联证据（无场次，用于 NO_CURRENT_SESSIONS）。
INSERT INTO center_exam_association
  (id, center_id, type_id, level_id, source_url, verified_at, enabled)
VALUES
  (5001, 2004, @goethe, @b1, 'https://example.org/zurich-association', UTC_TIMESTAMP(3), 1);
