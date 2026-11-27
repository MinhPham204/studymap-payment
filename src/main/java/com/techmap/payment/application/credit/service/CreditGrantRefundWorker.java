package com.techmap.payment.application.credit.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.credit.port.in.RefundCreditsUseCase;
import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.application.credit.port.out.CreditTransactionPersistencePort;
import com.techmap.payment.domain.credit.CreditAllocation;
import com.techmap.payment.domain.credit.CreditGrantStatus;
import com.techmap.payment.domain.credit.CreditSource;
import com.techmap.payment.domain.credit.CreditTransaction;
import com.techmap.payment.domain.credit.TransactionType;
import com.techmap.payment.infrastructure.config.RabbitConfig;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantRepository;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionAllocationDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionAllocationRepository;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxDocument;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxRepository;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Returns the credit of one USAGE row to the grants it was taken from. Grant, ledger, allocation and outbox
 * writes share one transaction, mirroring {@link CreditGrantDebitWorker}.
 */
@Service
@RequiredArgsConstructor
public class CreditGrantRefundWorker {
    private final CreditGrantRepository grantRepository;
    private final CreditTransactionAllocationRepository allocationRepository;
    private final EntitlementPeriodRepository entitlementPeriodRepository;
    private final CreditAccountPersistencePort accountPort;
    private final CreditTransactionPersistencePort transactionPort;
    private final PaymentOutboxRepository outboxRepository;

    @Transactional
    public RefundCreditsUseCase.RefundResponse refund(RefundCreditsUseCase.RefundCommand command,
                                                      CreditTransaction usage, String requestFingerprint) {
        Instant now = Instant.now();
        var account = accountPort.findByUserId(command.userId())
                .filter(candidate -> candidate.getId().equals(usage.getAccountId()))
                .orElseThrow(() -> new AppException(ErrorCode.CREDIT_TRANSACTION_NOT_FOUND));
        // Checked inside the transaction on every attempt: another refund may have committed since the caller looked.
        if (transactionPort.findRefundOf(usage.getId()).isPresent()) {
            throw new DuplicateKeyException("This debit has already been refunded");
        }

        long refunded = 0;
        List<CreditAllocation> historyAllocations = new ArrayList<>();
        List<CreditTransactionAllocationDocument> allocationDocs = new ArrayList<>();
        for (CreditTransactionAllocationDocument spent : allocationRepository
                .findByTransactionIdOrderByCreatedAtAsc(usage.getId())) {
            CreditGrantDocument grant = grantRepository.findById(spent.getGrantId()).orElse(null);
            if (grant == null || !isRestorable(grant, now)) continue;
            // Never push a grant above what it was issued with, even if the ledger is inconsistent.
            long restorable = Math.min(spent.getAmount(), grant.getOriginalAmount() - grant.getRemainingAmount());
            if (restorable <= 0) continue;
            grant.setRemainingAmount(grant.getRemainingAmount() + restorable);
            if (grant.getStatus() == CreditGrantStatus.DEPLETED) grant.setStatus(CreditGrantStatus.ACTIVE);
            grantRepository.save(grant);
            restorePeriodUsage(grant, restorable);
            refunded += restorable;
            historyAllocations.add(new CreditAllocation(grant.getSource(), restorable, grant.getExpiresAt()));
            allocationDocs.add(CreditTransactionAllocationDocument.builder()
                    .grantId(grant.getId()).source(grant.getSource()).amount(restorable).build());
        }

        Instant createdAt = Instant.now();
        CreditSource source = historyAllocations.stream().map(CreditAllocation::source).distinct().count() == 1
                ? historyAllocations.getFirst().source() : null;
        CreditTransaction ledger = transactionPort.save(new CreditTransaction(null, account.getId(),
                TransactionType.REFUND, refunded, usage.getFeatureType(), describe(command),
                command.refundReferenceId(), true, createdAt, createdAt, null, source, null,
                historyAllocations, requestFingerprint, usage.getId()));
        for (CreditTransactionAllocationDocument allocation : allocationDocs) {
            allocation.setTransactionId(ledger.getId());
        }
        allocationRepository.saveAll(allocationDocs);

        var updated = accountPort.updateBalanceProjection(command.userId(), account.getBalance() + refunded, -refunded);
        String eventId = "credit-refund:" + command.refundReferenceId();
        outboxRepository.save(PaymentOutboxDocument.builder().eventId(eventId).eventType("credit.refunded")
                .routingKey(RabbitConfig.ROUTING_KEY_CREDIT_REFUNDED).aggregateId(command.userId())
                .payload(Map.of("eventId", eventId, "userId", command.userId(), "amount", refunded,
                        "featureType", String.valueOf(usage.getFeatureType()),
                        "originalReferenceId", command.originalReferenceId(), "timestamp", createdAt.toString()))
                .status("PENDING").attemptCount(0).nextAttemptAt(createdAt).build());
        return new RefundCreditsUseCase.RefundResponse(updated.getBalance(), ledger.getId(), refunded);
    }

    private boolean isRestorable(CreditGrantDocument grant, Instant now) {
        if (grant.getStatus() == CreditGrantStatus.EXPIRED || grant.getStatus() == CreditGrantStatus.REVOKED) return false;
        return grant.getExpiresAt() == null || grant.getExpiresAt().isAfter(now);
    }

    private void restorePeriodUsage(CreditGrantDocument grant, long amount) {
        if ((grant.getSource() != CreditSource.PRO && grant.getSource() != CreditSource.FREE)
                || grant.getPeriodId() == null) return;
        entitlementPeriodRepository.findByPeriodId(grant.getPeriodId())
                .filter(period -> "ACTIVE".equals(period.getStatus()))
                .ifPresent(period -> {
                    period.setCreditUsed(Math.max(0, period.getCreditUsed() - amount));
                    entitlementPeriodRepository.save(period);
                });
    }

    private String describe(RefundCreditsUseCase.RefundCommand command) {
        String reason = command.reason() == null || command.reason().isBlank() ? "" : " " + command.reason().strip();
        String text = "Refund of " + command.originalReferenceId() + reason;
        return text.length() <= 500 ? text : text.substring(0, 500);
    }
}
