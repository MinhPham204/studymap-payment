package com.techmap.payment.application.payment.service;

import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.infrastructure.payment.persistence.PaymentOrderDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentOrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "payment.reconciliation", name = "enabled", havingValue = "true", matchIfMissing = true)
public class PaymentOrderReconciliationJob {
    private final PaymentOrderRepository orderRepository;
    private final PaymentOrderPersistencePort orderPersistence;
    private final PaymentGatewayPort paymentGateway;
    private final PaymentFulfillmentService fulfillmentService;
    private final CreatePaymentOrderService createPaymentOrderService;
    private final StripeOrderReconciler stripeReconciler;
    @Value("${payment.reconciliation.minimum-age-seconds:30}")
    private long minimumAgeSeconds;

    @Scheduled(fixedDelayString = "${payment.reconciliation.interval-ms:60000}")
    public void reconcile() {
        reconcileOnce();
    }

    public void reconcileOnce() {
        Instant olderThan = Instant.now().minusSeconds(minimumAgeSeconds);
        List<PaymentOrderDocument> orders = orderRepository.findTop100ByStatusInAndCreatedAtBeforeOrderByCreatedAtAsc(
                List.of(PaymentOrderStatus.PENDING, PaymentOrderStatus.PAID), olderThan);
        for (PaymentOrderDocument document : orders) {
            try {
                if ("STRIPE".equals(document.getProvider())) {
                    stripeReconciler.reconcile(toDomain(document));
                } else {
                    reconcile(document);
                }
            } catch (RuntimeException exception) {
                log.warn("Reconciliation failed for provider={} orderCode={}: {}", document.getProvider(),
                        document.getOrderCode(), exception.getClass().getSimpleName());
            }
        }
    }

    private void reconcile(PaymentOrderDocument document) {
        PaymentGatewayPort.PaymentLink link = paymentGateway.getPaymentLink(document.getOrderCode());
        String status = link.status() == null ? "UNKNOWN" : link.status().toUpperCase();

        if (!matchesOrder(document, link)) {
            markReview(document, "PAYOS_RECONCILIATION_LINK_MISMATCH");
            return;
        }
        switch (status) {
            case "PAID" -> fulfillmentService.fulfill(new PaymentGatewayPort.PaymentNotification(
                    link.orderCode(), link.amountPaidVnd(), "VND", link.transactionReference(),
                    link.providerPaymentId(), "00", link.paidAt(), true));
            case "CANCELLED" -> updateTerminalStatus(document, PaymentOrderStatus.CANCELLED);
            case "EXPIRED" -> updateTerminalStatus(document, PaymentOrderStatus.EXPIRED);
            case "UNDERPAID" -> markReview(document, "PAYOS_RECONCILIATION_UNDERPAID");
            case "PENDING", "PROCESSING" -> { /* Keep the internal order pending and retry later. */ }
            default -> log.warn("Unknown PayOS status={} for orderCode={}", status, document.getOrderCode());
        }
    }

    private boolean matchesOrder(PaymentOrderDocument order, PaymentGatewayPort.PaymentLink link) {
        return link.orderCode() == order.getOrderCode()
                && link.amountVnd() == order.getProductSnapshot().amountVnd()
                && order.getPaymentLinkId() != null
                && order.getPaymentLinkId().equals(link.providerPaymentId());
    }

    private void updateTerminalStatus(PaymentOrderDocument document, PaymentOrderStatus status) {
        PaymentOrder order = toDomain(document);
        PaymentOrder saved = orderPersistence.save(copyWithStatus(order, status, null));
        createPaymentOrderService.releaseUpgradeReservation(saved);
    }

    private void markReview(PaymentOrderDocument document, String reason) {
        orderPersistence.save(copyWithStatus(toDomain(document), PaymentOrderStatus.REVIEW_REQUIRED, reason));
    }

    private PaymentOrder toDomain(PaymentOrderDocument d) {
        return new PaymentOrder(d.getId(), d.getOrderCode(), d.getUserId(), d.getOrderType(), d.getProductSnapshot(),
                d.getStatus(), d.getProvider(), d.getPaymentLinkId(), d.getCheckoutUrl(), d.getLinkExpiresAt(),
                d.getPaidAt(), d.getFulfilledAt(), d.getReviewReason(), d.getRequestKey(), d.getRequestFingerprint(),
                d.getCreatedAt(), d.getUpdatedAt(), d.getVersion());
    }

    private PaymentOrder copyWithStatus(PaymentOrder order, PaymentOrderStatus status, String reason) {
        return new PaymentOrder(order.id(), order.orderCode(), order.userId(), order.orderType(),
                order.productSnapshot(), status, order.provider(), order.paymentLinkId(), order.checkoutUrl(),
                order.linkExpiresAt(), order.paidAt(), order.fulfilledAt(), reason, order.requestKey(),
                order.requestFingerprint(), order.createdAt(), Instant.now(), order.version());
    }
}
