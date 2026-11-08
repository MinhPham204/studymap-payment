package com.techmap.payment.application.admin.support;

import com.mongodb.MongoWriteException;
import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.admin.audit.AdminPaymentAuditOutboxWriter;
import com.techmap.payment.domain.payment.SupportCaseOutcome;
import com.techmap.payment.infrastructure.payment.persistence.PaymentOrderDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentSupportCaseDocument;
import com.techmap.payment.infrastructure.payment.persistence.SupportCaseEventDocument;
import com.techmap.payment.presentation.admin.support.dto.AdminSupportCaseDto;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import com.mongodb.MongoException;
import lombok.extern.slf4j.Slf4j;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

@Service
@Slf4j
public class AdminPaymentSupportCaseService {
    private static final int MAX_NOTE_LENGTH = 1000;
    private static final FindAndModifyOptions RETURN_NEW = FindAndModifyOptions.options().returnNew(true);

    private final MongoTemplate mongoTemplate;
    private final AdminPaymentAuditOutboxWriter auditOutbox;
    private final TransactionTemplate transactionTemplate;

    public AdminPaymentSupportCaseService(MongoTemplate mongoTemplate, AdminPaymentAuditOutboxWriter auditOutbox,
                                          PlatformTransactionManager transactionManager) {
        this.mongoTemplate = mongoTemplate;
        this.auditOutbox = auditOutbox;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public AdminSupportCaseDto find(long orderCode) {
        PaymentSupportCaseDocument document = findDocument(orderCode);
        if (document == null) throw new AppException(ErrorCode.SUPPORT_CASE_NOT_FOUND);
        return AdminSupportCaseDto.from(document);
    }

    public AdminSupportCaseDto claim(long orderCode, String actor, String requestId) {
        return withRejectedAudit(orderCode, actor, requestId, "SUPPORT_CASE_CLAIM",
                () -> inTransaction(() -> claimInTransaction(orderCode, actor, requestId)));
    }

    private AdminSupportCaseDto claimInTransaction(long orderCode, String actor, String requestId) {
        validate(orderCode, actor, requestId);
        ensureOrderExists(orderCode);
        PaymentSupportCaseDocument existing = findDocument(orderCode);
        if (existing != null && isReplay(existing, requestId, "CLAIM", null, SupportCaseOutcome.OPEN))
            return AdminSupportCaseDto.from(existing);
        if (existing != null && actor.equals(existing.getAssignedTo())) return AdminSupportCaseDto.from(existing);

        Instant now = Instant.now();
        if (existing == null) {
            PaymentSupportCaseDocument created = PaymentSupportCaseDocument.builder()
                    .id(String.valueOf(orderCode)).orderCode(orderCode).assignedTo(actor)
                    .outcome(SupportCaseOutcome.OPEN)
                    .events(new java.util.ArrayList<>(List.of(event(requestId, "CLAIM", actor, null,
                            SupportCaseOutcome.OPEN, now))))
                    .createdAt(now).updatedAt(now).version(0L).build();
            try {
                PaymentSupportCaseDocument saved = mongoTemplate.insert(created);
                auditOutbox.write(caseAuditEventId(orderCode, requestId, "CLAIM"), actor, "ORDER", String.valueOf(orderCode),
                        "SUPPORT_CASE_CLAIM", Map.of(), Map.of("assignedTo", actor, "outcome", "OPEN"));
                return AdminSupportCaseDto.from(saved);
            } catch (DuplicateKeyException | MongoWriteException ex) {
                PaymentSupportCaseDocument afterRace = findDocument(orderCode);
                if (afterRace != null && isReplay(afterRace, requestId, "CLAIM", null, SupportCaseOutcome.OPEN))
                    return AdminSupportCaseDto.from(afterRace);
                throw new AppException(ErrorCode.SUPPORT_CASE_CONFLICT);
            }
        }
        Query claimable = Query.query(Criteria.where("_id").is(String.valueOf(orderCode))
                .and("assigned_to").is(null).and("events.request_id").ne(requestId));
        Update update = new Update().set("assigned_to", actor).set("outcome", SupportCaseOutcome.OPEN)
                .set("updated_at", now).setOnInsert("order_code", orderCode).setOnInsert("created_at", now)
                .push("events", event(requestId, "CLAIM", actor, null, SupportCaseOutcome.OPEN, now));
        PaymentSupportCaseDocument claimed = mongoTemplate.findAndModify(claimable, update, RETURN_NEW,
                PaymentSupportCaseDocument.class);
        if (claimed != null) {
            auditOutbox.write(caseAuditEventId(orderCode, requestId, "CLAIM"), actor, "ORDER", String.valueOf(orderCode),
                    "SUPPORT_CASE_CLAIM", Map.of(), Map.of("assignedTo", actor, "outcome", "OPEN"));
            return AdminSupportCaseDto.from(claimed);
        }
        PaymentSupportCaseDocument afterRace = findDocument(orderCode);
        if (afterRace != null && isReplay(afterRace, requestId, "CLAIM", null, SupportCaseOutcome.OPEN))
            return AdminSupportCaseDto.from(afterRace);
        throw new AppException(ErrorCode.SUPPORT_CASE_CONFLICT);
    }

    public AdminSupportCaseDto addNote(long orderCode, String actor, String requestId, String note) {
        return withRejectedAudit(orderCode, actor, requestId, "SUPPORT_CASE_NOTE", () -> inTransaction(() -> {
            String safeNote = note == null ? "" : note.trim();
            if (safeNote.isBlank() || safeNote.length() > MAX_NOTE_LENGTH) throw new AppException(ErrorCode.INVALID_REQUEST);
            return appendAssignedEvent(orderCode, actor, requestId, "NOTE", safeNote, null);
        }));
    }

    public AdminSupportCaseDto setOutcome(long orderCode, String actor, String requestId,
                                           SupportCaseOutcome outcome) {
        return withRejectedAudit(orderCode, actor, requestId, "SUPPORT_CASE_OUTCOME", () -> inTransaction(() -> {
            if (outcome == null || outcome == SupportCaseOutcome.OPEN) throw new AppException(ErrorCode.INVALID_REQUEST);
            return appendAssignedEvent(orderCode, actor, requestId, "OUTCOME", null, outcome);
        }));
    }

    private AdminSupportCaseDto appendAssignedEvent(long orderCode, String actor, String requestId, String action,
                                                     String note, SupportCaseOutcome outcome) {
        validate(orderCode, actor, requestId);
        PaymentSupportCaseDocument before = findDocument(orderCode);
        if (before == null) throw new AppException(ErrorCode.SUPPORT_CASE_NOT_FOUND);
        if (isReplay(before, requestId, action, note, outcome)) return AdminSupportCaseDto.from(before);
        if (!actor.equals(before.getAssignedTo())) throw new AppException(ErrorCode.SUPPORT_CASE_CONFLICT);

        Instant now = Instant.now();
        Query assigned = Query.query(Criteria.where("_id").is(String.valueOf(orderCode))
                .and("assigned_to").is(actor).and("events.request_id").ne(requestId));
        Update update = new Update().set("updated_at", now)
                .push("events", event(requestId, action, actor, note, outcome, now));
        if (outcome != null) update.set("outcome", outcome);
        PaymentSupportCaseDocument updated = mongoTemplate.findAndModify(assigned, update, RETURN_NEW,
                PaymentSupportCaseDocument.class);
        if (updated != null) {
            String auditAction = "NOTE".equals(action) ? "SUPPORT_CASE_NOTE" : "SUPPORT_CASE_OUTCOME";
            auditOutbox.write(caseAuditEventId(orderCode, requestId, action), actor, "ORDER", String.valueOf(orderCode),
                    auditAction, caseState(before), caseState(updated));
            return AdminSupportCaseDto.from(updated);
        }
        PaymentSupportCaseDocument afterRace = findDocument(orderCode);
        if (afterRace != null && isReplay(afterRace, requestId, action, note, outcome))
            return AdminSupportCaseDto.from(afterRace);
        throw new AppException(ErrorCode.SUPPORT_CASE_CONFLICT);
    }

    private void ensureOrderExists(long orderCode) {
        if (!mongoTemplate.exists(Query.query(Criteria.where("order_code").is(orderCode)), PaymentOrderDocument.class))
            throw new AppException(ErrorCode.PAYMENT_ORDER_NOT_FOUND);
    }

    private PaymentSupportCaseDocument findDocument(long orderCode) {
        return mongoTemplate.findById(String.valueOf(orderCode), PaymentSupportCaseDocument.class);
    }

    private boolean isReplay(PaymentSupportCaseDocument document, String requestId, String action,
                             String note, SupportCaseOutcome outcome) {
        SupportCaseEventDocument previous = events(document).stream()
                .filter(event -> requestId.equals(event.getRequestId())).findFirst().orElse(null);
        if (previous == null) return false;
        if (!action.equals(previous.getAction()) || !java.util.Objects.equals(note, previous.getNote())
                || !java.util.Objects.equals(outcome, previous.getOutcome())) {
            throw new AppException(ErrorCode.IDEMPOTENCY_KEY_CONFLICT);
        }
        return true;
    }

    private List<com.techmap.payment.infrastructure.payment.persistence.SupportCaseEventDocument> events(
            PaymentSupportCaseDocument document) {
        return document.getEvents() == null ? List.of() : document.getEvents();
    }

    private SupportCaseEventDocument event(
            String requestId, String action, String actor, String note, SupportCaseOutcome outcome, Instant now) {
        return SupportCaseEventDocument.builder()
                .requestId(requestId).action(action).actor(actor).note(note).outcome(outcome).occurredAt(now).build();
    }

    private void validate(long orderCode, String actor, String requestId) {
        if (orderCode < 1 || actor == null || actor.isBlank() || requestId == null || requestId.isBlank()
                || requestId.length() > 100) throw new AppException(ErrorCode.INVALID_REQUEST);
    }

    private static Map<String, Object> caseState(PaymentSupportCaseDocument document) {
        return Map.of("assignedTo", document.getAssignedTo() == null ? "" : document.getAssignedTo(),
                "outcome", document.getOutcome() == null ? "UNKNOWN" : document.getOutcome().toString());
    }

    private <T> T inTransaction(Supplier<T> work) {
        RuntimeException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                return transactionTemplate.execute(status -> work.get());
            } catch (RuntimeException failure) {
                if (!isRetryableWriteConflict(failure) || attempt == 2) throw failure;
                last = failure;
                try { Thread.sleep(20L * (attempt + 1)); }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw failure;
                }
            }
        }
        throw last;
    }

    private boolean isRetryableWriteConflict(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof MongoException mongo
                    && (mongo.getCode() == 11000 || mongo.getCode() == 112
                    || mongo.hasErrorLabel("TransientTransactionError"))) return true;
        }
        return false;
    }

    private AdminSupportCaseDto withRejectedAudit(long orderCode, String actor, String requestId, String action,
                                                   Supplier<AdminSupportCaseDto> work) {
        try {
            return work.get();
        } catch (RuntimeException rejected) {
            if (orderCode > 0 && actor != null && !actor.isBlank()) {
                String errorCode = rejected instanceof AppException appException
                        ? appException.getErrorCode().name() : "SUPPORT_CASE_OPERATION_FAILED";
                try {
                    auditOutbox.write("payment.case." + orderCode + ".rejected." + java.util.UUID.randomUUID(),
                            actor, "ORDER", String.valueOf(orderCode), action, Map.of(), Map.of(),
                            rejected instanceof AppException ? "REJECTED" : "FAILURE", errorCode);
                } catch (RuntimeException auditFailure) {
                    // Preserve the original operation error if persistence is currently unavailable.
                    log.warn("Could not persist rejected support audit orderCode={} action={}", orderCode, action);
                }
            }
            throw rejected;
        }
    }

    private String caseAuditEventId(long orderCode, String requestId, String action) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(requestId.getBytes(StandardCharsets.UTF_8));
            String requestHash = java.util.HexFormat.of().formatHex(digest, 0, 12);
            return "payment.case." + orderCode + "." + action.toLowerCase(java.util.Locale.ROOT) + "." + requestHash;
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
