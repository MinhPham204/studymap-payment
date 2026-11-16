package com.techmap.payment.application.payment.service;

import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort.InvoiceSnapshot;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Cap quyen loi cho mot hoa don Stripe da tra bang duong fulfillment duy nhat. Dung chung cho webhook va
 * doi soat. So tien duoc chuyen nguyen ven: sai so tien thi {@code fulfill} dua order vao REVIEW_REQUIRED.
 */
@Component
@RequiredArgsConstructor
public class StripeInvoiceFulfiller {
    private final PaymentFulfillmentService fulfillment;
    private final SubscriptionRepository subscriptions;

    /** @return ket qua cua {@link PaymentFulfillmentService#fulfill}. */
    public String fulfill(PaymentOrder order, InvoiceSnapshot invoice) {
        var notification = new PaymentGatewayPort.PaymentNotification(order.orderCode(), invoice.amountPaid(),
                invoice.currency() == null ? "" : invoice.currency().toUpperCase(), invoice.id(), null,
                invoice.status(), invoice.paidAt() == null ? Instant.now() : invoice.paidAt(), true,
                PaymentGatewayPort.PaymentNotification.PROVIDER_STRIPE, invoice.periodStart(), invoice.periodEnd(),
                invoice.subscriptionId());
        String result = fulfillment.fulfill(notification);
        if ("FULFILLED".equals(result) || "ALREADY_FULFILLED".equals(result)) {
            linkCustomer(order.userId(), invoice.customerId());
        }
        return result;
    }

    private void linkCustomer(String userId, String customerId) {
        if (customerId == null) return;
        subscriptions.findByUserIdAndActiveTrue(userId).ifPresent(subscription -> {
            if (!customerId.equals(subscription.getProviderCustomerId())) {
                subscription.setProviderCustomerId(customerId);
                subscriptions.save(subscription);
            }
        });
    }
}
