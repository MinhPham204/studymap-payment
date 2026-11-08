package com.techmap.payment.application.admin.audit;

import com.techmap.payment.infrastructure.messaging.PaymentOutboxDocument;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class AdminPaymentAuditOutboxWriter {
    private final PaymentOutboxRepository repository;

    public void write(String eventId, String actorId, String targetType, String targetId, String action,
                      Map<String, Object> before, Map<String, Object> after) {
        write(eventId, actorId, targetType, targetId, action, before, after, "SUCCESS", null);
    }

    public void write(String eventId, String actorId, String targetType, String targetId, String action,
                      Map<String, Object> before, Map<String, Object> after, String outcome, String errorCode) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", eventId);
        payload.put("correlationId", eventId);
        payload.put("source", "PAYMENT");
        payload.put("actorId", actorId);
        payload.put("targetType", targetType);
        payload.put("targetId", targetId);
        payload.put("action", action);
        if (before != null) payload.put("before", before);
        if (after != null) payload.put("after", after);
        payload.put("outcome", outcome);
        if (errorCode != null) payload.put("errorCode", errorCode);
        payload.put("occurredAt", Instant.now().toString());
        repository.save(PaymentOutboxDocument.builder().eventId(eventId).eventType("admin.audit")
                .routingKey("admin.audit.payment").aggregateId(targetType + ":" + targetId)
                .payload(payload).status("PENDING").attemptCount(0).nextAttemptAt(Instant.now()).build());
    }
}
