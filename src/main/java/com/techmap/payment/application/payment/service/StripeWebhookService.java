package com.techmap.payment.application.payment.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.port.out.OrderCodeGeneratorPort;
import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort.BillingEvent;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort.InvoiceSnapshot;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderSnapshot;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxDocument;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxRepository;
import com.techmap.payment.infrastructure.stripe.StripeCustomerRefRepository;
import com.techmap.payment.infrastructure.stripe.StripeWebhookEventDocument;
import com.techmap.payment.infrastructure.stripe.StripeWebhookEventRepository;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;

/**
 * Xu ly webhook Stripe. Webhook chi mang dinh danh; trang thai that duoc doc lai tu Stripe.
 * Quyen loi chi duoc cap o {@code invoice.paid} thong qua {@link PaymentFulfillmentService}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StripeWebhookService {
    static final Set<String> HANDLED_TYPES = Set.of("checkout.session.completed", "invoice.paid",
            "invoice.payment_failed", "customer.subscription.updated", "customer.subscription.deleted",
            "customer.subscription.pending_update_expired");
    private static final Duration IN_PROGRESS_TTL = Duration.ofMinutes(5);

    private final SubscriptionBillingPort billing;
    private final StripeWebhookEventRepository events;
    private final PaymentOrderPersistencePort orderPersistence;
    private final StripeInvoiceFulfiller invoiceFulfiller;
    private final SubscriptionRepository subscriptions;
    private final EntitlementPeriodRepository periods;
    private final OrderCodeGeneratorPort orderCodes;
    private final PaymentOutboxRepository outbox;
    private final StripeCustomerRefRepository customerRefs;
    private final StripeUpgradeSettlementService upgrades;

    /** @return IGNORED, DUPLICATE, UNMATCHED hoac PROCESSED. */
    public String process(String payload, String signatureHeader) {
        if (!billing.isAvailable()) throw new AppException(ErrorCode.BILLING_CHANNEL_UNAVAILABLE);
        BillingEvent event = billing.verifyWebhook(payload, signatureHeader);
        if (!HANDLED_TYPES.contains(event.type())) return "IGNORED";

        StripeWebhookEventDocument record = claim(event);
        if (record == null) return "DUPLICATE";
        try {
            Outcome outcome = dispatch(event);
            record.setStatus(outcome.unmatched() ? StripeWebhookEventDocument.UNMATCHED
                    : StripeWebhookEventDocument.PROCESSED);
            record.setFailureReason(outcome.detail());
            record.setProcessedAt(Instant.now());
            events.save(record);
            return outcome.unmatched() ? "UNMATCHED" : "PROCESSED";
        } catch (RuntimeException failure) {
            record.setStatus(StripeWebhookEventDocument.FAILED);
            record.setFailureReason(failure.getClass().getSimpleName());
            events.save(record);
            throw failure;
        }
    }

    /** Nhan quyen xu ly mot su kien; null neu da xu ly xong (trung lap). */
    private StripeWebhookEventDocument claim(BillingEvent event) {
        var existing = events.findByEventId(event.id());
        if (existing.isPresent()) {
            StripeWebhookEventDocument doc = existing.get();
            String status = doc.getStatus();
            if (StripeWebhookEventDocument.PROCESSED.equals(status)
                    || StripeWebhookEventDocument.UNMATCHED.equals(status)) {
                return null;
            }
            boolean inFlight = StripeWebhookEventDocument.PROCESSING.equals(status) && doc.getUpdatedAt() != null
                    && doc.getUpdatedAt().isAfter(Instant.now().minus(IN_PROGRESS_TTL));
            // 409 de Stripe gui lai sau khi lan xu ly dang chay ket thuc.
            if (inFlight) throw new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT);
            doc.setStatus(StripeWebhookEventDocument.PROCESSING);
            doc.setFailureReason(null);
            return events.save(doc);
        }
        try {
            return events.save(StripeWebhookEventDocument.builder().eventId(event.id()).eventType(event.type())
                    .objectId(event.objectId()).status(StripeWebhookEventDocument.PROCESSING).build());
        } catch (DuplicateKeyException concurrentDelivery) {
            throw new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT);
        }
    }

    private Outcome dispatch(BillingEvent event) {
        if (event.objectId() == null || event.objectId().isBlank()) return Outcome.unmatched("NO_OBJECT_ID");
        try {
            return switch (event.type()) {
                case "checkout.session.completed" -> onCheckoutCompleted(event.objectId());
                case "invoice.paid" -> onInvoicePaid(event.objectId());
                case "invoice.payment_failed" -> onInvoicePaymentFailed(event.objectId());
                case "customer.subscription.pending_update_expired" -> onPendingUpdateExpired(event.objectId());
                default -> onSubscriptionChanged(event.objectId());
            };
        } catch (Unmatched unmatched) {
            log.info("Stripe event {} ({}) not matched: {}", event.id(), event.type(), unmatched.getMessage());
            return Outcome.unmatched(unmatched.getMessage());
        }
    }

    private Outcome onCheckoutCompleted(String sessionId) {
        var session = billing.retrieveCheckoutSession(sessionId);
        if (session.orderId() == null || session.userId() == null) throw new Unmatched("SESSION_WITHOUT_ORDER");
        PaymentOrder order = orderPersistence.findByIdAndUserId(session.orderId(), session.userId())
                .orElseThrow(() -> new Unmatched("ORDER_NOT_FOUND"));
        if (!PaymentGatewayPort.PaymentNotification.PROVIDER_STRIPE.equals(order.provider())
                || !sessionId.equals(order.paymentLinkId())) {
            throw new Unmatched("SESSION_ORDER_MISMATCH");
        }
        // Khong cap quyen loi o day: chi hoa don da tra (invoice.paid) moi cap.
        return Outcome.handled("CHECKOUT_COMPLETED");
    }

    private Outcome onInvoicePaid(String invoiceId) {
        InvoiceSnapshot invoice = billing.retrieveInvoice(invoiceId);
        if (!"paid".equals(invoice.status())) throw new Unmatched("INVOICE_NOT_PAID");
        if (invoice.subscriptionId() == null) throw new Unmatched("INVOICE_WITHOUT_SUBSCRIPTION");
        if (invoice.periodStart() == null || invoice.periodEnd() == null) throw new Unmatched("INVOICE_WITHOUT_PERIOD");

        PaymentOrder order = switch (String.valueOf(invoice.billingReason())) {
            case "subscription_create" -> orderForFirstInvoice(invoice);
            case "subscription_cycle" -> orderForRenewal(invoice);
            case "subscription_update" -> pendingUpgradeOrder(invoice);
            default -> throw new Unmatched("UNSUPPORTED_BILLING_REASON:" + invoice.billingReason());
        };
        return Outcome.handled(invoiceFulfiller.fulfill(order, invoice));
    }

    private PaymentOrder orderForFirstInvoice(InvoiceSnapshot invoice) {
        Map<String, String> metadata = invoice.subscriptionMetadata();
        String orderId = metadata.get("orderId");
        String userId = metadata.get("userId");
        if (orderId == null || userId == null) throw new Unmatched("MISSING_ORDER_METADATA");
        PaymentOrder order = orderPersistence.findByIdAndUserId(orderId, userId)
                .orElseThrow(() -> new Unmatched("ORDER_NOT_FOUND"));
        if (!PaymentGatewayPort.PaymentNotification.PROVIDER_STRIPE.equals(order.provider())
                || order.orderType() != PaymentOrderType.PRO_PERIOD) {
            throw new Unmatched("ORDER_PROVIDER_MISMATCH");
        }
        var customer = customerRefs.findByUserId(userId);
        if (customer.isEmpty() || !customer.get().getCustomerId().equals(invoice.customerId())) {
            throw new Unmatched("CUSTOMER_MISMATCH");
        }
        return order;
    }

    /** Hoa don gia han: tao order moi theo invoice id, snapshot lay tu ky truoc (gia da ky ket). */
    private PaymentOrder orderForRenewal(InvoiceSnapshot invoice) {
        SubscriptionDocument subscription = subscriptions
                .findByProviderSubscriptionIdAndActiveTrue(invoice.subscriptionId())
                .orElseThrow(() -> new Unmatched("SUBSCRIPTION_NOT_FOUND"));
        if (subscription.getProviderCustomerId() != null
                && !subscription.getProviderCustomerId().equals(invoice.customerId())) {
            throw new Unmatched("CUSTOMER_MISMATCH");
        }
        String userId = subscription.getUserId();
        var existing = orderPersistence.findByUserIdAndRequestKey(userId, invoice.id());
        if (existing.isPresent()) return existing.get();

        // Uu tien ky dang ACTIVE (sau nang cap ky cu la UPGRADED, va hai ky co the cung giay bat dau); neu khong con
        // ky ACTIVE (vd tai khoan da ve FREE) thi lay ky gan nhat.
        EntitlementPeriodDocument lastPeriod = periods
                .findTopBySubscriptionIdAndStatusOrderByPeriodStartDesc(subscription.getId(), "ACTIVE")
                .or(() -> periods.findTopBySubscriptionIdOrderByPeriodStartDesc(subscription.getId()))
                .orElseThrow(() -> new Unmatched("NO_PREVIOUS_PERIOD"));
        PaymentOrder base = orderPersistence.findByIdAndUserId(lastPeriod.getSourceOrderId(), userId)
                .orElseThrow(() -> new Unmatched("BASE_ORDER_NOT_FOUND"));
        PaymentOrderSnapshot prior = base.productSnapshot();
        long price = prior.listPriceVnd() > 0 ? prior.listPriceVnd() : prior.amountVnd();
        PaymentOrderSnapshot renewal = new PaymentOrderSnapshot(prior.productCode(), prior.displayName(), price, "VND",
                prior.planType(), prior.creditAmount(), prior.periodUnit(), prior.periodCount(), prior.storageGb(),
                prior.maxRoadmaps(), price, null, 0, 0);
        Instant now = Instant.now();
        PaymentOrder order = new PaymentOrder(null, orderCodes.nextOrderCode(), userId, PaymentOrderType.PRO_PERIOD,
                renewal, PaymentOrderStatus.PENDING, PaymentGatewayPort.PaymentNotification.PROVIDER_STRIPE,
                null, null, null, null, null, null, invoice.id(),
                "PRO_PERIOD:" + prior.productCode() + ":STRIPE:RENEWAL", now, now, null);
        try {
            return orderPersistence.save(order);
        } catch (DuplicateKeyException concurrentRetry) {
            return orderPersistence.findByUserIdAndRequestKey(userId, invoice.id()).orElseThrow(() -> concurrentRetry);
        }
    }

    private Outcome onInvoicePaymentFailed(String invoiceId) {
        InvoiceSnapshot invoice = billing.retrieveInvoice(invoiceId);
        if (invoice.subscriptionId() == null) throw new Unmatched("INVOICE_WITHOUT_SUBSCRIPTION");
        if ("subscription_update".equals(invoice.billingReason())) return onUpgradePaymentFailed(invoice);
        if (!"subscription_cycle".equals(invoice.billingReason())) {
            throw new Unmatched("UNSUPPORTED_BILLING_REASON:" + invoice.billingReason());
        }
        SubscriptionDocument subscription = subscriptions
                .findByProviderSubscriptionIdAndActiveTrue(invoice.subscriptionId())
                .orElseThrow(() -> new Unmatched("SUBSCRIPTION_NOT_FOUND"));
        // Doc lai tu Stripe: neu hoa don da duoc tra o lan thu lai thi su kien that bai nay da cu.
        if ("paid".equals(invoice.status())) return Outcome.handled("INVOICE_ALREADY_PAID");
        if (subscription.getPlanType() == null || !subscription.getPlanType().isPaid()
                || subscription.getStatus() != SubscriptionStatus.ACTIVE) {
            return Outcome.handled("NO_STATE_CHANGE");
        }
        subscription.setStatus(SubscriptionStatus.PAST_DUE);
        subscriptions.save(subscription);
        String eventId = "stripe-invoice:" + invoice.id() + ":payment_failed";
        if (outbox.findByEventId(eventId).isEmpty()) {
            outbox.save(PaymentOutboxDocument.builder().eventId(eventId).eventType("subscription.payment_failed")
                    .routingKey("subscription.payment_failed").aggregateId(subscription.getId())
                    .payload(Map.of("eventId", eventId, "userId", subscription.getUserId(),
                            "planType", subscription.getPlanType().name(), "invoiceId", invoice.id()))
                    .status("PENDING").attemptCount(0).nextAttemptAt(Instant.now()).build());
        }
        return Outcome.handled("PAST_DUE");
    }

    /** Thanh toan hoa don nang cap that bai: huy pending update, xoa credit, giai phong giu cho (idempotent). */
    private Outcome onUpgradePaymentFailed(InvoiceSnapshot invoice) {
        if ("paid".equals(invoice.status())) return Outcome.handled("INVOICE_ALREADY_PAID");
        SubscriptionDocument subscription = subscriptions
                .findByProviderSubscriptionIdAndActiveTrue(invoice.subscriptionId())
                .orElseThrow(() -> new Unmatched("SUBSCRIPTION_NOT_FOUND"));
        PaymentOrder order = orderPersistence.findByUserIdAndStatusAndOrderType(subscription.getUserId(),
                PaymentOrderStatus.PENDING, PaymentOrderType.PLAN_UPGRADE).orElse(null);
        if (order == null || !PaymentGatewayPort.PaymentNotification.PROVIDER_STRIPE.equals(order.provider())) {
            return Outcome.handled("NO_PENDING_UPGRADE");
        }
        boolean closed = upgrades.failUpgrade(order, "STRIPE_UPGRADE_PAYMENT_FAILED", invoice.id());
        return Outcome.handled(closed ? "UPGRADE_FAILED" : "NO_PENDING_UPGRADE");
    }

    /** Stripe da tu void hoa don nang cap khi pending update het han; ta chi can xoa credit va giai phong giu cho. */
    private Outcome onPendingUpdateExpired(String subscriptionId) {
        SubscriptionDocument subscription = subscriptions.findByProviderSubscriptionIdAndActiveTrue(subscriptionId)
                .orElseThrow(() -> new Unmatched("SUBSCRIPTION_NOT_FOUND"));
        PaymentOrder order = orderPersistence.findByUserIdAndStatusAndOrderType(subscription.getUserId(),
                PaymentOrderStatus.PENDING, PaymentOrderType.PLAN_UPGRADE).orElse(null);
        if (order == null || !PaymentGatewayPort.PaymentNotification.PROVIDER_STRIPE.equals(order.provider())) {
            return Outcome.handled("NO_PENDING_UPGRADE");
        }
        boolean closed = upgrades.failUpgrade(order, "STRIPE_PENDING_UPDATE_EXPIRED", null);
        return Outcome.handled(closed ? "UPGRADE_EXPIRED" : "NO_PENDING_UPGRADE");
    }

    /** Hoa don nang cap: noi voi order PLAN_UPGRADE dang cho cua chinh user (metadata chua ap dung o pending update). */
    private PaymentOrder pendingUpgradeOrder(InvoiceSnapshot invoice) {
        SubscriptionDocument subscription = subscriptions
                .findByProviderSubscriptionIdAndActiveTrue(invoice.subscriptionId())
                .orElseThrow(() -> new Unmatched("SUBSCRIPTION_NOT_FOUND"));
        if (subscription.getProviderCustomerId() != null
                && !subscription.getProviderCustomerId().equals(invoice.customerId())) {
            throw new Unmatched("CUSTOMER_MISMATCH");
        }
        PaymentOrder order = orderPersistence.findByUserIdAndStatusAndOrderType(subscription.getUserId(),
                PaymentOrderStatus.PENDING, PaymentOrderType.PLAN_UPGRADE)
                .orElseThrow(() -> new Unmatched("NO_PENDING_UPGRADE_ORDER"));
        if (!PaymentGatewayPort.PaymentNotification.PROVIDER_STRIPE.equals(order.provider())) {
            throw new Unmatched("ORDER_PROVIDER_MISMATCH");
        }
        return order;
    }

    private Outcome onSubscriptionChanged(String subscriptionId) {
        var remote = billing.retrieveSubscription(subscriptionId);
        SubscriptionDocument subscription = subscriptions.findByProviderSubscriptionIdAndActiveTrue(subscriptionId)
                .orElseThrow(() -> new Unmatched("SUBSCRIPTION_NOT_FOUND"));
        if (subscription.getPlanType() == null || !subscription.getPlanType().isPaid()) {
            return Outcome.handled("NO_PAID_PERIOD");
        }
        SubscriptionStatus mapped = mapStatus(remote.status(), subscription.getStatus());
        // Fulfillment can change the plan and period while Stripe status is being synchronized.
        long updated = subscriptions.syncStripeSubscriptionStatus(subscription.getId(), subscriptionId,
                java.util.Arrays.stream(PlanType.values()).filter(PlanType::isPaid).toList(),
                mapped, remote.cancelAtPeriodEnd(), Instant.now());
        return Outcome.handled(updated > 0 ? "SUBSCRIPTION_SYNCED:" + mapped : "NO_PAID_PERIOD");
    }

    static SubscriptionStatus mapStatus(String stripeStatus, SubscriptionStatus current) {
        if (stripeStatus == null) return current;
        return switch (stripeStatus) {
            case "active", "trialing" -> SubscriptionStatus.ACTIVE;
            case "past_due", "unpaid" -> SubscriptionStatus.PAST_DUE;
            case "incomplete" -> SubscriptionStatus.INCOMPLETE;
            case "canceled", "incomplete_expired" -> SubscriptionStatus.CANCELLED;
            default -> current;
        };
    }

    private record Outcome(boolean unmatched, String detail) {
        static Outcome handled(String detail) { return new Outcome(false, detail); }
        static Outcome unmatched(String reason) { return new Outcome(true, reason); }
    }

    private static final class Unmatched extends RuntimeException {
        Unmatched(String reason) { super(reason, null, false, false); }
    }
}
