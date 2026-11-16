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

    /**
     * Ket qua thanh toan trung lap theo provider. `success` da bao gom viec provider xac nhan thanh cong
     * (vi du PayOS ma "00"). Cac truong periodStart, periodEnd va providerSubscriptionId chi co voi thanh toan dinh ky (Stripe).
     */
    record PaymentNotification(long orderCode, long amountVnd, String currency,
                               String providerTransactionId, String paymentLinkId,
                               String status, Instant paidAt, boolean success,
                               String provider, Instant periodStart, Instant periodEnd,
                               String providerSubscriptionId) {
        public static final String PROVIDER_PAYOS = "PAYOS";
        public static final String PROVIDER_STRIPE = "STRIPE";

        /** Thanh toan mot lan cua PayOS (khong co ky do provider cap). */
        public PaymentNotification(long orderCode, long amountVnd, String currency,
                                   String providerTransactionId, String paymentLinkId,
                                   String status, Instant paidAt, boolean success) {
            this(orderCode, amountVnd, currency, providerTransactionId, paymentLinkId, status, paidAt, success,
                    PROVIDER_PAYOS, null, null, null);
        }

        public boolean hasProviderPeriod() {
            return periodStart != null && periodEnd != null && periodEnd.isAfter(periodStart);
        }
    }
}
