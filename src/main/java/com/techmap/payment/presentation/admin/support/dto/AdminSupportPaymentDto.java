package com.techmap.payment.presentation.admin.support.dto;

import com.techmap.payment.infrastructure.payment.persistence.PaymentOrderDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentRecordDocument;

import java.time.Instant;

public record AdminSupportPaymentDto(String id, String orderId, Long orderCode, String userId,
                                     String status, long amountVnd, String currency, String provider,
                                     String relatedOrderStatus, String reviewReason,
                                     Instant paidAt, Instant createdAt) {
    public static AdminSupportPaymentDto from(PaymentRecordDocument payment, PaymentOrderDocument order) {
        return new AdminSupportPaymentDto(payment.getId(), payment.getOrderId(),
                payment.getOrderCode(), payment.getUserId(),
                payment.getStatus(), payment.getAmountVnd(), payment.getCurrency(), payment.getProvider(),
                order == null || order.getStatus() == null ? null : order.getStatus().name(),
                order == null ? null : order.getReviewReason(), payment.getPaidAt(), payment.getCreatedAt());
    }
}
