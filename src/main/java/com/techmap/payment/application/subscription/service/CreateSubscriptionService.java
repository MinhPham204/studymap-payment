package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.application.payment.service.CreatePaymentOrderService;
import com.techmap.payment.application.subscription.port.in.CreateSubscriptionUseCase;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Dang ky goi tra phi bang the (Stripe). PayOS van di qua {@code PaymentOrderCheckoutService}.
 * Quyen loi chi duoc cap sau webhook da xac minh; ham nay chi tao order va mo trang thanh toan.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CreateSubscriptionService implements CreateSubscriptionUseCase {

    private final PlanCatalogPort planCatalogPort;
    private final SubscriptionChannelGuard channelGuard;
    private final SubscriptionBillingPort billing;
    private final CreatePaymentOrderService createOrderService;
    private final PaymentOrderPersistencePort orderPersistence;

    @Override
    public CreateSubscriptionResponse createSubscription(String userId, PlanType planType,
                                                         BillingChannel channel, String requestKey) {
        if (channel != null && channel != BillingChannel.STRIPE) {
            // Goi qua PayOS dung /payment-orders, khong qua endpoint nay.
            throw new AppException(ErrorCode.INVALID_REQUEST);
        }
        if (!billing.isAvailable()) {
            throw new AppException(ErrorCode.FEATURE_PENDING);
        }
        if (planType == null || !planType.isPaid()) {
            throw new AppException(ErrorCode.INVALID_PLAN);
        }
        Plan plan = planCatalogPort.getAllPlans().stream()
                .filter(candidate -> candidate.planType() == planType && candidate.active())
                .findFirst()
                .orElseThrow(() -> new AppException(ErrorCode.INVALID_PLAN));

        channelGuard.assertCardSubscriptionAllowed(userId, Instant.now());

        // Da co checkout Stripe con han chua hoan tat (vd. webhook cham/loi): khong mo them checkout moi
        // de tranh thu tien hai lan. Cung goi va cung gia -> tra lai checkout cu; khac goi -> tu choi.
        PaymentOrder pending = livePendingCheckout(userId, Instant.now());
        if (pending != null) {
            if (pending.productSnapshot() != null && plan.code().equals(pending.productSnapshot().productCode())) {
                if (pending.productSnapshot().amountVnd() == plan.amountVnd()) {
                    return new CreateSubscriptionResponse(pending.checkoutUrl(), pending.id());
                }
                // Catalog admin da doi gia trong khi checkout cu van mo. Vo hieu hoa session Stripe truoc,
                // sau do dong snapshot cu de request nay tao mot order theo gia hien hanh.
                billing.expireCheckout(pending.paymentLinkId());
                orderPersistence.save(copy(pending, PaymentOrderStatus.EXPIRED, pending.paymentLinkId(),
                        pending.checkoutUrl(), pending.linkExpiresAt(), "STRIPE_CATALOG_PRICE_CHANGED"));
            } else {
                throw new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT);
            }
        }
        String customerId = billing.ensureCustomer(userId);

        PaymentOrder order = createOrderService.create(userId, PaymentOrderType.PRO_PERIOD, plan.code(),
                requestKey, CreatePaymentOrderService.PROVIDER_STRIPE);
        if (order.status() != PaymentOrderStatus.PENDING) {
            throw new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT);
        }
        if (order.checkoutUrl() != null && !order.checkoutUrl().isBlank()) {
            return new CreateSubscriptionResponse(order.checkoutUrl(), order.id());
        }

        SubscriptionBillingPort.HostedCheckout checkout;
        try {
            checkout = billing.createSubscriptionCheckout(new SubscriptionBillingPort.CheckoutCommand(
                    order.id(), order.orderCode(), userId, customerId, plan.code(), plan.displayName(),
                    order.productSnapshot().amountVnd(), plan.periodUnit(), plan.periodCount()));
        } catch (RuntimeException providerError) {
            // Khong de order PENDING mo coi: user thu lai bang request key moi.
            orderPersistence.save(copy(order, PaymentOrderStatus.EXPIRED, order.paymentLinkId(), order.checkoutUrl(),
                    order.linkExpiresAt(), "STRIPE_CHECKOUT_CREATION_FAILED"));
            throw providerError;
        }
        PaymentOrder linked = orderPersistence.save(copy(order, order.status(), checkout.sessionId(),
                checkout.url(), checkout.expiresAt(), order.reviewReason()));
        return new CreateSubscriptionResponse(linked.checkoutUrl(), linked.id());
    }

    private PaymentOrder livePendingCheckout(String userId, Instant now) {
        return orderPersistence.findLatestByUserIdAndStatusAndOrderTypeAndProvider(userId,
                        PaymentOrderStatus.PENDING, PaymentOrderType.PRO_PERIOD, CreatePaymentOrderService.PROVIDER_STRIPE)
                .filter(order -> order.checkoutUrl() != null && !order.checkoutUrl().isBlank())
                .filter(order -> order.linkExpiresAt() == null || order.linkExpiresAt().isAfter(now))
                .orElse(null);
    }

    private static PaymentOrder copy(PaymentOrder order, PaymentOrderStatus status, String paymentLinkId,
                                     String checkoutUrl, Instant linkExpiresAt, String reviewReason) {
        return new PaymentOrder(order.id(), order.orderCode(), order.userId(), order.orderType(),
                order.productSnapshot(), status, order.provider(), paymentLinkId, checkoutUrl, linkExpiresAt,
                order.paidAt(), order.fulfilledAt(), reviewReason, order.requestKey(), order.requestFingerprint(),
                order.createdAt(), Instant.now(), order.version());
    }
}
