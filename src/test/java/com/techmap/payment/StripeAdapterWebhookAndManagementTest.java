package com.techmap.payment;

import com.stripe.StripeClient;
import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.infrastructure.stripe.StripeCatalogRefDocument;
import com.techmap.payment.infrastructure.stripe.StripeCatalogRefRepository;
import com.techmap.payment.infrastructure.stripe.StripeCustomerRefRepository;
import com.techmap.payment.infrastructure.stripe.StripeProperties;
import com.techmap.payment.infrastructure.stripe.StripeSubscriptionBillingAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Xac minh webhook bang chu ky that (tu ky) va cac thao tac doc/quan ly cua adapter Stripe. */
class StripeAdapterWebhookAndManagementTest {
    private static final String SECRET = "whsec_test_secret";

    private StripeSubscriptionBillingAdapterTest.RecordingGetter getter;
    private final Map<String, StripeCatalogRefDocument> catalog = new HashMap<>();
    private StripeCatalogRefRepository catalogRepo;

    @BeforeEach
    void setUp() {
        getter = new StripeSubscriptionBillingAdapterTest.RecordingGetter();
        catalogRepo = mock(StripeCatalogRefRepository.class);
        when(catalogRepo.findByRefKey(any())).thenAnswer(c -> Optional.ofNullable(catalog.get(c.getArgument(0))));
        when(catalogRepo.save(any())).thenAnswer(c -> {
            StripeCatalogRefDocument doc = c.getArgument(0);
            catalog.put(doc.getRefKey(), doc);
            return doc;
        });
    }

    private StripeSubscriptionBillingAdapter adapter(boolean enabled) throws Exception {
        var props = new StripeProperties(enabled, "sk_test_abc", SECRET, "http://localhost:3000/billing/success",
                "http://localhost:3000/billing/cancel", "http://localhost:3000/billing", false);
        Constructor<StripeSubscriptionBillingAdapter> ctor = StripeSubscriptionBillingAdapter.class
                .getDeclaredConstructor(StripeProperties.class, StripeCatalogRefRepository.class,
                        StripeCustomerRefRepository.class, Supplier.class);
        ctor.setAccessible(true);
        return ctor.newInstance(props, catalogRepo, mock(StripeCustomerRefRepository.class),
                (Supplier<StripeClient>) () -> new StripeClient(getter));
    }

    private static String payload() {
        return "{\"id\":\"evt_1\",\"object\":\"event\",\"api_version\":\"2026-10-28.endive\","
                + "\"created\":1795000000,\"type\":\"invoice.paid\","
                + "\"data\":{\"object\":{\"id\":\"in_1\",\"object\":\"invoice\"}}}";
    }

    private static String header(String payload, String secret, long timestamp) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = HexFormat.of().formatHex(mac.doFinal((timestamp + "." + payload).getBytes(StandardCharsets.UTF_8)));
        return "t=" + timestamp + ",v1=" + signature;
    }

    private static void assertSignatureInvalid(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_SIGNATURE_INVALID));
    }

    @Test
    void validSignatureReturnsOnlyTheEventIdentity() throws Exception {
        String body = payload();
        var event = adapter(true).verifyWebhook(body, header(body, SECRET, Instant.now().getEpochSecond()));

        assertThat(event.id()).isEqualTo("evt_1");
        assertThat(event.type()).isEqualTo("invoice.paid");
        assertThat(event.objectId()).isEqualTo("in_1");
    }

    @Test
    void wrongSecretTamperedBodyMissingHeaderAndStaleTimestampAreRejected() throws Exception {
        var adapter = adapter(true);
        String body = payload();
        long now = Instant.now().getEpochSecond();

        assertSignatureInvalid(() -> adapter.verifyWebhook(body, sign(body, "whsec_other", now)));
        assertSignatureInvalid(() -> adapter.verifyWebhook(body.replace("in_1", "in_2"), sign(body, SECRET, now)));
        assertSignatureInvalid(() -> adapter.verifyWebhook(body, null));
        assertSignatureInvalid(() -> adapter.verifyWebhook(body, ""));
        assertSignatureInvalid(() -> adapter.verifyWebhook(body, "garbage"));
        assertSignatureInvalid(() -> adapter.verifyWebhook(body, sign(body, SECRET, now - 3600)));
        assertSignatureInvalid(() -> adapter.verifyWebhook(null, sign(body, SECRET, now)));
    }

    private static String sign(String body, String secret, long timestamp) {
        try {
            return header(body, secret, timestamp);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void disabledChannelReportsUnavailableInsteadOfAcceptingTheWebhook() throws Exception {
        String body = payload();
        assertThatThrownBy(() -> adapter(false).verifyWebhook(body, header(body, SECRET, Instant.now().getEpochSecond())))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.BILLING_CHANNEL_UNAVAILABLE));
    }

    @Test
    void invoiceSnapshotCarriesSubscriptionPeriodAmountAndMetadata() throws Exception {
        var invoice = adapter(true).retrieveInvoice("in_1");

        assertThat(invoice.id()).isEqualTo("in_1");
        assertThat(invoice.customerId()).isEqualTo("cus_1");
        assertThat(invoice.subscriptionId()).isEqualTo("sub_1");
        assertThat(invoice.billingReason()).isEqualTo("subscription_cycle");
        assertThat(invoice.status()).isEqualTo("paid");
        assertThat(invoice.amountPaid()).isEqualTo(99000);
        assertThat(invoice.currency()).isEqualTo("vnd");
        assertThat(invoice.paidAt()).isEqualTo(Instant.ofEpochSecond(1795000000L));
        assertThat(invoice.periodStart()).isEqualTo(Instant.ofEpochSecond(1795000000L));
        assertThat(invoice.periodEnd()).isEqualTo(Instant.ofEpochSecond(1797592000L));
        assertThat(invoice.subscriptionMetadata()).containsEntry("orderId", "order-1").containsEntry("userId", "user-1");
    }

    @Test
    void subscriptionSnapshotCarriesStatusCancelFlagPeriodEndAndPendingUpdate() throws Exception {
        var subscription = adapter(true).retrieveSubscription("sub_1");

        assertThat(subscription.status()).isEqualTo("past_due");
        assertThat(subscription.cancelAtPeriodEnd()).isTrue();
        assertThat(subscription.currentPeriodEnd()).isEqualTo(Instant.ofEpochSecond(1797592000L));
        assertThat(subscription.pendingUpdate()).isTrue();
        assertThat(subscription.customerId()).isEqualTo("cus_1");
    }

    @Test
    void checkoutSessionSnapshotUsesClientReferenceAsTheOrder() throws Exception {
        var session = adapter(true).retrieveCheckoutSession("cs_1");

        assertThat(session.orderId()).isEqualTo("order-1");
        assertThat(session.userId()).isEqualTo("user-1");
        assertThat(session.subscriptionId()).isEqualTo("sub_1");
        assertThat(session.status()).isEqualTo("complete");
    }

    @Test
    void cancelAtPeriodEndIsSentWithoutAFixedIdempotencyKey() throws Exception {
        var adapter = adapter(true);
        adapter.setCancelAtPeriodEnd("sub_1", true);
        adapter.setCancelAtPeriodEnd("sub_1", false);

        var updates = getter.to("/v1/subscriptions/sub_1");
        assertThat(updates).hasSize(2);
        assertThat(updates.get(0).params()).containsEntry("cancel_at_period_end", true);
        assertThat(updates.get(1).params()).containsEntry("cancel_at_period_end", false);
        assertThat(updates).allSatisfy(call -> assertThat(call.idempotencyKey()).isNull());
    }

    @Test
    void portalConfigurationIsCreatedOnceWithPlanChangeAndCancellationDisabled() throws Exception {
        var adapter = adapter(true);

        String first = adapter.createPortalSession("cus_1");
        String second = adapter.createPortalSession("cus_1");

        assertThat(first).isEqualTo("https://billing.stripe.test/p/session/bps_1");
        assertThat(second).isEqualTo(first);
        var configurations = getter.to("/v1/billing_portal/configurations");
        assertThat(configurations).hasSize(1);
        assertThat(configurations.get(0).idempotencyKey()).isEqualTo("PORTAL_CONFIG");
        String features = String.valueOf(configurations.get(0).params().get("features"));
        assertThat(features).contains("subscription_cancel={enabled=false}")
                .contains("subscription_update={enabled=false}")
                .contains("payment_method_update={enabled=true}").contains("invoice_history={enabled=true}");
        var sessions = getter.to("/v1/billing_portal/sessions");
        assertThat(sessions).hasSize(2);
        assertThat(sessions.get(0).params()).containsEntry("customer", "cus_1").containsEntry("configuration", "bpc_1")
                .containsEntry("return_url", "http://localhost:3000/billing");
    }

    @SuppressWarnings("unused")
    private static SubscriptionBillingPort.BillingEvent unused() { return null; }
}
