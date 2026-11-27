package com.techmap.payment.presentation.credit.dto;

import com.techmap.payment.application.credit.port.in.ConsumeCreditsUseCase;
import com.techmap.payment.application.credit.port.in.GetBalanceUseCase;
import com.techmap.payment.application.credit.port.in.RefundCreditsUseCase;
import com.techmap.payment.domain.credit.CreditTransaction;

public final class CreditWebMapper {

    private CreditWebMapper() {}

    public static BalanceResponseDto toDto(GetBalanceUseCase.BalanceResponse response) {
        return new BalanceResponseDto(response.balance(), response.lifetimeEarned(), response.lifetimeSpent(),
                response.breakdown().stream().map(source -> new BalanceResponseDto.SourceBalanceDto(
                        source.source(), source.balance(), source.nextExpiryAt())).toList());
    }

    public static TransactionResponseDto toDto(CreditTransaction tx) {
        return new TransactionResponseDto(
                tx.getId(), tx.getAccountId(), tx.getType(), tx.getAmount(),
                tx.getFeatureType(), tx.getDescription(), tx.getReferenceId(), tx.getCreatedAt(),
                tx.getSource(), tx.getExpiresAt(), tx.getAllocations().stream()
                .map(allocation -> new TransactionResponseDto.AllocationDto(allocation.source(),
                        allocation.amount(), allocation.expiresAt())).toList());
    }

    public static ConsumeResponseDto toDto(ConsumeCreditsUseCase.ConsumeResponse response) {
        return new ConsumeResponseDto(response.newBalance(), response.transactionId());
    }

    public static RefundResponseDto toDto(RefundCreditsUseCase.RefundResponse response) {
        return new RefundResponseDto(response.newBalance(), response.transactionId(), response.refundedAmount());
    }

    public static RefundCreditsUseCase.RefundCommand toCommand(RefundCreditsRequest req) {
        return new RefundCreditsUseCase.RefundCommand(
                req.userId(), req.originalReferenceId(), req.refundReferenceId(), req.reason());
    }

    public static ConsumeCreditsUseCase.ConsumeCommand toCommand(ConsumeCreditsRequest req) {
        return new ConsumeCreditsUseCase.ConsumeCommand(
                req.userId(), req.featureType(), req.amount(), req.referenceId(), req.description());
    }
}
