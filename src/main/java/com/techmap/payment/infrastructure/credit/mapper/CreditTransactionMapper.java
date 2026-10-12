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
                doc.getDeletedAt());
    }

    public static CreditTransactionDocument toDocument(CreditTransaction tx) {
        return CreditTransactionDocument.builder()
                .id(tx.getId())
                .accountId(tx.getAccountId())
                .type(tx.getType())
                .amount(tx.getAmount())
                .featureType(tx.getFeatureType())
                .description(tx.getDescription())
                .referenceId(tx.getReferenceId())
                .active(tx.isActive())
                .deletedAt(tx.getDeletedAt())
                .build();
    }
}
