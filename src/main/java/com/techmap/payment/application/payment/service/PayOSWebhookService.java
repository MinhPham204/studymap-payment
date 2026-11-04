package com.techmap.payment.application.payment.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.techmap.payment.application.payment.port.out.PaymentOrderPersistencePort;
import com.techmap.payment.domain.payment.PaymentOrder;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.infrastructure.payment.persistence.ProcessedPaymentCallbackPersistenceAdapter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class PayOSWebhookService {
    private static final Set<PaymentOrderStatus> ACCEPTABLE_STATES =
            Set.of(PaymentOrderStatus.PENDING, PaymentOrderStatus.CANCELLED, PaymentOrderStatus.EXPIRED);

    private final PaymentGatewayPort paymentGateway;
    private final PaymentOrderPersistencePort orderPersistence;
    private final ProcessedPaymentCallbackPersistenceAdapter callbackPersistence;
    private final PaymentFulfillmentService fulfillmentService;

    @Transactional
    public String process(PaymentGatewayPort.PaymentWebhookPayload payload) {
        PaymentGatewayPort.PaymentNotification notification;
        try {
            notification = paymentGateway.verifyWebhook(payload);
        } catch (RuntimeException invalidSignature) {
            throw new AppException(ErrorCode.PAYMENT_SIGNATURE_INVALID);
        }

        String payloadHash = sha256(notification.toString());
        String transactionIdentity = nullSafe(notification.providerTransactionId());
        String callbackIdentity = sha256(notification.orderCode() + ":"
                + (transactionIdentity.isBlank() ? payloadHash : transactionIdentity));
        if (callbackPersistence.existsByCallbackIdentity(callbackIdentity)) return "DUPLICATE";

        PaymentOrder order = orderPersistence.findByOrderCode(notification.orderCode()).orElse(null);
        if (order == null) {
            callbackPersistence.record(callbackIdentity, payloadHash, notification.orderCode(), "UNKNOWN_ORDER");
            return "UNKNOWN_ORDER";
        }
        if (!notification.success() || !"00".equals(notification.status())) {
            callbackPersistence.record(callbackIdentity, payloadHash, notification.orderCode(), "NOT_SUCCESSFUL");
            return "NOT_SUCCESSFUL";
        }
        if (notification.amountVnd() != order.productSnapshot().amountVnd()
                || !"VND".equalsIgnoreCase(nullSafe(notification.currency()))) {
            PaymentOrder review = copyWithStatus(order, PaymentOrderStatus.REVIEW_REQUIRED,
                    order.paidAt(), "PAYOS_AMOUNT_OR_CURRENCY_MISMATCH");
            orderPersistence.save(review);
            callbackPersistence.record(callbackIdentity, payloadHash, notification.orderCode(), "REVIEW_REQUIRED");
            return "REVIEW_REQUIRED";
        }
        if (order.paymentLinkId() != null && notification.paymentLinkId() != null
                && !order.paymentLinkId().equals(notification.paymentLinkId())) {
            orderPersistence.save(copyWithStatus(order, PaymentOrderStatus.REVIEW_REQUIRED,
                    order.paidAt(), "PAYOS_PAYMENT_LINK_MISMATCH"));
            callbackPersistence.record(callbackIdentity, payloadHash, notification.orderCode(), "REVIEW_REQUIRED");
            return "REVIEW_REQUIRED";
        }
        if (notification.providerTransactionId() == null || notification.providerTransactionId().isBlank()) {
            orderPersistence.save(copyWithStatus(order, PaymentOrderStatus.REVIEW_REQUIRED,
                    order.paidAt(), "PAYOS_TRANSACTION_REFERENCE_MISSING"));
            callbackPersistence.record(callbackIdentity, payloadHash, notification.orderCode(), "REVIEW_REQUIRED");
            return "REVIEW_REQUIRED";
        }
        if (order.status() == PaymentOrderStatus.PAID || order.status() == PaymentOrderStatus.FULFILLED) {
            callbackPersistence.record(callbackIdentity, payloadHash, notification.orderCode(), "ALREADY_PAID");
            return "ALREADY_PAID";
        }
        if (!ACCEPTABLE_STATES.contains(order.status())) {
            callbackPersistence.record(callbackIdentity, payloadHash, notification.orderCode(), "ORDER_STATE_CONFLICT");
            return "ORDER_STATE_CONFLICT";
        }

        String outcome = fulfillmentService.fulfill(notification);
        callbackPersistence.record(callbackIdentity, payloadHash, notification.orderCode(), outcome);
        return outcome;
    }

    private PaymentOrder copyWithStatus(PaymentOrder order, PaymentOrderStatus status,
                                        Instant paidAt, String reviewReason) {
        return new PaymentOrder(order.id(), order.orderCode(), order.userId(), order.orderType(),
                order.productSnapshot(), status, order.provider(), order.paymentLinkId(), order.checkoutUrl(),
                order.linkExpiresAt(), paidAt, order.fulfilledAt(), reviewReason,
                order.requestKey(), order.requestFingerprint(), order.createdAt(), Instant.now(), order.version());
    }

    private String nullSafe(String value) {
        return value == null ? "" : value;
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 algorithm is unavailable", impossible);
        }
    }
}
