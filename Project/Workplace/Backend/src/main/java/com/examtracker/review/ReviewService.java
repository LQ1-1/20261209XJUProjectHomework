package com.examtracker.review;

import com.examtracker.common.SupportedScope;
import com.examtracker.admin.AdminMapper;
import com.examtracker.datasource.SourceService;
import com.examtracker.exam.session.SessionData.Input;
import com.examtracker.exam.session.SessionData.Status;
import com.examtracker.exam.session.SessionData.Window;
import com.examtracker.exam.session.SessionService;
import com.examtracker.parser.ParsedBatch.Entry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.ZoneId;
import java.util.*;

import static com.examtracker.review.ReviewData.*;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED)
public class ReviewService {
    private final SupportedScope supported;
    private final ReviewMapper db;
    private final ReviewQueue queue;
    private final PublicationService publication;
    private final SourceService sources;
    private final SessionService sessions;
    private final AdminMapper audit;
    private final ObjectMapper json;
    private final Clock clock;

    public List<Task> list(State state, Kind kind, int page, int size) {
        if (page < 1 || size < 1 || size > 100) throw new ResponseStatusException(BAD_REQUEST);
        return db.list(state,kind,size,(page-1L)*size);
    }

    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public Preview preview(long id) {
        var task = required(db.get(id));
        var current = task.sessionId() == null ? null : sessions.get(task.sessionId());
        if (task.batchId() == null) return new Preview(task,null,List.of(),current,List.of(),false);
        var taskId = db.taskId(task.batchId());
        var batch = taskId == null ? null : db.batch(taskId);
        if (batch == null && task.status()!=State.PENDING)
            return new Preview(task,null,List.of(),current,List.of(),true);
        required(batch);
        var rows = rows(batch);
        if (task.stagingId() != null) rows = rows.stream().filter(r -> r.id() == task.stagingId()).toList();
        var missing = task.kind() == Kind.BULK_MISSING ? publication.analyze(batch,rows).missing().stream()
                .map(Citation::sessionId).toList() : List.<Long>of();
        return new Preview(task,batch,rows,current,missing,false);
    }

    // Called only after B06 has committed SUCCESS. The batch is the durable work item.
    @Transactional(propagation=Propagation.REQUIRES_NEW, isolation=Isolation.READ_COMMITTED)
    public void process(long taskId) {
        var b = db.batch(taskId);
        if (b == null || !"NEW".equals(b.handling())) return;
        if (!supported.includes(b.countryId(), b.typeId())) {
            db.handle(b.id(),"REJECTED",clock.instant());
            return;
        }
        lock(b);
        if (!"APPROVED".equals(b.state()) && db.newer(b)) {
            db.handle(b.id(),"SUPERSEDED",clock.instant());
            return;
        }
        var rows = rows(b);
        if (!"APPROVED".equals(b.state())) {
            if (b.valid() == 0) {
                db.handle(b.id(),"REJECTED",clock.instant());
                return;
            }
            db.verification(b.verificationId(),"PENDING_REVIEW",null);
            hold(b,Kind.FIRST_BATCH,rows,"VERIFY_FIRST_RECORDS");
            return;
        }
        var analysis = publication.analyze(b,rows);
        if (db.limits(b.planId()).freezes(analysis.base(),analysis.missing().size(),b.total())) {
            hold(b,Kind.BULK_MISSING,rows,"MISSING_" + analysis.missing().size() + "_OF_" + analysis.base());
            return;
        }
        supersede(b,Kind.BULK_MISSING);
        publication.apply(b,analysis,b.timezone(),null);
        db.handle(b.id(),"APPLIED",clock.instant());
    }

    private void hold(Batch b, Kind kind, List<Row> rows, String reason) {
        var key = queue.key(kind,b.verificationId(),null);
        var pending = db.pending(key);
        if (pending != null) db.handle(db.get(pending).batchId(),"SUPERSEDED",clock.instant());
        var hash = queue.digest(reason,rows.stream().map(Row::data).toList());
        if (Boolean.TRUE.equals(db.rejected(key,hash))) {
            db.handle(b.id(),"REJECTED",clock.instant());
            return;
        }
        db.handle(b.id(),"WAITING",clock.instant());
        db.queue(new NewTask(kind,key,hash,b.verificationId(),b.id(),null,null,b.version()+1,reason),clock.instant());
    }

    private void supersede(Batch b, Kind kind) {
        var pending = db.pending(queue.key(kind,b.verificationId(),null));
        if (pending != null) {
            db.handle(db.get(pending).batchId(),"SUPERSEDED",clock.instant());
            queue.cancel(kind,b.verificationId(),null);
        }
    }

    public Task decide(long id, Decision decision, long actor) {
        var before = required(db.get(id));
        if (before.sessionId()!=null && !supported.includesSession(before.sessionId())) throw invalid();
        Batch batch = null;
        if (before.batchId() != null) {
            batch = required(db.batch(required(db.taskId(before.batchId()))));
            lock(batch);
        }
        var task = required(db.lock(id));
        if (task.status()!=State.PENDING || task.version()!=decision.version()
                || task.businessVersion()!=decision.businessVersion()
                || !Objects.equals(before.batchId(),task.batchId())) throw conflict();
        if (task.sessionId()!=null && !Objects.equals(db.lockSession(task.sessionId()),task.businessVersion()))
            throw conflict();
        if (task.kind()==Kind.MISSING && !sessions.get(task.sessionId()).archiveAt().isAfter(clock.instant()))
            throw conflict();
        if (task.sessionId()==null && batch!=null && task.businessVersion()!=batch.version()) throw conflict();
        if ((decision.action()==Action.CORRECT) != (decision.correction()!=null)) throw invalid();
        if (decision.targetSessionId()!=null && (task.kind()!=Kind.ANOMALY || decision.action()!=Action.CORRECT))
            throw invalid();

        switch (task.kind()) {
            case FIRST_BATCH, BULK_MISSING -> decideBatch(task,batch,decision,actor);
            case ANOMALY, CONFLICT -> decideRow(task,batch,decision,actor);
            case MISSING -> {
                if (decision.action()!=Action.APPROVE && decision.action()!=Action.REJECT) throw invalid();
                boolean present = decision.action()==Action.APPROVE;
                if (db.mark(task.sessionId(),task.verificationId(),present ? 0 : 3,
                        present ? clock.instant() : null)!=1) throw conflict();
            }
            case MANUAL_CHECK -> {
                if (!sessions.get(task.sessionId()).archiveAt().isAfter(clock.instant())) throw conflict();
                switch (decision.action()) {
                    case APPROVE -> db.confirm(task.sessionId(),clock.instant());
                    case CORRECT -> sessions.save(task.sessionId(),decision.correction(),actor);
                    case DEFER -> { /* Keep the previous verification time. */ }
                    default -> throw invalid();
                }
            }
        }
        if (db.resolve(id,task.version(),State.COMPLETED,decision.action().name(),actor,clock.instant())!=1)
            throw conflict();
        audit.log(actor,"REVIEW_" + task.kind() + "_" + decision.action(),id);
        return db.get(id);
    }

    private void decideBatch(Task task, Batch b, Decision decision, long actor) {
        if (!"WAITING".equals(b.handling()) || db.newer(b)) throw conflict();
        if (decision.action()==Action.REJECT) {
            db.handle(b.id(),"REJECTED",clock.instant());
            return;
        }
        if (decision.action()!=Action.APPROVE) throw invalid();
        var rows = rows(b);
        String zone = b.timezone();
        if (task.kind()==Kind.FIRST_BATCH) {
            zone = decision.archiveTimezone();
            if (zone!=null && !ZoneId.getAvailableZoneIds().contains(zone)) throw invalid();
            if (zone==null && rows.stream().anyMatch(r -> r.valid() && r.data().cityId()==null)) throw invalid();
            if (b.valid()==0 || db.verification(b.verificationId(),"APPROVED",zone)!=1) throw conflict();
        } else if (!"APPROVED".equals(b.state())) throw conflict();
        publication.apply(b,publication.analyze(b,rows),zone,actor);
        db.handle(b.id(),"APPLIED",clock.instant());
    }

    private void decideRow(Task task, Batch b, Decision decision, long actor) {
        if (!"APPLIED".equals(b.handling()) || !"APPROVED".equals(b.state())) throw conflict();
        if (decision.action()==Action.REJECT) return;
        var target = task.sessionId() == null ? decision.targetSessionId() : task.sessionId();
        Input data;
        if (decision.action()==Action.APPROVE && task.kind()==Kind.CONFLICT) {
            var candidate = rows(b).stream().filter(r -> r.id()==task.stagingId()).findFirst().orElseThrow();
            if (!candidate.valid() || !Set.of("MANUAL_RECORD","REGISTRATION_CONFLICT").contains(task.reason()))
                throw invalid();
            var old = sessions.get(target).data();
            var e = candidate.data();
            var windows = new TreeMap<String,Window>();
            old.windows().forEach(w -> windows.put(w.slotKey(),w));
            e.windows().forEach(w -> windows.put(w.slotKey(),w));
            if (windows.size()>100 || !old.published() || old.status()!=Status.SCHEDULED) throw invalid();
            data = new Input(b.typeId(),e.levelId(),b.countryId(),e.cityId(),e.centerId(),old.parentSessionId(),
                    e.examDateStart(),e.examDateEnd(),old.timezone(),e.status(),true,List.of(b.url()),
                    List.copyOf(windows.values()),old.version());
        } else if (decision.action()==Action.CORRECT) {
            data = decision.correction();
        } else throw invalid();
        if (data.typeId()!=b.typeId() || data.countryId()!=b.countryId() || !data.sourceUrls().equals(List.of(b.url()))
                || !data.published() || data.windows().stream().anyMatch(w -> w.inheritable())) throw invalid();
        if (task.sessionId()!=null && !Objects.equals(data.version(),task.businessVersion())) throw conflict();
        if (target!=null) {
            if (data.version()==null || !Objects.equals(db.lockSession(target),data.version())) throw conflict();
            if (task.sessionId()==null && db.linked(target,b.verificationId())!=1) throw conflict();
            if (!sessions.get(target).archiveAt().isAfter(clock.instant())) throw conflict();
            queue.cancel(Kind.MISSING,b.verificationId(),target);
        }
        sessions.publish(target,data,actor,b.verificationId(),b.observedAt());
    }

    public int manualChecks() {
        var now = clock.instant();
        db.cancelArchived(now);
        db.cancelEdited(now);
        var overdue = db.overdue(now);
        for (long session : overdue) {
            var version = db.lockSession(session);
            var key = queue.key(Kind.MANUAL_CHECK,null,session);
            db.queue(new NewTask(Kind.MANUAL_CHECK,key,queue.digest(version),null,null,null,session,
                    version,"VERIFY_MANUAL"),now);
        }
        return overdue.size();
    }

    private void lock(Batch b) {
        var permit = sources.active(b.planId());
        if (permit.permissionId()!=b.permissionId() || !permit.hash().equals(b.hash())
                || permit.sourceId()!=b.sourceId() || permit.typeId()!=b.typeId() || permit.countryId()!=b.countryId()
                || db.lockType(b.typeId())==null || db.lockBatch(b)==null) throw conflict();
    }

    private List<Row> rows(Batch b) {
        var rows = db.rows(b.id()).stream().map(s -> {
            var e = json.readValue(s.data(),Entry.class);
            return new Row(s.id(),e,"VALID".equals(s.validation()) && e.valid());
        }).toList();
        if ((b.removedRows()!=0 && !"APPLIED".equals(b.handling()))
                || rows.size()+b.removedRows()!=b.total()
                || rows.stream().filter(Row::valid).count()+b.removedRows()!=b.valid()) throw conflict();
        return rows;
    }

    private static <T> T required(T value) {
        if (value==null) throw new ResponseStatusException(NOT_FOUND);
        return value;
    }

    private static ResponseStatusException invalid() { return new ResponseStatusException(BAD_REQUEST); }
    private static ResponseStatusException conflict() {
        return new ResponseStatusException(CONFLICT,"Review state changed. Refresh before submitting.");
    }
}
