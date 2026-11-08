package com.techmap.payment.application.payment.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentOrderCheckoutService {
    private final CreatePaymentOrderService createOrderService;
    private final PaymentOrderPersistencePort orderPersistence;
    private final PaymentGatewayPort paymentGateway;

    public PaymentOrder createCheckout(String userId, com.techmap.payment.domain.payment.PaymentOrderType orderType,
                                       String productCode, String idempotencyKey) {
        PaymentOrder order = createOrderService.create(userId, orderType, productCode, idempotencyKey);
        if (order.status() != PaymentOrderStatus.PENDING) return order;
        if (order.checkoutUrl() != null && !order.checkoutUrl().isBlank()) return order;

        Instant expiresAt = Instant.now().plusSeconds(30 * 60L);
        String description = payOSDescription(order.orderCode());
        PaymentGatewayPort.PaymentLink link;
        try {
            link = paymentGateway.createPaymentLink(new PaymentGatewayPort.CreatePaymentLink(
                    order.orderCode(), order.productSnapshot().amountVnd(), description,
                    null, null, expiresAt));
        } catch (RuntimeException providerError) {
            try {
                link = recoverExistingLink(order);
            } catch (RuntimeException recoveryFailure) {
                PaymentOrder expired = new PaymentOrder(order.id(), order.orderCode(), order.userId(), order.orderType(),
                        order.productSnapshot(), PaymentOrderStatus.EXPIRED, order.provider(), order.paymentLinkId(),
                        order.checkoutUrl(), expiresAt, order.paidAt(), order.fulfilledAt(), "PAYOS_LINK_CREATION_FAILED",
                        order.requestKey(), order.requestFingerprint(), order.createdAt(), Instant.now(), order.version());
                PaymentOrder savedExpired = orderPersistence.save(expired);
                createOrderService.releaseUpgradeReservation(savedExpired);
                throw recoveryFailure;
            }
        }
        if (link.orderCode() != order.orderCode() || link.amountVnd() != order.productSnapshot().amountVnd()) {
            log.error("PayOS payment-link data did not match the order; validation=orderCode_amount");
            throw new AppException(ErrorCode.PAYMENT_PROVIDER_ERROR);
        }
        if (link.checkoutUrl() == null || link.checkoutUrl().isBlank()) {
            log.error("PayOS payment-link lookup returned no checkout URL; providerPaymentLinkIdPresent={}",
                    link.providerPaymentId() != null && !link.providerPaymentId().isBlank());
            throw new AppException(ErrorCode.PAYMENT_PROVIDER_ERROR);
        }
        PaymentOrder linked = new PaymentOrder(order.id(), order.orderCode(), order.userId(), order.orderType(),
                order.productSnapshot(), order.status(), "PAYOS", link.providerPaymentId(), link.checkoutUrl(),
                expiresAt, order.paidAt(), order.fulfilledAt(), order.reviewReason(), order.requestKey(),
                order.requestFingerprint(), order.createdAt(), Instant.now(), order.version());
        try {
            return orderPersistence.save(linked);
        } catch (RuntimeException persistenceError) {
            return orderPersistence.findByIdAndUserId(order.id(), userId)
                    .filter(saved -> saved.checkoutUrl() != null && !saved.checkoutUrl().isBlank())
                    .orElseThrow(() -> persistenceError);
        }
    }

    public PaymentOrder getOwnedOrder(String userId, String orderId) {
        return orderPersistence.findByIdAndUserId(orderId, userId)
                .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_ORDER_NOT_FOUND));
    }

    public PaymentOrder getOwnedOrderByOrderCode(String userId, long orderCode) {
        return orderPersistence.findByOrderCode(orderCode)
                .filter(order -> userId.equals(order.userId()))
                .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_ORDER_NOT_FOUND));
    }

    public PaymentOrder cancelOwnedOrder(String userId, String orderId) {
        PaymentOrder order = getOwnedOrder(userId, orderId);
        if (order.status() != PaymentOrderStatus.PENDING || order.paymentLinkId() == null) {
            throw new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT);
        }
        PaymentGatewayPort.PaymentLink cancelled;
        try {
            cancelled = paymentGateway.cancelPaymentLink(order.orderCode(), "Cancelled by customer");
        } catch (RuntimeException providerError) {
            throw new AppException(ErrorCode.PAYMENT_PROVIDER_ERROR);
        }
        if (!"CANCELLED".equalsIgnoreCase(cancelled.status())) {
            throw new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT);
        }
        PaymentOrder updated = new PaymentOrder(order.id(), order.orderCode(), order.userId(), order.orderType(),
                order.productSnapshot(), PaymentOrderStatus.CANCELLED, order.provider(), order.paymentLinkId(),
                order.checkoutUrl(), order.linkExpiresAt(), order.paidAt(), order.fulfilledAt(), order.reviewReason(),
                order.requestKey(), order.requestFingerprint(), order.createdAt(), Instant.now(), order.version());
        PaymentOrder saved = orderPersistence.save(updated);
        createOrderService.releaseUpgradeReservation(saved);
        return saved;
    }

    private PaymentGatewayPort.PaymentLink recoverExistingLink(PaymentOrder order) {
        try {
            return paymentGateway.getPaymentLink(order.orderCode());
        } catch (RuntimeException providerError) {
            log.error("PayOS payment-link recovery failed after create error; exceptionType={}, causeTypes={}",
                    providerError.getClass().getSimpleName(), causeTypes(providerError));
            throw new AppException(ErrorCode.PAYMENT_PROVIDER_ERROR);
        }
    }

    private String causeTypes(Throwable error) {
        StringBuilder types = new StringBuilder();
        Throwable cause = error.getCause();
        int depth = 0;
        while (cause != null && cause != error && depth++ < 8) {
            if (!types.isEmpty()) types.append(" -> ");
            types.append(cause.getClass().getSimpleName());
            error = cause;
            cause = cause.getCause();
        }
        return types.isEmpty() ? "[]" : types.toString();
    }

    private String payOSDescription(long orderCode) {
        String suffix = Long.toString(orderCode);
        if (suffix.length() > 7) suffix = suffix.substring(suffix.length() - 7);
        return "MM" + suffix;
    }
}
