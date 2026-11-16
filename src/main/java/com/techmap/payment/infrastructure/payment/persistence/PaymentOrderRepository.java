package com.techmap.payment.infrastructure.payment.persistence;

import com.techmap.payment.domain.payment.PaymentOrderStatus;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PaymentOrderRepository extends MongoRepository<PaymentOrderDocument, String> {
    Optional<PaymentOrderDocument> findByOrderCode(long orderCode);
    Optional<PaymentOrderDocument> findByUserIdAndRequestKey(String userId, String requestKey);
    Optional<PaymentOrderDocument> findByIdAndUserId(String id, String userId);
    Optional<PaymentOrderDocument> findFirstByUserIdAndStatusAndOrderType(String userId, PaymentOrderStatus status,
            com.techmap.payment.domain.payment.PaymentOrderType orderType);
    Optional<PaymentOrderDocument> findFirstByUserIdAndStatusAndOrderTypeAndProviderOrderByCreatedAtDesc(String userId,
            PaymentOrderStatus status, com.techmap.payment.domain.payment.PaymentOrderType orderType, String provider);
    List<PaymentOrderDocument> findTop100ByStatusInAndCreatedAtBeforeOrderByCreatedAtAsc(
            List<PaymentOrderStatus> statuses, Instant before);
}
