package com.techmap.payment.infrastructure.credit.mapper;

import com.techmap.payment.domain.credit.CreditTransaction;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionDocument;

public final class CreditTransactionMapper {

    private CreditTransactionMapper() {}

    public static CreditTransaction toDomain(CreditTransactionDocument doc) {
        return new CreditTransaction(
                doc.getId(),
                doc.getAccountId(),
                doc.getType(),
                doc.getAmount(),
                doc.getFeatureType(),
                doc.getDescription(),
                doc.getReferenceId(),
                doc.isActive(),
                doc.getCreatedAt(),
                doc.getUpdatedAt(),
                doc.getDeletedAt(),
                doc.getSource(), doc.getExpiresAt(), java.util.List.of(), doc.getRequestFingerprint(),
                doc.getRefundOfTransactionId());
    }

    public static CreditTransactionDocument toDocument(CreditTransaction tx) {
        return CreditTransactionDocument.builder()
                .id(tx.getId())
                .accountId(tx.getAccountId())
                .type(tx.getType())
                .amount(tx.getAmount())
                .featureType(tx.getFeatureType())
                .source(tx.getSource())
                .expiresAt(tx.getExpiresAt())
                .requestFingerprint(tx.getRequestFingerprint())
                .refundOfTransactionId(tx.getRefundOfTransactionId())
                .description(tx.getDescription())
                .referenceId(tx.getReferenceId())
                .active(tx.isActive())
                .deletedAt(tx.getDeletedAt())
                .build();
    }
}
