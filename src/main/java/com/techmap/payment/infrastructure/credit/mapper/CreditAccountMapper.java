package com.techmap.payment.infrastructure.credit.mapper;

import com.techmap.payment.domain.credit.CreditAccount;
import com.techmap.payment.infrastructure.credit.persistence.CreditAccountDocument;

public final class CreditAccountMapper {

    private CreditAccountMapper() {}

    public static CreditAccount toDomain(CreditAccountDocument doc) {
        return new CreditAccount(
                doc.getId(),
                doc.getUserId(),
                doc.getBalance(),
                doc.getLifetimeEarned(),
                doc.getLifetimeSpent(),
                doc.isActive(),
                doc.getCreatedAt(),
                doc.getUpdatedAt(),
                doc.getDeletedAt());
    }

    public static CreditAccountDocument toDocument(CreditAccount account) {
        return CreditAccountDocument.builder()
                .id(account.getId())
                .userId(account.getUserId())
                .balance(account.getBalance())
                .lifetimeEarned(account.getLifetimeEarned())
                .lifetimeSpent(account.getLifetimeSpent())
                .active(account.isActive())
                .deletedAt(account.getDeletedAt())
                .build();
    }
}
