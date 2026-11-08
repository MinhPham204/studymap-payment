package com.techmap.payment.application.payment.port.out;

import com.techmap.payment.domain.payment.PaymentOrder;

import java.util.Optional;

public interface PaymentOrderPersistencePort {
    Optional<PaymentOrder> findByUserIdAndRequestKey(String userId, String requestKey);
    Optional<PaymentOrder> findByIdAndUserId(String id, String userId);
    Optional<PaymentOrder> findByOrderCode(long orderCode);
    Optional<PaymentOrder> findByUserIdAndStatusAndOrderType(String userId,
            com.techmap.payment.domain.payment.PaymentOrderStatus status,
            com.techmap.payment.domain.payment.PaymentOrderType orderType);
    PaymentOrder save(PaymentOrder order);
}
