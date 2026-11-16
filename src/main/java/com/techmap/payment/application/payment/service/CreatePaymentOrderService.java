package com.techmap.payment.application.payment.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.port.out.OrderCodeGeneratorPort;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.application.subscription.service.SubscriptionChannelGuard;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderSnapshot;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.CreditPackage;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.PeriodValueSnapshot;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class CreatePaymentOrderService {
    private final PaymentOrderPersistencePort orderPersistence;
    private final OrderCodeGeneratorPort orderCodeGenerator;
    private final PlanCatalogPort catalog;
    private final EntitlementPeriodRepository entitlementPeriods;
    private final SubscriptionChannelGuard channelGuard;

    public PaymentOrder create(String userId, PaymentOrderType orderType,
                               String productCode, String idempotencyKey) {
        return create(userId, orderType, productCode, idempotencyKey, PROVIDER_PAYOS);
    }

    public static final String PROVIDER_PAYOS = "PAYOS";
    public static final String PROVIDER_STRIPE = "STRIPE";

    public PaymentOrder create(String userId, PaymentOrderType orderType,
                               String productCode, String idempotencyKey, String provider) {
        if (userId == null || userId.isBlank() || orderType == null || productCode == null
                || productCode.isBlank() || idempotencyKey == null || idempotencyKey.isBlank()
                || idempotencyKey.length() > 128) {
            throw new AppException(ErrorCode.INVALID_REQUEST);
        }
        String normalizedKey = idempotencyKey.trim();
        String normalizedProductCode = productCode.trim();
        // Giu nguyen dau van tay cu cho PayOS; kenh khac them hau to de cung request key khong dung chung giua kenh.
        String fingerprint = orderType.name() + ":" + normalizedProductCode
                + (PROVIDER_PAYOS.equals(provider) ? "" : ":" + provider);

        var previous = orderPersistence.findByUserIdAndRequestKey(userId, normalizedKey);
        if (previous.isPresent()) return returnOrReject(previous.get(), fingerprint);

        if (PROVIDER_PAYOS.equals(provider)
                && (orderType == PaymentOrderType.PRO_PERIOD || orderType == PaymentOrderType.PLAN_UPGRADE)) {
            channelGuard.assertPayosPlanPurchaseAllowed(userId, Instant.now());
        }
        if (orderType == PaymentOrderType.PLAN_UPGRADE
                && orderPersistence.findByUserIdAndStatusAndOrderType(userId, PaymentOrderStatus.PENDING,
                    PaymentOrderType.PLAN_UPGRADE).isPresent()) {
            throw new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT);
        }
        PaymentOrderSnapshot snapshot = snapshot(userId, orderType, normalizedProductCode, normalizedKey);
        PaymentOrder order = new PaymentOrder(null, orderCodeGenerator.nextOrderCode(), userId,
                orderType, snapshot, PaymentOrderStatus.PENDING, provider, null, null,
                null, null, null, null, normalizedKey, fingerprint,
                Instant.now(), Instant.now(), null);
        try {
            return orderPersistence.save(order);
        } catch (DuplicateKeyException concurrentRetry) {
            releaseUpgradeReservation(userId, normalizedKey, snapshot);
            return orderPersistence.findByUserIdAndRequestKey(userId, normalizedKey)
                    .map(existing -> returnOrReject(existing, fingerprint))
                    .orElseThrow(() -> concurrentRetry);
        } catch (RuntimeException saveFailure) {
            releaseUpgradeReservation(userId, normalizedKey, snapshot);
            throw saveFailure;
        }
    }

    private PaymentOrderSnapshot snapshot(String userId, PaymentOrderType type, String productCode, String requestKey) {
        if (type == PaymentOrderType.PRO_PERIOD) {
            Plan plan = catalog.getAllPlans().stream()
                    .filter(item -> item.code().equals(productCode) && item.planType().isPaid())
                    .findFirst().orElseThrow(() -> new AppException(ErrorCode.INVALID_PLAN));
            return new PaymentOrderSnapshot(plan.code(), plan.displayName(), plan.amountVnd(),
                    "VND", plan.planType(), plan.creditsPerPeriod(), plan.periodUnit(),
                    plan.periodCount(), plan.storageGb(), plan.maxRoadmaps());
        }
        if (type == PaymentOrderType.PLAN_UPGRADE) {
            Plan plan = catalog.getAllPlans().stream()
                    .filter(item -> item.code().equals(productCode) && item.planType().isPaid())
                    .findFirst().orElseThrow(() -> new AppException(ErrorCode.INVALID_PLAN));
            Instant now = Instant.now();
            EntitlementPeriodDocument current = entitlementPeriods
                    .findTopByUserIdAndStatusAndPlanTypeInAndPeriodStartLessThanEqualAndPeriodEndGreaterThanOrderByPeriodStartDesc(
                            userId, "ACTIVE", java.util.Arrays.stream(PlanType.values()).filter(PlanType::isPaid).toList(), now, now)
                    .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT));
            if (plan.amountVnd() <= current.getPriceVnd()) throw new AppException(ErrorCode.INVALID_PLAN);
            if (current.getCreditReserved() > 0 || current.getUploadReservedBytes() > 0
                    || current.getRoadmapsReserved() > 0) {
                throw new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT);
            }
            if (current.getReservedUpgradeOrderId() != null
                    && (current.getReservedUpgradeExpiresAt() == null
                    || current.getReservedUpgradeExpiresAt().isAfter(Instant.now()))) {
                throw new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT);
            }
            if (current.getReservedUpgradeExpiresAt() != null
                    && !current.getReservedUpgradeExpiresAt().isAfter(Instant.now())) {
                current.setCreditReserved(0);
                current.setUploadReservedBytes(0);
                current.setRoadmapsReserved(0);
                current.setReservedUpgradeOrderId(null);
                current.setReservedUpgradeExpiresAt(null);
                current.setReservedUpgradeValueVnd(0);
            }
            PeriodValueSnapshot value = toValueSnapshot(current);
            long carry = value.unusedPaidValueVnd();
            long payable = Math.max(0L, plan.amountVnd() - Math.min(plan.amountVnd(), carry));
            current.setReservedUpgradeOrderId(reservationKey(userId, requestKey));
            current.setReservedUpgradeValueVnd(carry);
            current.setReservedUpgradeExpiresAt(Instant.now().plusSeconds(30 * 60L));
            entitlementPeriods.save(current);
            return new PaymentOrderSnapshot(plan.code(), plan.displayName(), payable, "VND", plan.planType(),
                    plan.creditsPerPeriod(), plan.periodUnit(), plan.periodCount(), plan.storageGb(), plan.maxRoadmaps(),
                    plan.amountVnd(), current.getPeriodId(), carry, carry);
        }
        if (type == PaymentOrderType.CREDIT_TOP_UP) {
            CreditPackage creditPackage = catalog.findCreditPackageByCode(productCode)
                    .orElseThrow(() -> new AppException(ErrorCode.INVALID_PLAN));
            return new PaymentOrderSnapshot(creditPackage.code(), creditPackage.displayName(),
                    creditPackage.amountVnd(), "VND", null, creditPackage.creditAmount(), null, 0, 0);
        }
        throw new AppException(ErrorCode.INVALID_REQUEST);
    }

    private PeriodValueSnapshot toValueSnapshot(EntitlementPeriodDocument period) {
        return new PeriodValueSnapshot(period.getPriceVnd(), period.getCashPaidVnd(), period.getCarryInVnd(),
                period.getCreditQuota(), period.getUploadQuotaBytes(), period.getRoadmapQuota(),
                period.getCreditWeightPercent(), period.getUploadWeightPercent(), period.getRoadmapWeightPercent(),
                period.getCreditUsed(), period.getUploadUsedBytes(), period.getRoadmapsCreated(),
                period.getCreditReserved(), period.getUploadReservedBytes(), period.getRoadmapsReserved());
    }

    public void releaseUpgradeReservation(PaymentOrder order) {
        if (order != null) releaseUpgradeReservation(order.userId(), order.requestKey(), order.productSnapshot());
    }

    private void releaseUpgradeReservation(String userId, String requestKey, PaymentOrderSnapshot snapshot) {
        if (snapshot == null || snapshot.sourcePeriodId() == null) return;
        entitlementPeriods.findByPeriodId(snapshot.sourcePeriodId()).ifPresent(period -> {
            if (reservationKey(userId, requestKey).equals(period.getReservedUpgradeOrderId())) {
                period.setReservedUpgradeOrderId(null);
                period.setReservedUpgradeValueVnd(0);
                period.setReservedUpgradeExpiresAt(null);
                entitlementPeriods.save(period);
            }
        });
    }

    private String reservationKey(String userId, String requestKey) { return userId + ":" + requestKey; }

    private PaymentOrder returnOrReject(PaymentOrder existing, String requestFingerprint) {
        if (!existing.requestFingerprint().equals(requestFingerprint)) {
            throw new AppException(ErrorCode.IDEMPOTENCY_KEY_CONFLICT);
        }
        return existing;
    }
}
