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
import com.techmap.payment.domain.subscription.BillingChannel;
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
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import com.techmap.payment.infrastructure.subscription.persistence.PlanUpgradeValueLedgerDocument;
import com.techmap.payment.infrastructure.subscription.persistence.PlanUpgradeValueLedgerRepository;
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
    private final EntitlementPeriodRepository entitlementPeriodRepository;
    private final PlanUpgradeValueLedgerRepository upgradeLedgerRepository;
    private final RenewalReminderRepository renewalReminderRepository;
    private final PaymentOutboxRepository outboxRepository;

    @Transactional
    public String fulfill(PaymentGatewayPort.PaymentNotification notification) {
        PaymentOrder order = orderPersistence.findByOrderCode(notification.orderCode())
                .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_ORDER_NOT_FOUND));

        String provider = notification.provider() == null ? PaymentGatewayPort.PaymentNotification.PROVIDER_PAYOS
                : notification.provider().toUpperCase();
        if (!notification.success()
                || notification.amountVnd() != order.productSnapshot().amountVnd()
                || !"VND".equalsIgnoreCase(notification.currency())) {
            saveReviewRequired(order, provider + "_FULFILLMENT_VALIDATION_MISMATCH");
            return "REVIEW_REQUIRED";
        }
        if (notification.providerTransactionId() == null || notification.providerTransactionId().isBlank()) {
            saveReviewRequired(order, provider + "_TRANSACTION_REFERENCE_MISSING");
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
        if (order.orderType() == PaymentOrderType.PLAN_UPGRADE && !hasValidUpgradeReservation(order,
                notification.paidAt() == null ? Instant.now() : notification.paidAt())) {
            saveReviewRequired(order, "UPGRADE_RESERVATION_MISSING_OR_STALE");
            return "REVIEW_REQUIRED";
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
                .provider(provider)
                .amountVnd(notification.amountVnd())
                .currency("VND")
                .status("PAID")
                .paymentLinkId(notification.paymentLinkId())
                .paidAt(paidAt)
                .build());

        CreditSource source = order.orderType() == PaymentOrderType.CREDIT_TOP_UP ? CreditSource.PURCHASE : CreditSource.PRO;
        CreditGrantDocument grant = grantRepository.save(createGrant(order, source, paidAt, notification));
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

        if (order.orderType() == PaymentOrderType.PRO_PERIOD || order.orderType() == PaymentOrderType.PLAN_UPGRADE) {
            activatePro(order, paidAt, notification, provider);
            CreditGrantDocument periodGrant = grantRepository.findByGrantKey(CreditSource.PRO.name() + ":" + order.id())
                    .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_FULFILLMENT_CONFLICT));
            EntitlementPeriodDocument newPeriod = entitlementPeriodRepository.findBySourceOrderId(order.id()).orElseGet(() ->
                    entitlementPeriodRepository.save(EntitlementPeriodDocument.builder()
                            .periodId(order.id()).userId(order.userId())
                            .subscriptionId(subscriptionRepository.findByUserIdAndActiveTrue(order.userId())
                                    .map(SubscriptionDocument::getId).orElse(null))
                            .sourceOrderId(order.id()).planCode(order.productSnapshot().productCode())
                            .planType(order.productSnapshot().planType()).status("ACTIVE")
                            .periodStart(periodGrant.getStartsAt()).periodEnd(periodGrant.getExpiresAt())
                            .priceVnd(order.productSnapshot().listPriceVnd())
                            .cashPaidVnd(order.productSnapshot().amountVnd())
                            .carryInVnd(order.productSnapshot().carryInVnd())
                            .creditQuota(order.productSnapshot().creditAmount())
                            .uploadQuotaBytes(Math.multiplyExact((long) order.productSnapshot().storageGb(), 1_073_741_824L))
                            .roadmapQuota(order.productSnapshot().maxRoadmaps())
                            .creditWeightPercent(50).uploadWeightPercent(30).roadmapWeightPercent(20)
                            .creditUsed(0).uploadUsedBytes(0).roadmapsCreated(0)
                            .creditReserved(0).uploadReservedBytes(0).roadmapsReserved(0).build()));
            if (order.orderType() == PaymentOrderType.PLAN_UPGRADE) {
                entitlementPeriodRepository.findByPeriodId(order.productSnapshot().sourcePeriodId()).ifPresent(oldPeriod -> {
                    oldPeriod.setStatus("UPGRADED");
                    oldPeriod.setReservedUpgradeOrderId(null);
                    oldPeriod.setReservedUpgradeValueVnd(0);
                    oldPeriod.setReservedUpgradeExpiresAt(null);
                    entitlementPeriodRepository.save(oldPeriod);
                });
                upgradeLedgerRepository.findByOrderId(order.id()).orElseGet(() -> upgradeLedgerRepository.save(
                        PlanUpgradeValueLedgerDocument.builder().orderId(order.id()).userId(order.userId())
                                .fromPeriodId(order.productSnapshot().sourcePeriodId()).toPeriodId(newPeriod.getPeriodId())
                                .carriedValueVnd(order.productSnapshot().carryInVnd())
                                .cashPaidVnd(order.productSnapshot().amountVnd())
                                .destinationValueVnd(order.productSnapshot().listPriceVnd()).createdAt(paidAt).build()));
            }
            createOutbox(order, "subscription.created", "subscription.created", Map.of(
                    "eventId", eventId(order, "subscription.created"), "userId", order.userId(),
                    "planType", order.productSnapshot().planType().name(), "orderCode", order.orderCode(),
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

    private boolean hasValidUpgradeReservation(PaymentOrder order, Instant paidAt) {
        var snapshot = order.productSnapshot();
        if (snapshot.sourcePeriodId() == null) return false;
        var oldPeriod = entitlementPeriodRepository.findByPeriodId(snapshot.sourcePeriodId()).orElse(null);
        return oldPeriod != null && order.userId().equals(oldPeriod.getUserId())
                && "ACTIVE".equals(oldPeriod.getStatus())
                && (order.userId() + ":" + order.requestKey()).equals(oldPeriod.getReservedUpgradeOrderId())
                && oldPeriod.getReservedUpgradeValueVnd() == snapshot.carryInVnd()
                && oldPeriod.getReservedUpgradeExpiresAt() != null
                && !paidAt.isAfter(oldPeriod.getReservedUpgradeExpiresAt());
    }

    private CreditGrantDocument createGrant(PaymentOrder order, CreditSource source, Instant paidAt,
                                            PaymentGatewayPort.PaymentNotification notification) {
        Instant startsAt = paidAt;
        Instant expiresAt = null;
        if (source == CreditSource.PRO && notification.hasProviderPeriod()) {
            // Thanh toan dinh ky: ky do provider (hoa don) quyet dinh, khong tinh lai bang addPlanPeriod.
            startsAt = notification.periodStart();
            expiresAt = notification.periodEnd();
        } else if (source == CreditSource.PRO) {
            SubscriptionDocument current = subscriptionRepository.findByUserIdAndActiveTrue(order.userId()).orElse(null);
            if (order.orderType() != PaymentOrderType.PLAN_UPGRADE
                    && current != null && current.getPlanType() != null && current.getPlanType().isPaid()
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
                .periodId(source == CreditSource.PRO ? order.id() : null)
                .status(CreditGrantStatus.ACTIVE).build();
    }

    private void activatePro(PaymentOrder order, Instant paidAt,
                             PaymentGatewayPort.PaymentNotification notification, String provider) {
        SubscriptionDocument subscription = subscriptionRepository.findByUserIdAndActiveTrue(order.userId())
                .orElseGet(() -> SubscriptionDocument.builder().userId(order.userId()).active(true).build());
        if (subscription.getPlanType() != null && subscription.getPlanType().isPaid()
                && subscription.getCurrentPeriodEnd() != null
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
        if (notification.hasProviderPeriod()) {
            start = notification.periodStart();
        } else if (order.orderType() != PaymentOrderType.PLAN_UPGRADE
                && subscription.getPlanType() != null && subscription.getPlanType().isPaid()
                && subscription.getStatus() == SubscriptionStatus.ACTIVE
                && subscription.getCurrentPeriodEnd() != null && subscription.getCurrentPeriodEnd().isAfter(paidAt)) {
            start = subscription.getCurrentPeriodStart() == null ? paidAt : subscription.getCurrentPeriodStart();
        }
        CreditGrantDocument grant = grantRepository.findByGrantKey(CreditSource.PRO.name() + ":" + order.id())
                .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_FULFILLMENT_CONFLICT));
        if (order.orderType() == PaymentOrderType.PLAN_UPGRADE) {
            expireOldSubscriptionGrant(order, paidAt);
        }
        expireFreeGrants(order.userId(), paidAt);
        subscription.setPlanType(order.productSnapshot().planType());
        subscription.setStatus(SubscriptionStatus.ACTIVE);
        subscription.setCurrentPeriodStart(start);
        subscription.setCurrentPeriodEnd(grant.getExpiresAt());
        subscription.setCancelAtPeriodEnd(false);
        subscription.setBillingChannel(PaymentGatewayPort.PaymentNotification.PROVIDER_STRIPE.equals(provider)
                ? BillingChannel.STRIPE : BillingChannel.PAYOS);
        if (notification.providerSubscriptionId() != null) {
            subscription.setProviderSubscriptionId(notification.providerSubscriptionId());
        }
        subscription.setActive(true);
        subscription.setDeletedAt(null);
        subscriptionRepository.save(subscription);
    }

    private void expireOldSubscriptionGrant(PaymentOrder order, Instant at) {
        EntitlementPeriodDocument oldPeriod = entitlementPeriodRepository.findByPeriodId(order.productSnapshot().sourcePeriodId())
                .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_FULFILLMENT_CONFLICT));
        if (!order.userId().equals(oldPeriod.getUserId()) || oldPeriod.getStatus() == null
                || !"ACTIVE".equals(oldPeriod.getStatus())
                || !(order.userId() + ":" + order.requestKey()).equals(oldPeriod.getReservedUpgradeOrderId())) {
            throw new AppException(ErrorCode.PAYMENT_FULFILLMENT_CONFLICT);
        }
        CreditGrantDocument oldGrant = grantRepository.findByGrantKey(CreditSource.PRO.name() + ":" + oldPeriod.getSourceOrderId())
                .orElse(null);
        if (oldGrant == null || oldGrant.getRemainingAmount() <= 0) return;
        long expired = oldGrant.getRemainingAmount();
        oldGrant.setRemainingAmount(0);
        oldGrant.setStatus(CreditGrantStatus.EXPIRED);
        grantRepository.save(oldGrant);
        accountRepository.findByUserIdAndActiveTrue(order.userId()).ifPresent(account -> {
            account.setBalance(Math.max(0, account.getBalance() - expired));
            accountRepository.save(account);
            creditTransactionRepository.save(CreditTransactionDocument.builder().accountId(account.getId())
                    .type(TransactionType.EXPIRATION).amount(expired).source(CreditSource.PRO).expiresAt(at)
                    .description("Unused subscription credit expired during plan upgrade")
                    .referenceId("upgrade-expired:" + order.orderCode() + ":" + oldGrant.getGrantKey()).active(true).build());
        });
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
            if (freeGrant.getPeriodId() != null) {
                entitlementPeriodRepository.findByPeriodId(freeGrant.getPeriodId()).ifPresent(period -> {
                    period.setStatus("EXPIRED");
                    entitlementPeriodRepository.save(period);
                });
            }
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
