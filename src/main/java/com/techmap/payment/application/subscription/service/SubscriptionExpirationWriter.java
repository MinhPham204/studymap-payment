package com.techmap.payment.application.subscription.service;

import com.techmap.payment.domain.credit.CreditGrantStatus;
import com.techmap.payment.domain.credit.CreditSource;
import com.techmap.payment.domain.credit.TransactionType;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.config.RabbitConfig;
import com.techmap.payment.infrastructure.credit.persistence.CreditAccountDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditAccountRepository;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantRepository;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionRepository;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxDocument;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxRepository;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderDocument;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderRepository;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SubscriptionExpirationWriter {
    private final MongoTemplate mongoTemplate;
    private final CreditGrantRepository grantRepository;
    private final CreditAccountRepository accountRepository;
    private final CreditTransactionRepository transactionRepository;
    private final PaymentOutboxRepository outboxRepository;
    private final RenewalReminderRepository reminderRepository;

    @Transactional
    public boolean expire(String subscriptionId, String userId, Instant expectedPeriodEnd, Instant now) {
        Query claim = Query.query(Criteria.where("_id").is(subscriptionId)
                .and("user_id").is(userId).and("is_active").is(true)
                .and("plan_type").nin(PlanType.FREE)
                .and("status").in(SubscriptionStatus.ACTIVE, SubscriptionStatus.PAST_DUE, SubscriptionStatus.CANCELLED)
                .and("current_period_end").lte(now));
        Update transition = new Update().set("plan_type", PlanType.FREE)
                .set("status", SubscriptionStatus.ACTIVE).set("current_period_start", now)
                .unset("current_period_end").set("cancel_at_period_end", false)
                .set("updated_at", now);
        SubscriptionDocument updated = mongoTemplate.findAndModify(claim, transition,
                FindAndModifyOptions.options().returnNew(true), SubscriptionDocument.class);
        if (updated == null) return false;

        var expiredGrants = grantRepository.findByUserIdAndSourceAndStatusAndExpiresAtLessThanEqualAndRemainingAmountGreaterThan(
                userId, CreditSource.PRO, CreditGrantStatus.ACTIVE, now, 0);
        CreditAccountDocument account = accountRepository.findByUserIdAndActiveTrue(userId).orElse(null);
        long expiredAmount = 0;
        for (CreditGrantDocument grant : expiredGrants) {
            if (grant.getStartsAt() == null || grant.getStartsAt().isAfter(now) || grant.getRemainingAmount() <= 0) continue;
            long remaining = grant.getRemainingAmount();
            grant.setRemainingAmount(0);
            grant.setStatus(CreditGrantStatus.EXPIRED);
            grantRepository.save(grant);
            expiredAmount += remaining;
            if (account != null) {
                transactionRepository.save(CreditTransactionDocument.builder()
                        .accountId(account.getId()).type(TransactionType.EXPIRATION).amount(remaining)
                        .source(CreditSource.PRO).expiresAt(now)
                        .description("PRO credit expired at the end of its billing period")
                        .referenceId("grant-expired:" + grant.getGrantKey()).active(true).build());
            }
        }
        if (account != null && expiredAmount > 0) {
            account.setBalance(Math.max(0, account.getBalance() - expiredAmount));
            accountRepository.save(account);
        }

        String eventId = "subscription-expired:" + subscriptionId + ":" + expectedPeriodEnd.toEpochMilli();
        if (reminderRepository.findByUserIdAndExpiredPeriodEnd(userId, expectedPeriodEnd).isEmpty()) {
            reminderRepository.save(RenewalReminderDocument.builder().userId(userId)
                    .expiredPeriodEnd(expectedPeriodEnd).eventId(eventId).status(RenewalReminderStatus.ACTIVE)
                    .emailStatus("PENDING").notificationStatus("PENDING").build());
        }
        outboxRepository.save(PaymentOutboxDocument.builder().eventId(eventId).eventType("subscription.expired")
                .routingKey(RabbitConfig.ROUTING_KEY_SUBSCRIPTION_EXPIRED).aggregateId(userId)
                .payload(Map.of("eventId", eventId, "userId", userId, "subscriptionId", subscriptionId,
                        "planType", PlanType.PRO.name(),
                        "periodEnd", expectedPeriodEnd.toString(), "expiredAt", now.toString()))
                .status("PENDING").attemptCount(0).nextAttemptAt(now).build());
        return true;
    }
}
