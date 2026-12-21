package com.examtracker.exam.session;

import java.util.List;
import java.util.Map;
import static com.examtracker.exam.session.Search.Scope.*;

public final class SearchSql {
    private SearchSql() {}

    enum Dimension {
        LANGUAGE("language_id", "languageIds"), BRAND("brand_id", "brandIds"),
        TYPE("type_id", "typeIds"), LEVEL("level_id", "levelIds"),
        COUNTRY("country_id", "countryIds"), CITY("city_id", "cityIds"),
        CENTER("center_id", "centerIds"), STATUS("status", "statuses");
        final String column;
        final String parameter;

        Dimension(String column, String parameter) {
            this.column = column;
            this.parameter = parameter;
        }

        List<?> values(Search q) {
            return switch (this) {
                case LANGUAGE -> q.languageIds();
                case BRAND -> q.brandIds();
                case TYPE -> q.typeIds();
                case LEVEL -> q.levelIds();
                case COUNTRY -> q.countryIds();
                case CITY -> q.cityIds();
                case CENTER -> q.centerIds();
                case STATUS -> q.statuses();
            };
        }
    }

    private static final String PUBLIC_ROWS = """
             FROM visible_exam s WHERE NOT EXISTS
               (SELECT 1 FROM visible_exam child WHERE child.parent_session_id=s.id)
            """;
    private static final String CURRENT_ROWS = " AND s.archive_at > #{now}";
    private static final String ACTIVE_STATUS = " AND s.status IN ('SCHEDULED','RESCHEDULED')";
    public static final String ACTIVE_EXAMS = PUBLIC_ROWS + CURRENT_ROWS + ACTIVE_STATUS;

    // Only enum constants supply identifiers. Every value is a bound MyBatis parameter.
    private static String rows(Search q, Dimension excluded, boolean admin) {
        StringBuilder sql = new StringBuilder(admin ? """
             FROM exam_session s JOIN exam_type t ON t.id=s.type_id
             JOIN exam_brand b ON b.id=t.brand_id JOIN exam_language l ON l.id=t.language_id
             JOIN country n ON n.id=s.country_id LEFT JOIN city c ON c.id=s.city_id
             LEFT JOIN exam_center e ON e.id=s.center_id LEFT JOIN exam_level g ON g.id=s.level_id
             JOIN supported_scope a ON a.country_id=s.country_id AND a.type_id=s.type_id
             WHERE 1=1
            """ : PUBLIC_ROWS);
        if (q.scope() == HISTORY) sql.append(" AND s.archive_at <= #{now}");
        if (q.scope() == CURRENT) sql.append(CURRENT_ROWS);
        if (!admin && q.scope() == CURRENT && excluded != Dimension.STATUS
                && (q.statuses() == null || q.statuses().isEmpty()))
            sql.append(ACTIVE_STATUS);
        for (Dimension d : Dimension.values()) {
            var values = d.values(q);
            if (d == excluded || values == null || values.isEmpty()) continue;
            String prefix = admin && (d == Dimension.BRAND || d == Dimension.LANGUAGE) ? "t." : "s.";
            sql.append(" AND ").append(prefix).append(d.column).append(" IN (");
            for (int i = 0; i < values.size(); i++) {
                if (i != 0) sql.append(",");
                sql.append("#{q.").append(d.parameter).append("[").append(i).append("]}");
            }
            sql.append(")");
        }
        if (q.examFrom() != null || q.examTo() != null) sql.append(" AND s.status <> 'POSTPONED'");
        if (q.examFrom() != null) sql.append(" AND COALESCE(s.exam_date_end,s.exam_date_start) >= #{q.examFrom}");
        if (q.examTo() != null) sql.append(" AND s.exam_date_start <= #{q.examTo}");
        if (q.registrationFrom() != null || q.registrationTo() != null) {
            sql.append(" AND EXISTS (SELECT 1 FROM effective_window w WHERE w.target_id=s.id");
            if (q.registrationFrom() != null) sql.append(" AND w.start_date >= #{q.registrationFrom}");
            if (q.registrationTo() != null) sql.append(" AND w.start_date <= #{q.registrationTo}");
            sql.append(")");
        }
        return sql.toString();
    }

    public static String centerEvidence(Map<String,Object> args) {
        return "SELECT s.center_id, MIN(s.id) AS session_id" + rows((Search) args.get("q"), null, false)
                + " AND s.center_id IS NOT NULL GROUP BY s.center_id";
    }

    public static String count(Map<String,Object> args) {
        return "SELECT COUNT(*)" + rows((Search) args.get("q"), null, (boolean) args.get("admin"));
    }

    public static String facet(Map<String,Object> args) {
        Dimension d = (Dimension) args.get("dimension");
        String col = "s." + d.column;
        return "SELECT CAST(" + col + " AS CHAR) AS option_key, COUNT(*) AS total"
                + rows((Search) args.get("q"), d, false)
                + " AND " + col + " IS NOT NULL GROUP BY " + col;
    }

    public static String page(Map<String,Object> args) {
        Search q = (Search) args.get("q");
        boolean admin = (boolean) args.get("admin");
        String order = switch (q.sort()) {
            case EXAM_ASC -> "s.exam_date_start ASC";
            case EXAM_DESC -> "s.exam_date_start DESC";
            case REGISTRATION_ASC -> "earliest IS NULL, earliest ASC";
            case REGISTRATION_DESC -> "earliest IS NULL, earliest DESC";
            case UPDATED_DESC -> "s.updated_at DESC";
        };
        String labels = admin ? "b.name AS brand_name,t.name AS exam_name,l.code AS language_code,g.name AS level_name,n.code AS country_code,c.name_en,e.center_name"
                : "s.brand_name,s.exam_name,s.language_code,s.level_name,s.country_code,s.city_name,s.center_name";
        return "SELECT s.id,s.type_id,s.level_id,s.country_id,s.city_id,s.center_id," + labels
                + ",s.exam_date_start,s.exam_date_end,s.timezone,s.status,s.archive_at,s.updated_at,s.published,s.version,"
                + "(SELECT JSON_VALUE(h.snapshot, '$.examDateStart' RETURNING DATE) FROM exam_change_history h"
                + " WHERE h.session_id=s.id AND h.version=0) AS original_start,"
                + "(SELECT JSON_VALUE(h.snapshot, '$.examDateEnd' RETURNING DATE)"
                + " FROM exam_change_history h WHERE h.session_id=s.id AND h.version=0) AS original_end,"
                + "(SELECT MIN(w.start_date) FROM effective_window w WHERE w.target_id=s.id) AS earliest"
                + rows(q, null, admin) + " ORDER BY " + order + ",s.id LIMIT #{q.size} OFFSET #{offset}";
    }
}
