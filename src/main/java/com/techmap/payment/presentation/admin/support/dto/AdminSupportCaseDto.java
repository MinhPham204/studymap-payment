package com.techmap.payment.presentation.admin.support.dto;

import com.techmap.payment.domain.payment.SupportCaseOutcome;
import com.techmap.payment.infrastructure.payment.persistence.PaymentSupportCaseDocument;

import java.time.Instant;
import java.util.List;

public record AdminSupportCaseDto(Long orderCode, String assignedTo, SupportCaseOutcome outcome,
                                  List<Event> events, Instant createdAt, Instant updatedAt) {
    public record Event(String requestId, String action, String actor, String note,
                        SupportCaseOutcome outcome, Instant occurredAt) {}

    public static AdminSupportCaseDto from(PaymentSupportCaseDocument document) {
        return new AdminSupportCaseDto(document.getOrderCode(), document.getAssignedTo(), document.getOutcome(),
                document.getEvents() == null ? List.of() : document.getEvents().stream()
                        .map(event -> new Event(event.getRequestId(), event.getAction(), event.getActor(),
                                event.getNote(), event.getOutcome(), event.getOccurredAt())).toList(),
                document.getCreatedAt(), document.getUpdatedAt());
    }
}
