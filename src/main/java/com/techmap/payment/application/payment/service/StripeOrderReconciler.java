package com.techmap.payment.application.payment.service;

import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort.InvoiceSnapshot;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

/**
 * Doi soat order Stripe con PENDING (mat webhook hoac that bai giua chung). Doc lai trang thai that tu Stripe
 * truoc khi ket luan; khong doan bang dong ho local.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StripeOrderReconciler {
    /** Yeu cau nang cap hoan tat trong vai giay; con PENDING sau ngan nay la bi ket. */
    static final Duration UPGRADE_STUCK_AFTER = Duration.ofMinutes(10);
    /** Order dang ky chua kip tao phien thanh toan sau ngan nay la mo coi. */
    static final Duration CHECKOUT_NOT_CREATED_AFTER = Duration.ofHours(1);

    private final SubscriptionBillingPort billing;
    private final PaymentOrderPersistencePort orderPersistence;
    private final SubscriptionRepository subscriptions;
    private final StripeInvoiceFulfiller invoiceFulfiller;
    private final StripeUpgradeSettlementService upgrades;

    public void reconcile(PaymentOrder order) {
        if (!billing.isAvailable() || order.status() != PaymentOrderStatus.PENDING) return;
        if (order.orderType() == PaymentOrderType.PLAN_UPGRADE) {
            reconcileUpgrade(order);
        } else if (order.orderType() == PaymentOrderType.PRO_PERIOD) {
            reconcileCheckout(order);
        }
    }

    private void reconcileUpgrade(PaymentOrder order) {
        Instant now = Instant.now();
        if (order.createdAt() != null && order.createdAt().isAfter(now.minus(UPGRADE_STUCK_AFTER))) return;

        SubscriptionDocument subscription = subscriptions.findByUserIdAndActiveTrue(order.userId()).orElse(null);
        if (subscription == null || subscription.getProviderSubscriptionId() == null) {
            upgrades.failUpgrade(order, "STRIPE_UPGRADE_RECONCILED_NO_SUBSCRIPTION", null);
            return;
        }
        var remote = billing.retrieveSubscription(subscription.getProviderSubscriptionId());
        InvoiceSnapshot invoice = remote.latestInvoiceId() == null ? null
                : billing.retrieveInvoice(remote.latestInvoiceId());
        boolean upgradeInvoice = invoice != null && "subscription_update".equals(invoice.billingReason());
        if (upgradeInvoice && "paid".equals(invoice.status()) && invoice.periodStart() != null
                && invoice.periodEnd() != null) {
            // Tien da thu nhung webhook bi mat: cap quyen loi bang dung duong fulfillment.
            String result = invoiceFulfiller.fulfill(order, invoice);
            log.info("Stripe upgrade order {} fulfilled by reconciliation: {}", order.id(), result);
            return;
        }
        boolean unpaidInvoice = upgradeInvoice && ("open".equals(invoice.status()) || "draft".equals(invoice.status()));
        upgrades.failUpgrade(order, "STRIPE_UPGRADE_RECONCILED_UNPAID", unpaidInvoice ? invoice.id() : null);
    }

    private void reconcileCheckout(PaymentOrder order) {
        Instant now = Instant.now();
        boolean renewal = order.requestFingerprint() != null && order.requestFingerprint().endsWith(":RENEWAL");
        if (renewal) return; // Order gia han do webhook tao; fulfill that bai se duoc Stripe gui lai.

        if (order.paymentLinkId() == null) {
            if (order.createdAt() != null && order.createdAt().isBefore(now.minus(CHECKOUT_NOT_CREATED_AFTER))) {
                close(order, "STRIPE_CHECKOUT_NOT_CREATED");
            }
            return;
        }
        if (order.linkExpiresAt() == null || order.linkExpiresAt().isAfter(now)) return;
        var session = billing.retrieveCheckoutSession(order.paymentLinkId());
        // "complete" do webhook invoice.paid xu ly; chi dong order khi phien da het han ma khong tra tien.
        if ("expired".equals(session.status())) close(order, "STRIPE_CHECKOUT_EXPIRED");
    }

    private void close(PaymentOrder order, String reason) {
        orderPersistence.save(new PaymentOrder(order.id(), order.orderCode(), order.userId(), order.orderType(),
                order.productSnapshot(), PaymentOrderStatus.EXPIRED, order.provider(), order.paymentLinkId(),
                order.checkoutUrl(), order.linkExpiresAt(), order.paidAt(), order.fulfilledAt(), reason,
                order.requestKey(), order.requestFingerprint(), order.createdAt(), Instant.now(), order.version()));
    }
}
