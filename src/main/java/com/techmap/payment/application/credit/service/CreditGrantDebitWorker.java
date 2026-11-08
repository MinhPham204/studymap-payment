package com.techmap.payment.application.credit.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.credit.port.in.ConsumeCreditsUseCase;
import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.application.credit.port.out.CreditTransactionPersistencePort;
import com.techmap.payment.domain.credit.CreditAllocation;
import com.techmap.payment.domain.credit.CreditGrantStatus;
import com.techmap.payment.domain.credit.CreditSource;
import com.techmap.payment.domain.credit.CreditTransaction;
import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.domain.credit.TransactionType;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.application.credit.service.MonthlyFreeCreditService;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantRepository;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionAllocationDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionAllocationRepository;
import com.techmap.payment.infrastructure.config.RabbitConfig;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxDocument;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxRepository;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CreditGrantDebitWorker {
    private final CreditGrantRepository grantRepository;
    private final CreditTransactionAllocationRepository allocationRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final EntitlementPeriodRepository entitlementPeriodRepository;
    private final CreditAccountPersistencePort accountPort;
    private final CreditTransactionPersistencePort transactionPort;
    private final PaymentOutboxRepository outboxRepository;
    private final MonthlyFreeCreditService monthlyFreeCreditService;

    @Transactional
    public ConsumeCreditsUseCase.ConsumeResponse debit(ConsumeCreditsUseCase.ConsumeCommand command,
                                                       String requestFingerprint) {
        Instant now = Instant.now();
        monthlyFreeCreditService.ensureCurrentPeriod(command.userId(), now);
        var account = accountPort.findOrCreateByUserId(command.userId());
        CreditSource entitlementSource = subscriptionRepository.findByUserIdAndActiveTrue(command.userId())
                .filter(subscription -> subscription.getPlanType() != null && subscription.getPlanType().isPaid()
                        && subscription.getStatus() == SubscriptionStatus.ACTIVE
                        && subscription.getCurrentPeriodStart() != null
                        && !subscription.getCurrentPeriodStart().isAfter(now)
                        && subscription.getCurrentPeriodEnd() != null
                        && subscription.getCurrentPeriodEnd().isAfter(now))
                .map(ignored -> CreditSource.PRO)
                .orElse(CreditSource.FREE);

        List<CreditGrantDocument> prioritized = new ArrayList<>();
        List<CreditGrantDocument> entitlementGrants = availableGrants(command.userId(), entitlementSource, now);
        if (entitlementSource == CreditSource.PRO) {
            entitlementGrants = entitlementGrants.stream().filter(grant -> !hasActiveUpgradeHold(grant, now)).toList();
        }
        prioritized.addAll(entitlementGrants);
        prioritized.addAll(availableGrants(command.userId(), CreditSource.PURCHASE, now));
        long totalAvailable = prioritized.stream().mapToLong(CreditGrantDocument::getRemainingAmount).sum();
        if (totalAvailable < command.amount()) throw new AppException(ErrorCode.INSUFFICIENT_CREDITS);

        long remainingToDebit = command.amount();
        List<CreditTransactionAllocationDocument> allocationDocs = new ArrayList<>();
        List<CreditAllocation> historyAllocations = new ArrayList<>();
        for (CreditGrantDocument grant : prioritized) {
            if (remainingToDebit == 0) break;
            long allocated = Math.min(remainingToDebit, grant.getRemainingAmount());
            grant.setRemainingAmount(grant.getRemainingAmount() - allocated);
            if (grant.getRemainingAmount() == 0) grant.setStatus(CreditGrantStatus.DEPLETED);
            grantRepository.save(grant);
            if ((grant.getSource() == CreditSource.PRO || grant.getSource() == CreditSource.FREE)
                    && grant.getPeriodId() != null) {
                entitlementPeriodRepository.findByPeriodId(grant.getPeriodId())
                        .filter(period -> "ACTIVE".equals(period.getStatus()))
                        .ifPresent(period -> {
                            period.setCreditUsed(period.getCreditUsed() + allocated);
                            entitlementPeriodRepository.save(period);
                        });
            }
            remainingToDebit -= allocated;
            allocationDocs.add(CreditTransactionAllocationDocument.builder()
                    .grantId(grant.getId()).source(grant.getSource()).amount(allocated).build());
            historyAllocations.add(new CreditAllocation(grant.getSource(), allocated, grant.getExpiresAt()));
        }

        Instant createdAt = Instant.now();
        CreditSource transactionSource = historyAllocations.stream().map(CreditAllocation::source).distinct()
                .count() == 1 ? historyAllocations.getFirst().source() : null;
        CreditTransaction ledger = transactionPort.save(new CreditTransaction(null, account.getId(),
                TransactionType.USAGE, -command.amount(), command.featureType(), command.description(),
                command.referenceId(), true, createdAt, createdAt, null, transactionSource, null,
                historyAllocations, requestFingerprint));
        for (CreditTransactionAllocationDocument allocation : allocationDocs) {
            allocation.setTransactionId(ledger.getId());
        }
        allocationRepository.saveAll(allocationDocs);

        long newBalance = totalAvailable - command.amount();
        var updatedAccount = accountPort.updateBalanceProjection(command.userId(), newBalance, command.amount());
        String eventId = "credit-usage:" + command.referenceId();
        outboxRepository.save(PaymentOutboxDocument.builder().eventId(eventId).eventType("credit.consumed")
                .routingKey(RabbitConfig.ROUTING_KEY_CREDIT_CONSUMED).aggregateId(command.userId())
                .payload(java.util.Map.of("eventId", eventId, "userId", command.userId(),
                        "amount", command.amount(), "featureType", command.featureType().name(),
                        "timestamp", createdAt.toString()))
                .status("PENDING").attemptCount(0).nextAttemptAt(createdAt).build());
        return new ConsumeCreditsUseCase.ConsumeResponse(updatedAccount.getBalance(), ledger.getId());
    }

    private List<CreditGrantDocument> availableGrants(String userId, CreditSource source, Instant now) {
        List<CreditGrantDocument> available = new ArrayList<>(grantRepository
                .findByUserIdAndSourceAndStatusAndStartsAtLessThanEqualAndRemainingAmountGreaterThanAndExpiresAtAfterOrderByExpiresAtAsc(
                        userId, source, CreditGrantStatus.ACTIVE, now, 0, now));
        available.addAll(grantRepository
                .findByUserIdAndSourceAndStatusAndStartsAtLessThanEqualAndRemainingAmountGreaterThanAndExpiresAtIsNull(
                        userId, source, CreditGrantStatus.ACTIVE, now, 0));
        return available;
    }

    private boolean hasActiveUpgradeHold(CreditGrantDocument grant, Instant now) {
        if (grant.getOrderId() == null) return false;
        EntitlementPeriodDocument period = entitlementPeriodRepository.findBySourceOrderId(grant.getOrderId()).orElse(null);
        if (period == null || period.getReservedUpgradeOrderId() == null) return false;
        if (period.getReservedUpgradeExpiresAt() != null && !period.getReservedUpgradeExpiresAt().isAfter(now)) {
            period.setReservedUpgradeOrderId(null);
            period.setReservedUpgradeValueVnd(0);
            period.setReservedUpgradeExpiresAt(null);
            entitlementPeriodRepository.save(period);
            return false;
        }
        return true;
    }
}
