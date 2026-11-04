package com.techmap.payment.application.payment.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.domain.credit.CreditGrantStatus;
import com.techmap.payment.domain.credit.CreditSource;
import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.domain.credit.TransactionType;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.credit.persistence.CreditAccountDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditAccountRepository;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantRepository;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionRepository;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxDocument;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxRepository;
import com.techmap.payment.infrastructure.payment.persistence.PaymentRecordDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentRecordRepository;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderRepository;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class PaymentFulfillmentService {
    private final PaymentOrderPersistencePort orderPersistence;
    private final PaymentRecordRepository paymentRepository;
    private final CreditGrantRepository grantRepository;
    private final CreditAccountRepository accountRepository;
    private final CreditTransactionRepository creditTransactionRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final RenewalReminderRepository renewalReminderRepository;
    private final PaymentOutboxRepository outboxRepository;

    @Transactional
    public String fulfill(PaymentGatewayPort.PaymentNotification notification) {
        PaymentOrder order = orderPersistence.findByOrderCode(notification.orderCode())
                .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_ORDER_NOT_FOUND));

        if (!notification.success() || !"00".equals(notification.status())
                || notification.amountVnd() != order.productSnapshot().amountVnd()
                || !"VND".equalsIgnoreCase(notification.currency())) {
            saveReviewRequired(order, "PAYOS_FULFILLMENT_VALIDATION_MISMATCH");
            return "REVIEW_REQUIRED";
        }
        if (notification.providerTransactionId() == null || notification.providerTransactionId().isBlank()) {
            saveReviewRequired(order, "PAYOS_TRANSACTION_REFERENCE_MISSING");
            return "REVIEW_REQUIRED";
        }
        if (order.status() == PaymentOrderStatus.FULFILLED) {
            return paymentRepository.findByOrderId(order.id())
                    .filter(payment -> payment.getProviderTransactionId().equals(notification.providerTransactionId()))
                    .map(ignored -> "ALREADY_FULFILLED")
                    .orElseGet(() -> {
                        saveReviewRequired(order, "FULFILLED_ORDER_PAYMENT_MISMATCH");
                        return "REVIEW_REQUIRED";
                    });
        }
        if (order.status() == PaymentOrderStatus.REVIEW_REQUIRED
                || (order.status() != PaymentOrderStatus.PENDING
                && order.status() != PaymentOrderStatus.PAID
                && order.status() != PaymentOrderStatus.CANCELLED
                && order.status() != PaymentOrderStatus.EXPIRED)) {
            return "ORDER_STATE_CONFLICT";
        }

        var existingPayment = paymentRepository.findByOrderId(order.id());
        if (existingPayment.isPresent()) {
            PaymentRecordDocument payment = existingPayment.get();
            if (payment.getProviderTransactionId().equals(notification.providerTransactionId())
                    && payment.getAmountVnd() == notification.amountVnd()) {
                return "ALREADY_FULFILLED";
            }
            saveReviewRequired(order, "MULTIPLE_OR_CONFLICTING_PAYMENTS");
            return "REVIEW_REQUIRED";
        }

        Instant paidAt = notification.paidAt() == null ? Instant.now() : notification.paidAt();
        PaymentRecordDocument payment = paymentRepository.save(PaymentRecordDocument.builder()
                .orderId(order.id())
                .providerTransactionId(notification.providerTransactionId())
                .orderCode(order.orderCode())
                .userId(order.userId())
                .provider("PAYOS")
                .amountVnd(notification.amountVnd())
                .currency("VND")
                .status("PAID")
                .paymentLinkId(notification.paymentLinkId())
                .paidAt(paidAt)
                .build());

        CreditSource source = order.orderType() == PaymentOrderType.PRO_PERIOD ? CreditSource.PRO : CreditSource.PURCHASE;
        CreditGrantDocument grant = grantRepository.save(createGrant(order, source, paidAt));
        boolean grantAvailable = !grant.getStartsAt().isAfter(paidAt)
                && (grant.getExpiresAt() == null || grant.getExpiresAt().isAfter(paidAt));
        CreditAccountDocument account = accountRepository.findByUserIdAndActiveTrue(order.userId())
                .orElseGet(() -> CreditAccountDocument.builder().userId(order.userId()).active(true).build());
        if (grantAvailable) account.setBalance(account.getBalance() + grant.getOriginalAmount());
        account.setLifetimeEarned(account.getLifetimeEarned() + grant.getOriginalAmount());
        account = accountRepository.save(account);

        creditTransactionRepository.save(CreditTransactionDocument.builder()
                .accountId(account.getId())
                .type(order.orderType() == PaymentOrderType.CREDIT_TOP_UP ? TransactionType.PURCHASE : TransactionType.BONUS)
                .amount(grant.getOriginalAmount())
                .featureType((FeatureType) null)
                .source(source)
                .expiresAt(grant.getExpiresAt())
                .description("Credit grant from payment order " + order.orderCode())
                .referenceId("payment-order:" + order.orderCode())
                .active(true)
                .build());

        if (order.orderType() == PaymentOrderType.PRO_PERIOD) {
            activatePro(order, paidAt);
            createOutbox(order, "subscription.created", "subscription.created", Map.of(
                    "eventId", eventId(order, "subscription.created"), "userId", order.userId(),
                    "planType", PlanType.PRO.name(), "orderCode", order.orderCode(),
                    "periodStart", grant.getStartsAt().toString(), "periodEnd", grant.getExpiresAt().toString()));
        }
        createOutbox(order, "credit.granted", "credit.granted", Map.of(
                "eventId", eventId(order, "credit.granted"), "userId", order.userId(),
                "amount", grant.getOriginalAmount(), "source", source.name(), "orderCode", order.orderCode()));
        createOutbox(order, "payment.fulfilled", "payment.fulfilled", Map.of(
                "eventId", eventId(order, "payment.fulfilled"), "userId", order.userId(),
                "orderCode", order.orderCode(), "orderType", order.orderType().name(),
                "amountVnd", order.productSnapshot().amountVnd(), "providerTransactionId", payment.getProviderTransactionId()));

        orderPersistence.save(copyWithStatus(order, PaymentOrderStatus.FULFILLED, paidAt, null));
        return "FULFILLED";
    }

    private CreditGrantDocument createGrant(PaymentOrder order, CreditSource source, Instant paidAt) {
        Instant startsAt = paidAt;
        Instant expiresAt = null;
        if (source == CreditSource.PRO) {
            SubscriptionDocument current = subscriptionRepository.findByUserIdAndActiveTrue(order.userId()).orElse(null);
            if (current != null && current.getPlanType() == PlanType.PRO
                    && current.getStatus() == SubscriptionStatus.ACTIVE
                    && current.getCurrentPeriodEnd() != null && current.getCurrentPeriodEnd().isAfter(paidAt)) {
                startsAt = current.getCurrentPeriodEnd();
            }
            expiresAt = addPlanPeriod(startsAt, order.productSnapshot().periodUnit().name(),
                    order.productSnapshot().periodCount());
        }
        String grantKey = source.name() + ":" + order.id();
        return CreditGrantDocument.builder()
                .userId(order.userId()).source(source)
                .originalAmount(order.productSnapshot().creditAmount())
                .remainingAmount(order.productSnapshot().creditAmount())
                .startsAt(startsAt).expiresAt(expiresAt)
                .periodKey(null).orderId(order.id()).grantKey(grantKey)
                .status(CreditGrantStatus.ACTIVE).build();
    }

    private void activatePro(PaymentOrder order, Instant paidAt) {
        SubscriptionDocument subscription = subscriptionRepository.findByUserIdAndActiveTrue(order.userId())
                .orElseGet(() -> SubscriptionDocument.builder().userId(order.userId()).active(true).build());
        if (subscription.getPlanType() == PlanType.PRO && subscription.getCurrentPeriodEnd() != null
                && !subscription.getCurrentPeriodEnd().isAfter(paidAt)) {
            renewalReminderRepository.findByUserIdAndExpiredPeriodEnd(order.userId(), subscription.getCurrentPeriodEnd())
                    .filter(reminder -> reminder.getStatus() == RenewalReminderStatus.ACTIVE
                            || reminder.getStatus() == RenewalReminderStatus.SNOOZED)
                    .ifPresent(reminder -> {
                        reminder.setStatus(RenewalReminderStatus.PAID);
                        reminder.setSnoozedUntil(null);
                        renewalReminderRepository.save(reminder);
                    });
        }
        Instant start = paidAt;
        if (subscription.getPlanType() == PlanType.PRO && subscription.getStatus() == SubscriptionStatus.ACTIVE
                && subscription.getCurrentPeriodEnd() != null && subscription.getCurrentPeriodEnd().isAfter(paidAt)) {
            start = subscription.getCurrentPeriodStart() == null ? paidAt : subscription.getCurrentPeriodStart();
        }
        CreditGrantDocument grant = grantRepository.findByGrantKey(CreditSource.PRO.name() + ":" + order.id())
                .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_FULFILLMENT_CONFLICT));
        expireFreeGrants(order.userId(), paidAt);
        subscription.setPlanType(PlanType.PRO);
        subscription.setStatus(SubscriptionStatus.ACTIVE);
        subscription.setCurrentPeriodStart(start);
        subscription.setCurrentPeriodEnd(grant.getExpiresAt());
        subscription.setCancelAtPeriodEnd(false);
        subscription.setActive(true);
        subscription.setDeletedAt(null);
        subscriptionRepository.save(subscription);
    }

    private void expireFreeGrants(String userId, Instant at) {
        var freeGrants = grantRepository.findByUserIdAndSourceAndStatusAndRemainingAmountGreaterThanAndStartsAtLessThanEqual(
                userId, CreditSource.FREE, CreditGrantStatus.ACTIVE, 0, at);
        long expiredAmount = 0;
        CreditAccountDocument account = accountRepository.findByUserIdAndActiveTrue(userId).orElse(null);
        for (CreditGrantDocument freeGrant : freeGrants) {
            if (freeGrant.getExpiresAt() != null && !freeGrant.getExpiresAt().isAfter(at)) continue;
            long remaining = freeGrant.getRemainingAmount();
            if (remaining <= 0) continue;
            freeGrant.setRemainingAmount(0);
            freeGrant.setStatus(CreditGrantStatus.EXPIRED);
            grantRepository.save(freeGrant);
            expiredAmount += remaining;
            if (account != null) {
                creditTransactionRepository.save(CreditTransactionDocument.builder()
                        .accountId(account.getId()).type(TransactionType.EXPIRATION).amount(remaining)
                        .source(CreditSource.FREE).expiresAt(at)
                        .description("FREE credit expired when PRO period started")
                        .referenceId("grant-expired:" + freeGrant.getGrantKey()).active(true).build());
            }
        }
        if (account != null && expiredAmount > 0) {
            account.setBalance(Math.max(0, account.getBalance() - expiredAmount));
            accountRepository.save(account);
        }
    }

    private Instant addPlanPeriod(Instant start, String unit, int count) {
        return switch (unit) {
            case "YEAR" -> start.atZone(ZoneOffset.UTC).plus(count, ChronoUnit.YEARS).toInstant();
            case "MONTH" -> start.atZone(ZoneOffset.UTC).plus(count, ChronoUnit.MONTHS).toInstant();
            default -> throw new AppException(ErrorCode.PAYMENT_FULFILLMENT_CONFLICT);
        };
    }

    private void createOutbox(PaymentOrder order, String type, String routingKey, Map<String, Object> payload) {
        outboxRepository.save(PaymentOutboxDocument.builder()
                .eventId(eventId(order, type)).eventType(type).routingKey(routingKey)
                .aggregateId(order.id()).payload(payload).status("PENDING")
                .attemptCount(0).nextAttemptAt(Instant.now()).build());
    }

    private String eventId(PaymentOrder order, String type) {
        return "payment-order:" + order.orderCode() + ":" + type;
    }

    private void saveReviewRequired(PaymentOrder order, String reason) {
        orderPersistence.save(copyWithStatus(order, PaymentOrderStatus.REVIEW_REQUIRED, order.paidAt(), reason));
    }

    private PaymentOrder copyWithStatus(PaymentOrder order, PaymentOrderStatus status,
                                        Instant paidAt, String reviewReason) {
        return new PaymentOrder(order.id(), order.orderCode(), order.userId(), order.orderType(),
                order.productSnapshot(), status, order.provider(), order.paymentLinkId(), order.checkoutUrl(),
                order.linkExpiresAt(), paidAt, status == PaymentOrderStatus.FULFILLED ? Instant.now() : order.fulfilledAt(),
                reviewReason, order.requestKey(), order.requestFingerprint(), order.createdAt(), Instant.now(), order.version());
    }
}
