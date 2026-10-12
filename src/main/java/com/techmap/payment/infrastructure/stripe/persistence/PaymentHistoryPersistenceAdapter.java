package com.techmap.payment.infrastructure.stripe.persistence;

import com.techmap.payment.application.payment.port.out.PaymentHistoryPersistencePort;
import com.techmap.payment.domain.stripe.PaymentHistory;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class PaymentHistoryPersistenceAdapter implements PaymentHistoryPersistencePort {

    private final PaymentHistoryRepository repository;

    @Override
    public PaymentHistory save(PaymentHistory history) {
        PaymentHistoryDocument doc = PaymentHistoryDocument.builder()
                .id(history.getId())
                .userId(history.getUserId())
                .stripePaymentId(history.getStripePaymentId())
                .amount(history.getAmount())
                .currency(history.getCurrency())
                .status(history.getStatus())
                .paymentMethod(history.getPaymentMethod())
                .description(history.getDescription())
                .build();
        return toDomain(repository.save(doc));
    }

    @Override
    public Page<PaymentHistory> findByUserId(String userId, Pageable pageable) {
        return repository.findByUserIdOrderByCreatedAtDesc(userId, pageable).map(this::toDomain);
    }

    private PaymentHistory toDomain(PaymentHistoryDocument doc) {
        return new PaymentHistory(doc.getId(), doc.getUserId(), doc.getStripePaymentId(),
                doc.getAmount(), doc.getCurrency(), doc.getStatus(),
                doc.getPaymentMethod(), doc.getDescription(), doc.getCreatedAt(), doc.getUpdatedAt());
    }
}
