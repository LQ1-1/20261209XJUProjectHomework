-- Materialize this eligibility boundary so nested inheritance joins do not expand repeatedly.
-- Only eligible rows can contribute windows or suppress a parent card.
CREATE ALGORITHM=TEMPTABLE VIEW visible_exam AS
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
  AND EXISTS (SELECT 1 FROM exam_session_source src WHERE src.session_id = s.id);

-- A nearer definition shadows the entire channel, including its inheritance flag.
CREATE VIEW effective_window AS
SELECT w.session_id AS target_id, w.* FROM registration_window w WHERE NOT w.deleted
UNION ALL
SELECT s.id AS target_id, w.*
FROM exam_session s
JOIN visible_exam p ON p.id = s.parent_session_id
JOIN registration_window w ON w.session_id = p.id AND NOT w.deleted AND w.inheritable
WHERE NOT EXISTS (SELECT 1 FROM registration_window own
                  WHERE own.session_id = s.id AND own.active_key = w.slot_key)
UNION ALL
SELECT s.id AS target_id, w.*
FROM exam_session s
JOIN visible_exam p ON p.id = s.parent_session_id
JOIN visible_exam grand ON grand.id = p.parent_session_id
JOIN registration_window w ON w.session_id = grand.id AND NOT w.deleted AND w.inheritable
WHERE NOT EXISTS (SELECT 1 FROM registration_window own
                  WHERE own.session_id IN (s.id, p.id) AND own.active_key = w.slot_key);
