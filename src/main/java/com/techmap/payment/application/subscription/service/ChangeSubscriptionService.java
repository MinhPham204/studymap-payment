package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.service.CreatePaymentOrderService;
import com.techmap.payment.application.payment.service.StripeUpgradeSettlementService;
import com.techmap.payment.application.subscription.port.in.ChangeSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Nang cap goi cho subscription the theo bao gia "gia tri chua dung": order PLAN_UPGRADE giu cho quyen loi, phan
 * khau tru duoc ghi co vao so du customer, roi Stripe thu dung so tien con lai bang hoa don moi. Ky moi chi bat dau
 * khi webhook {@code invoice.paid} duoc xu ly.
 */
@Service
@RequiredArgsConstructor
public class ChangeSubscriptionService implements ChangeSubscriptionUseCase {
    private final PlanCatalogPort catalog;
    private final CardSubscriptionResolver resolver;
    private final SubscriptionBillingPort billing;
    private final CreatePaymentOrderService createOrderService;
    private final StripeUpgradeSettlementService settlement;

    @Override
    public ChangeSubscriptionResponse changeSubscription(String userId, PlanType newPlanType, String requestKey) {
        SubscriptionDocument subscription = resolver.requireRunning(userId, Instant.now());
        if (subscription.getStatus() != SubscriptionStatus.ACTIVE) {
            throw new AppException(ErrorCode.SUBSCRIPTION_NOT_UPGRADABLE,
                    "The subscription cannot be upgraded while payment is overdue or it is not active; update the card first");
        }
        if (subscription.isCancelAtPeriodEnd()) {
            throw new AppException(ErrorCode.SUBSCRIPTION_NOT_UPGRADABLE,
                    "The subscription is set to cancel at the end of the period; resume renewal before upgrading");
        }
        if (subscription.getProviderCustomerId() == null || subscription.getProviderCustomerId().isBlank()) {
            throw new AppException(ErrorCode.NO_RECURRING_SUBSCRIPTION);
        }
        if (newPlanType == null || !newPlanType.isPaid() || newPlanType == subscription.getPlanType()) {
            throw new AppException(ErrorCode.INVALID_PLAN);
        }
        Plan plan = catalog.getAllPlans().stream()
                .filter(candidate -> candidate.planType() == newPlanType && candidate.active())
                .findFirst().orElseThrow(() -> new AppException(ErrorCode.INVALID_PLAN));

        // Bao gia va giu cho (mot order nang cap dang cho moi tai khoan, optimistic version tren ky): goi pham vi
        // "gia khong cao hon" bi tu choi o day, truoc moi lan goi Stripe.
        PaymentOrder order = createOrderService.create(userId, PaymentOrderType.PLAN_UPGRADE, plan.code(),
                requestKey, CreatePaymentOrderService.PROVIDER_STRIPE);
        if (order.status() == PaymentOrderStatus.FULFILLED) {
            return new ChangeSubscriptionResponse(order.id(), "FULFILLED");
        }
        if (order.status() != PaymentOrderStatus.PENDING) {
            throw new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT);
        }

        long discount = order.productSnapshot().discountVnd();
        SubscriptionBillingPort.UpgradeOutcome outcome;
        try {
            var remote = billing.retrieveSubscription(subscription.getProviderSubscriptionId());
            if (remote.pendingUpdate() || !"active".equals(remote.status()) || remote.itemId() == null) {
                throw new AppException(ErrorCode.SUBSCRIPTION_NOT_UPGRADABLE);
            }
            String priceId = billing.ensurePriceId(new SubscriptionBillingPort.PriceCommand(plan.code(),
                    plan.displayName(), order.productSnapshot().listPriceVnd(), plan.periodUnit(), plan.periodCount()));
            if (discount > 0) {
                billing.addUpgradeCredit(subscription.getProviderCustomerId(), order.id(), discount);
            }
            outcome = billing.upgradeSubscription(subscription.getProviderSubscriptionId(), remote.itemId(), priceId,
                    order.id());
        } catch (RuntimeException failure) {
            closeQuietly(order, "STRIPE_UPGRADE_REQUEST_FAILED", null, failure);
            throw failure;
        }
        if (outcome.pendingUpdate()) {
            // Thanh toan chua hoan tat (the bi tu choi hoac can xac thuc): giu goi cu, huy khoan khau tru treo.
            settlement.failUpgrade(order, "STRIPE_UPGRADE_PAYMENT_FAILED", outcome.latestInvoiceId());
            throw new AppException(ErrorCode.CARD_PAYMENT_FAILED);
        }
        return new ChangeSubscriptionResponse(order.id(), "PENDING_CONFIRMATION");
    }

    private void closeQuietly(PaymentOrder order, String reason, String invoiceId, RuntimeException original) {
        try {
            settlement.failUpgrade(order, reason, invoiceId);
        } catch (RuntimeException cleanupFailure) {
            // Don dep se duoc doi soat sau; giu nguyen loi goc cho nguoi goi.
            original.addSuppressed(cleanupFailure);
        }
    }
}
