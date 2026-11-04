package com.techmap.payment.domain.payment;

import java.time.Instant;

public record PaymentOrder(String id, long orderCode, String userId, PaymentOrderType orderType,
                           PaymentOrderSnapshot productSnapshot, PaymentOrderStatus status,
                           String provider, String paymentLinkId, String checkoutUrl,
                           Instant linkExpiresAt, Instant paidAt, Instant fulfilledAt,
                           String reviewReason, String requestKey, String requestFingerprint,
                           Instant createdAt, Instant updatedAt, Long version) {
}
