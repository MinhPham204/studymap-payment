package com.techmap.payment.presentation.admin.support.dto;

import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.infrastructure.payment.persistence.PaymentOrderDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentRecordDocument;

import java.time.Instant;

public record AdminSupportOrderDto(String id, long orderCode, String userId,
                                   PaymentOrderType orderType, String productCode, String displayName,
                                   long amountVnd, PaymentOrderStatus status, String provider,
                                   String reviewReason, String paymentId, String paymentStatus,
                                   Instant paidAt, Instant fulfilledAt, Instant createdAt, Instant updatedAt) {
    public static AdminSupportOrderDto from(PaymentOrderDocument order, PaymentRecordDocument payment) {
        return new AdminSupportOrderDto(order.getId(), order.getOrderCode(), order.getUserId(),
                order.getOrderType(), order.getProductSnapshot().productCode(),
                order.getProductSnapshot().displayName(), order.getProductSnapshot().amountVnd(),
                order.getStatus(), order.getProvider(), order.getReviewReason(),
                payment == null ? null : payment.getId(), payment == null ? null : payment.getStatus(),
                order.getPaidAt(), order.getFulfilledAt(), order.getCreatedAt(), order.getUpdatedAt());
    }
}
