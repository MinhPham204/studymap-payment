package com.techmap.payment.presentation.admin.support.dto;

import com.techmap.payment.domain.credit.CreditSource;
import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.domain.credit.TransactionType;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentOrderDocument;

import java.time.Instant;

public record AdminSupportCreditLedgerDto(String id, String userId, TransactionType type,
                                          long amount, FeatureType featureType, CreditSource source,
                                          Instant expiresAt, Long relatedOrderCode,
                                          String relatedOrderStatus, Instant createdAt) {
    public static AdminSupportCreditLedgerDto from(String userId, CreditTransactionDocument transaction,
                                                   PaymentOrderDocument order) {
        return new AdminSupportCreditLedgerDto(transaction.getId(), userId, transaction.getType(),
                transaction.getAmount(), transaction.getFeatureType(), transaction.getSource(),
                transaction.getExpiresAt(), order == null ? null : order.getOrderCode(),
                order == null || order.getStatus() == null ? null : order.getStatus().name(),
                transaction.getCreatedAt());
    }
}
