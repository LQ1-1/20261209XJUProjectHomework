-- Bind rollout to stable IDs, not editable display names.
CREATE TABLE supported_exam_type (
    type_id BIGINT PRIMARY KEY,
    FOREIGN KEY (type_id) REFERENCES exam_type(id)
);
INSERT INTO supported_exam_type
SELECT t.id FROM exam_type t JOIN exam_brand b ON b.id=t.brand_id
JOIN exam_language l ON l.id=t.language_id
WHERE b.name='Goethe' AND t.name='Goethe-Zertifikat' AND l.code='de';

CREATE VIEW supported_scope AS
SELECT c.id AS country_id, t.type_id FROM country c CROSS JOIN supported_exam_type t
WHERE c.code <> 'CN';

CREATE TABLE source_submission (
    source_id BIGINT PRIMARY KEY,
    submitted_by BIGINT NOT NULL,
    submitted_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY (source_id) REFERENCES data_source(id),
    FOREIGN KEY (submitted_by) REFERENCES admin_account(id)
);

CREATE OR REPLACE ALGORITHM=TEMPTABLE VIEW visible_exam AS
SELECT s.*, t.brand_id, t.language_id, t.name AS exam_name, b.name AS brand_name,
       l.code AS language_code, g.name AS level_name, n.code AS country_code,
       c.name_en AS city_name, e.center_name
FROM exam_session s
JOIN supported_scope allowed ON allowed.country_id=s.country_id AND allowed.type_id=s.type_id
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

CREATE OR REPLACE VIEW active_scope AS
SELECT a.id,a.country_id,a.type_id,t.brand_id FROM collection_scope a
JOIN supported_scope allowed ON allowed.country_id=a.country_id AND allowed.type_id=a.type_id
JOIN country c ON c.id=a.country_id AND c.enabled
JOIN exam_type t ON t.id=a.type_id AND t.enabled
JOIN exam_brand b ON b.id=t.brand_id AND b.enabled
JOIN exam_language l ON l.id=t.language_id AND l.enabled
WHERE a.enabled;

-- Show one summary per task, including batches that cover multiple dates.
CREATE VIEW supported_review AS
SELECT r.*, CONCAT_WS(' · ',t.name,n.code,COALESCE(st.city_name,c.name_en),
                       COALESCE(st.exam_date_start,s.exam_date_start)) AS summary
FROM review_task r
LEFT JOIN exam_session s ON s.id=r.session_id
LEFT JOIN collection_batch b ON b.id=r.batch_id
LEFT JOIN exam_staging st ON st.id=r.staging_id
LEFT JOIN city c ON c.id=s.city_id
JOIN supported_scope a ON a.country_id=COALESCE(b.country_id,s.country_id)
                     AND a.type_id=COALESCE(b.type_id,s.type_id)
JOIN exam_type t ON t.id=a.type_id
JOIN country n ON n.id=a.country_id;
