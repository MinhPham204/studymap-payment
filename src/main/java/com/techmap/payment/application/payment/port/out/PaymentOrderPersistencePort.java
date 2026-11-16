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
    /** Order moi nhat cua user theo (status, loai, provider); dung de chan tao checkout trung. */
    Optional<PaymentOrder> findLatestByUserIdAndStatusAndOrderTypeAndProvider(String userId,
            com.techmap.payment.domain.payment.PaymentOrderStatus status,
            com.techmap.payment.domain.payment.PaymentOrderType orderType, String provider);
    PaymentOrder save(PaymentOrder order);
}
