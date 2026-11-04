package com.techmap.payment.infrastructure.payos;

import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.techmap.payment.infrastructure.config.PayOSProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import vn.payos.PayOS;
import vn.payos.model.v2.paymentRequests.CreatePaymentLinkRequest;
import vn.payos.model.webhooks.Webhook;
import vn.payos.model.webhooks.WebhookData;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

@Component
@RequiredArgsConstructor
public class PayOSPaymentGatewayAdapter implements PaymentGatewayPort {
    private final PayOS payOS;
    private final PayOSProperties properties;

    @Override
    public PaymentLink createPaymentLink(CreatePaymentLink command) {
        long expiresAt = command.expiresAt() == null ? 0 : command.expiresAt().getEpochSecond();
        var response = payOS.paymentRequests().create(CreatePaymentLinkRequest.builder()
                .orderCode(command.orderCode())
                .amount(command.amountVnd())
                .description(command.description())
                .returnUrl(command.returnUrl() == null ? properties.returnUrl() : command.returnUrl())
                .cancelUrl(command.cancelUrl() == null ? properties.cancelUrl() : command.cancelUrl())
                .expiredAt(expiresAt == 0 ? null : expiresAt)
                .build());
        return new PaymentLink(response.getPaymentLinkId(), command.orderCode(),
                command.amountVnd(), 0, null, null, "PENDING", response.getCheckoutUrl());
    }

    @Override
    public PaymentLink getPaymentLink(long orderCode) {
        return toGatewayPaymentLink(payOS.paymentRequests().get(orderCode));
    }

    @Override
    public PaymentLink cancelPaymentLink(long orderCode, String reason) {
        return toGatewayPaymentLink(payOS.paymentRequests().cancel(orderCode, reason));
    }

    @Override
    public PaymentNotification verifyWebhook(PaymentWebhookPayload payload) {
        var verified = payOS.webhooks().verify(Webhook.builder()
                .code(payload.code())
                .desc(payload.description())
                .success(payload.success())
                .signature(payload.signature())
                .data(WebhookData.builder()
                        .orderCode(payload.data().orderCode())
                        .amount(payload.data().amountVnd())
                        .description(payload.data().description())
                        .accountNumber(payload.data().accountNumber())
                        .reference(payload.data().reference())
                        .transactionDateTime(payload.data().transactionDateTime())
                        .currency(payload.data().currency())
                        .paymentLinkId(payload.data().paymentLinkId())
                        .code(payload.data().status())
                        .desc(payload.data().statusDescription())
                        .counterAccountBankId(payload.data().counterAccountBankId())
                        .counterAccountBankName(payload.data().counterAccountBankName())
                        .counterAccountName(payload.data().counterAccountName())
                        .counterAccountNumber(payload.data().counterAccountNumber())
                        .virtualAccountName(payload.data().virtualAccountName())
                        .virtualAccountNumber(payload.data().virtualAccountNumber())
                        .build())
                .build());
        Instant paidAt = parseTransactionTime(payload.data().transactionDateTime());
        return new PaymentNotification(verified.getOrderCode(), verified.getAmount(),
                verified.getCurrency(), verified.getReference(), verified.getPaymentLinkId(),
                verified.getCode(), paidAt, payload.success());
    }

    private Instant parseTransactionTime(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (java.time.format.DateTimeParseException ignored) {
            return LocalDateTime.parse(value, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                    .atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
        }
    }

    private PaymentLink toGatewayPaymentLink(vn.payos.model.v2.paymentRequests.PaymentLink link) {
        var transaction = link.getTransactions() == null || link.getTransactions().isEmpty()
                ? null : link.getTransactions().get(link.getTransactions().size() - 1);
        Instant paidAt = transaction == null ? null : parseTransactionTime(transaction.getTransactionDateTime());
        return new PaymentLink(link.getId(), link.getOrderCode(), link.getAmount(),
                link.getAmountPaid() == null ? 0 : link.getAmountPaid(),
                transaction == null ? null : transaction.getReference(), paidAt,
                link.getStatus() == null ? "UNKNOWN" : link.getStatus().name(), null);
    }
}
