package com.techmap.payment;

import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.techmap.payment.infrastructure.config.PayOSProperties;
import com.techmap.payment.infrastructure.payos.PayOSPaymentGatewayAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import vn.payos.PayOS;
import vn.payos.model.v2.paymentRequests.CreatePaymentLinkRequest;
import vn.payos.model.v2.paymentRequests.CreatePaymentLinkResponse;
import vn.payos.model.v2.paymentRequests.PaymentLink;
import vn.payos.model.v2.paymentRequests.PaymentLinkStatus;
import vn.payos.model.v2.paymentRequests.Transaction;
import vn.payos.model.webhooks.Webhook;
import vn.payos.model.webhooks.WebhookData;
import vn.payos.service.blocking.webhooks.WebhooksService;
import vn.payos.service.blocking.v2.paymentRequests.PaymentRequestsService;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class PayOSPaymentGatewayAdapterTest {
    @Mock PayOS payOS;
    @Mock PaymentRequestsService paymentRequests;
    @Mock WebhooksService webhooks;
    private PayOSPaymentGatewayAdapter adapter;

    @BeforeEach
    void setUp() {
        lenient().when(payOS.paymentRequests()).thenReturn(paymentRequests);
        adapter = new PayOSPaymentGatewayAdapter(payOS,
                new PayOSProperties("client", "api", "checksum", "https://app.test/return", "https://app.test/cancel"));
    }

    @Test
    void createsProviderLinkFromNeutralCommandAndUsesConfiguredUrls() {
        when(paymentRequests.create(any(CreatePaymentLinkRequest.class))).thenReturn(
                CreatePaymentLinkResponse.builder().orderCode(987L).amount(99000L)
                        .bin("970422").accountNumber("123456").accountName("MEMAP").description("MM987")
                        .currency("VND")
                        .paymentLinkId("link-1").checkoutUrl("https://pay.payos.vn/link-1")
                        .qrCode("qr").status(PaymentLinkStatus.PENDING).build());

        PaymentGatewayPort.PaymentLink link = adapter.createPaymentLink(
                new PaymentGatewayPort.CreatePaymentLink(987, 99000, "MM987", null, null,
                        Instant.parse("2026-11-05T00:00:00Z")));

        ArgumentCaptor<CreatePaymentLinkRequest> request = ArgumentCaptor.forClass(CreatePaymentLinkRequest.class);
        verify(paymentRequests).create(request.capture());
        assertThat(request.getValue().getOrderCode()).isEqualTo(987L);
        assertThat(request.getValue().getAmount()).isEqualTo(99000L);
        assertThat(request.getValue().getReturnUrl()).isEqualTo("https://app.test/return");
        assertThat(request.getValue().getCancelUrl()).isEqualTo("https://app.test/cancel");
        assertThat(link.providerPaymentId()).isEqualTo("link-1");
        assertThat(link.checkoutUrl()).isEqualTo("https://pay.payos.vn/link-1");
    }

    @Test
    void getsAndCancelsPaymentLinksByInternalOrderCode() {
        when(paymentRequests.get(987L)).thenReturn(PaymentLink.builder().id("link-1")
                .orderCode(987L).amount(99000L).amountPaid(0L).amountRemaining(99000L)
                .createdAt("2026-11-04T11:00:00Z").transactions(List.of())
                .status(PaymentLinkStatus.PENDING).build());
        when(paymentRequests.cancel(987L, "user requested cancellation")).thenReturn(
                PaymentLink.builder().id("link-1").orderCode(987L).amount(99000L)
                        .amountPaid(0L).amountRemaining(99000L)
                        .createdAt("2026-11-04T11:00:00Z").transactions(List.of())
                        .status(PaymentLinkStatus.CANCELLED).build());

        assertThat(adapter.getPaymentLink(987).status()).isEqualTo("PENDING");
        assertThat(adapter.cancelPaymentLink(987, "user requested cancellation").status()).isEqualTo("CANCELLED");
    }

    @Test
    void mapsPaidAmountReferenceAndProviderLocalTransactionTimeForReconciliation() {
        when(paymentRequests.get(987L)).thenReturn(PaymentLink.builder().id("link-1")
                .orderCode(987L).amount(99000L).amountPaid(99000L).amountRemaining(0L)
                .createdAt("2026-11-04T11:00:00Z").transactions(List.of(Transaction.builder()
                        .reference("tx-1").amount(99000L).accountNumber("123456").description("paid")
                        .transactionDateTime("2026-11-04 18:00:00").build()))
                .status(PaymentLinkStatus.PAID).build());

        PaymentGatewayPort.PaymentLink link = adapter.getPaymentLink(987);

        assertThat(link.amountPaidVnd()).isEqualTo(99000L);
        assertThat(link.transactionReference()).isEqualTo("tx-1");
        assertThat(link.paidAt()).isEqualTo(Instant.parse("2026-11-04T11:00:00Z"));
    }

    @Test
    void verifiesPayOSWebhookWithSdkAndMapsItsVietnamLocalTransactionTime() {
        when(payOS.webhooks()).thenReturn(webhooks);
        when(webhooks.verify(any())).thenReturn(WebhookData.builder().orderCode(987L).amount(99000L)
                .description("MM987").accountNumber("123456").reference("tx-1")
                .transactionDateTime("2026-11-04 18:00:00").currency("VND")
                .paymentLinkId("link-1").code("00").desc("Success")
                .counterAccountBankId("").counterAccountBankName("").counterAccountName("")
                .counterAccountNumber("").virtualAccountName("").virtualAccountNumber("").build());

        PaymentGatewayPort.PaymentNotification notification = adapter.verifyWebhook(
                new PaymentGatewayPort.PaymentWebhookPayload("00", "success", true,
                        new PaymentGatewayPort.PaymentWebhookData(987, 99000, "MM987", "123456",
                                "tx-1", "2026-11-04 18:00:00", "VND", "link-1", "00", "Success",
                                "", "", "", "", "", ""), "signature"));

        ArgumentCaptor<Object> webhook = ArgumentCaptor.forClass(Object.class);
        verify(webhooks).verify(webhook.capture());
        assertThat(webhook.getValue()).isInstanceOf(Webhook.class);
        assertThat(((Webhook) webhook.getValue()).getSignature()).isEqualTo("signature");
        assertThat(notification.orderCode()).isEqualTo(987L);
        assertThat(notification.success()).isTrue();
        assertThat(notification.paidAt()).isEqualTo(Instant.parse("2026-11-04T11:00:00Z"));
        assertThat(notification.provider()).isEqualTo("PAYOS");
        assertThat(notification.hasProviderPeriod()).isFalse();
    }

    @Test
    void providerStatusOtherThanSuccessCodeIsNotASuccessfulNotification() {
        when(payOS.webhooks()).thenReturn(webhooks);
        when(webhooks.verify(any())).thenReturn(WebhookData.builder().orderCode(987L).amount(99000L)
                .description("MM987").accountNumber("123456").reference("tx-1")
                .transactionDateTime("2026-11-04 18:00:00").currency("VND")
                .paymentLinkId("link-1").code("01").desc("Failed")
                .counterAccountBankId("").counterAccountBankName("").counterAccountName("")
                .counterAccountNumber("").virtualAccountName("").virtualAccountNumber("").build());

        PaymentGatewayPort.PaymentNotification notification = adapter.verifyWebhook(
                new PaymentGatewayPort.PaymentWebhookPayload("00", "success", true,
                        new PaymentGatewayPort.PaymentWebhookData(987, 99000, "MM987", "123456",
                                "tx-1", "2026-11-04 18:00:00", "VND", "link-1", "01", "Failed",
                                "", "", "", "", "", ""), "signature"));

        assertThat(notification.success()).isFalse();
    }
}
