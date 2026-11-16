package com.techmap.payment.infrastructure.payment.persistence;

import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.domain.payment.PaymentOrder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
@RequiredArgsConstructor
public class PaymentOrderPersistenceAdapter implements PaymentOrderPersistencePort {
    private final PaymentOrderRepository repository;

    @Override
    public Optional<PaymentOrder> findByUserIdAndRequestKey(String userId, String requestKey) {
        return repository.findByUserIdAndRequestKey(userId, requestKey).map(PaymentOrderPersistenceAdapter::toDomain);
    }

    @Override
    public Optional<PaymentOrder> findByIdAndUserId(String id, String userId) {
        return repository.findByIdAndUserId(id, userId).map(PaymentOrderPersistenceAdapter::toDomain);
    }

    @Override
    public Optional<PaymentOrder> findByOrderCode(long orderCode) {
        return repository.findByOrderCode(orderCode).map(PaymentOrderPersistenceAdapter::toDomain);
    }

    @Override
    public Optional<PaymentOrder> findByUserIdAndStatusAndOrderType(String userId,
            com.techmap.payment.domain.payment.PaymentOrderStatus status,
            com.techmap.payment.domain.payment.PaymentOrderType orderType) {
        return repository.findFirstByUserIdAndStatusAndOrderType(userId, status, orderType)
                .map(PaymentOrderPersistenceAdapter::toDomain);
    }

    @Override
    public Optional<PaymentOrder> findLatestByUserIdAndStatusAndOrderTypeAndProvider(String userId,
            com.techmap.payment.domain.payment.PaymentOrderStatus status,
            com.techmap.payment.domain.payment.PaymentOrderType orderType, String provider) {
        return repository.findFirstByUserIdAndStatusAndOrderTypeAndProviderOrderByCreatedAtDesc(
                userId, status, orderType, provider).map(PaymentOrderPersistenceAdapter::toDomain);
    }

    @Override
    public PaymentOrder save(PaymentOrder order) {
        return toDomain(repository.save(toDocument(order)));
    }

    private static PaymentOrder toDomain(PaymentOrderDocument document) {
        return new PaymentOrder(document.getId(), document.getOrderCode(), document.getUserId(),
                document.getOrderType(), document.getProductSnapshot(), document.getStatus(),
                document.getProvider(), document.getPaymentLinkId(), document.getCheckoutUrl(),
                document.getLinkExpiresAt(), document.getPaidAt(), document.getFulfilledAt(),
                document.getReviewReason(), document.getRequestKey(), document.getRequestFingerprint(),
                document.getCreatedAt(), document.getUpdatedAt(), document.getVersion());
    }

    private static PaymentOrderDocument toDocument(PaymentOrder order) {
        return PaymentOrderDocument.builder()
                .id(order.id()).orderCode(order.orderCode()).userId(order.userId())
                .orderType(order.orderType()).productSnapshot(order.productSnapshot()).status(order.status())
                .provider(order.provider()).paymentLinkId(order.paymentLinkId()).checkoutUrl(order.checkoutUrl())
                .linkExpiresAt(order.linkExpiresAt()).paidAt(order.paidAt()).fulfilledAt(order.fulfilledAt())
                .reviewReason(order.reviewReason()).requestKey(order.requestKey())
                .requestFingerprint(order.requestFingerprint()).version(order.version()).build();
    }
}
