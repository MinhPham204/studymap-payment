package com.techmap.payment.application.payment.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.port.out.OrderCodeGeneratorPort;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderSnapshot;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.CreditPackage;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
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

    public PaymentOrder create(String userId, PaymentOrderType orderType,
                               String productCode, String idempotencyKey) {
        if (userId == null || userId.isBlank() || orderType == null || productCode == null
                || productCode.isBlank() || idempotencyKey == null || idempotencyKey.isBlank()
                || idempotencyKey.length() > 128) {
            throw new AppException(ErrorCode.INVALID_REQUEST);
        }
        String normalizedKey = idempotencyKey.trim();
        String normalizedProductCode = productCode.trim();
        String fingerprint = orderType.name() + ":" + normalizedProductCode;

        var previous = orderPersistence.findByUserIdAndRequestKey(userId, normalizedKey);
        if (previous.isPresent()) return returnOrReject(previous.get(), fingerprint);

        PaymentOrderSnapshot snapshot = snapshot(orderType, normalizedProductCode);
        PaymentOrder order = new PaymentOrder(null, orderCodeGenerator.nextOrderCode(), userId,
                orderType, snapshot, PaymentOrderStatus.PENDING, "PAYOS", null, null,
                null, null, null, null, normalizedKey, fingerprint,
                Instant.now(), Instant.now(), null);
        try {
            return orderPersistence.save(order);
        } catch (DuplicateKeyException concurrentRetry) {
            return orderPersistence.findByUserIdAndRequestKey(userId, normalizedKey)
                    .map(existing -> returnOrReject(existing, fingerprint))
                    .orElseThrow(() -> concurrentRetry);
        }
    }

    private PaymentOrderSnapshot snapshot(PaymentOrderType type, String productCode) {
        if (type == PaymentOrderType.PRO_PERIOD) {
            Plan plan = catalog.getAllPlans().stream()
                    .filter(item -> item.code().equals(productCode) && item.planType() == PlanType.PRO)
                    .findFirst().orElseThrow(() -> new AppException(ErrorCode.INVALID_PLAN));
            return new PaymentOrderSnapshot(plan.code(), plan.displayName(), plan.amountVnd(),
                    "VND", plan.planType(), plan.creditsPerPeriod(), plan.periodUnit(),
                    plan.periodCount(), plan.storageGb());
        }
        if (type == PaymentOrderType.CREDIT_TOP_UP) {
            CreditPackage creditPackage = catalog.findCreditPackageByCode(productCode)
                    .orElseThrow(() -> new AppException(ErrorCode.INVALID_PLAN));
            return new PaymentOrderSnapshot(creditPackage.code(), creditPackage.displayName(),
                    creditPackage.amountVnd(), "VND", null, creditPackage.creditAmount(), null, 0, 0);
        }
        throw new AppException(ErrorCode.INVALID_REQUEST);
    }

    private PaymentOrder returnOrReject(PaymentOrder existing, String requestFingerprint) {
        if (!existing.requestFingerprint().equals(requestFingerprint)) {
            throw new AppException(ErrorCode.IDEMPOTENCY_KEY_CONFLICT);
        }
        return existing;
    }
}
