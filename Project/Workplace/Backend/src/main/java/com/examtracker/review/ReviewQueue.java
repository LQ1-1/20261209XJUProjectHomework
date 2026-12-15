package com.examtracker.review;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;

import static com.examtracker.review.ReviewData.*;

@Component
@RequiredArgsConstructor
class ReviewQueue {
    private final ReviewMapper db;
    private final ObjectMapper json;
    private final Clock clock;

    String digest(Object... values) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(values)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    String key(Kind kind, Long verification, Object subject) {
        return digest(kind, verification, subject);
    }

    void cancel(Kind kind, Long verification, Object subject) {
        db.cancel(key(kind, verification, subject), "RESTORED", clock.instant());
    }

    private String identity(Row row) {
        var e = row.data();
        return digest(e.examName(), e.examDateStart(), e.examDateEnd(),e.cityName(),e.centerName(),e.levelName(),
                e.windows().stream().map(w -> w.slotKey()).toList());
    }

    void restored(Batch b, Row row) {
        cancel(Kind.ANOMALY,b.verificationId(),identity(row));
    }

    void row(Batch b, Row row, Long session, Long version, String reason) {
        var e = row.data();
        var kind = session == null ? Kind.ANOMALY : Kind.CONFLICT;
        Object subject = session != null ? session : identity(row);
        String key = key(kind, b.verificationId(), subject);
        String hash = digest(e, reason, version);
        if (Boolean.TRUE.equals(db.rejected(key, hash))) return;
        db.queue(new NewTask(kind,key,hash,b.verificationId(),b.id(),row.id(),session,
                version == null ? b.version() + 1 : version, reason),clock.instant());
    }
}
