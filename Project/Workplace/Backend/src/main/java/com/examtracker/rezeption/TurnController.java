package com.examtracker.rezeption;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static com.examtracker.rezeption.IntentModel.*;

@Slf4j
@RestController
@RequestMapping("/api/v1/public/ai-rezeption/turns")
class TurnController {
    private final IntentModel model;
    private final Conversation conversation;
    private final Semaphore slots;
    private final int maxLength;

    TurnController(IntentModel model, Conversation conversation, @Value("${rezeption.concurrency}") int concurrency,
                   @Value("${rezeption.max-length}") int maxLength) {
        this.model = model;
        this.conversation = conversation;
        this.slots = new Semaphore(Math.max(1,concurrency));
        this.maxLength = maxLength;
    }

    record Request(String message, String uiLocale, String timeZone, Conditions.Context context) {}

    @PostMapping
    ResponseEntity<?> turn(@RequestBody Request request) {
        String id = UUID.randomUUID().toString();
        long start = System.nanoTime();
        if (request.message() == null || request.message().isBlank() || request.message().strip().length() > maxLength
                || !("zh-CN".equals(request.uiLocale()) || "en".equals(request.uiLocale()))
                || request.timeZone() == null || !ZoneId.getAvailableZoneIds().contains(request.timeZone()))
            return error(400,"INVALID_REQUEST",id,start);
        if (!slots.tryAcquire()) return error(429,"AI_BUSY",id,start);
        try {
            String message = request.message().strip();
            var context = request.context();
            String pending = context == null || context.pending() == null ? "" : context.pending().name();
            var intent = model.extract(message,pending);
            var result = conversation.answer(intent,message,request.uiLocale(),ZoneId.of(request.timeZone()),context);
            long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
            if (elapsed >= 9900) return error(504,"AI_TIMEOUT",id,start);
            log.info("rezeption id={} kind={} ms={}",id,result.get("kind"),elapsed);
            return ResponseEntity.ok().header("X-Request-Id",id).body(result);
        } catch (IllegalArgumentException | DateTimeException invalid) {
            return error(400,"INVALID_REQUEST",id,start);
        } catch (Failure failure) {
            return error(failure.status,failure.code,id,start);
        } catch (org.springframework.dao.QueryTimeoutException | org.springframework.transaction.TransactionTimedOutException timedOut) {
            return error(504,"AI_TIMEOUT",id,start);
        } catch (RuntimeException unavailable) {
            return error(503,"QUERY_UNAVAILABLE",id,start);
        } finally {
            slots.release();
        }
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<?> malformed() {
        return error(400,"INVALID_REQUEST",UUID.randomUUID().toString(),System.nanoTime());
    }

    private ResponseEntity<?> error(int status, String code, String id, long start) {
        log.warn("rezeption id={} error={} ms={}",id,code,TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start));
        return ResponseEntity.status(status).body(Map.of("requestId",id,"code",code));
    }
}
