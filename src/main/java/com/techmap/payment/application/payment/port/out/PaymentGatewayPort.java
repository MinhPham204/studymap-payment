package com.techmap.payment.application.payment.port.out;

import java.time.Instant;

/** Provider-neutral contract for one-time payment links. */
public interface PaymentGatewayPort {
    PaymentLink createPaymentLink(CreatePaymentLink command);
    PaymentLink getPaymentLink(long orderCode);
    PaymentLink cancelPaymentLink(long orderCode, String reason);
    PaymentNotification verifyWebhook(PaymentWebhookPayload payload);

    record CreatePaymentLink(long orderCode, long amountVnd, String description,
                             String returnUrl, String cancelUrl, Instant expiresAt) {}

    record PaymentLink(String providerPaymentId, long orderCode, long amountVnd,
                       long amountPaidVnd, String transactionReference, Instant paidAt,
                       String status, String checkoutUrl) {}

    record PaymentWebhookPayload(String code, String description, boolean success,
                                 PaymentWebhookData data, String signature) {}

    record PaymentWebhookData(long orderCode, long amountVnd, String description,
                              String accountNumber, String reference, String transactionDateTime,
                              String currency, String paymentLinkId, String status,
                              String statusDescription, String counterAccountBankId,
                              String counterAccountBankName, String counterAccountName,
                              String counterAccountNumber, String virtualAccountName,
                              String virtualAccountNumber) {}

    record PaymentNotification(long orderCode, long amountVnd, String currency,
                               String providerTransactionId, String paymentLinkId,
                               String status, Instant paidAt, boolean success) {}
}
