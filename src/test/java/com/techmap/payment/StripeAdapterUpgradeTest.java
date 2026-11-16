package com.techmap.payment;

import com.stripe.StripeClient;
import com.stripe.exception.ApiException;
import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.infrastructure.stripe.StripeCatalogRefRepository;
import com.techmap.payment.infrastructure.stripe.StripeCustomerRefRepository;
import com.techmap.payment.infrastructure.stripe.StripeProperties;
import com.techmap.payment.infrastructure.stripe.StripeSubscriptionBillingAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** Tham so gui len Stripe cho nang cap bang the: credit, doi gia, void hoa don va hoan credit idempotent. */
class StripeAdapterUpgradeTest {
    private StripeSubscriptionBillingAdapterTest.RecordingGetter getter;

    @BeforeEach
    void setUp() {
        getter = new StripeSubscriptionBillingAdapterTest.RecordingGetter();
    }

    private StripeSubscriptionBillingAdapter adapter() throws Exception {
        var props = new StripeProperties(true, "sk_test_abc", "whsec_x", "s", "c", "p", false);
        Constructor<StripeSubscriptionBillingAdapter> ctor = StripeSubscriptionBillingAdapter.class
                .getDeclaredConstructor(StripeProperties.class, StripeCatalogRefRepository.class,
                        StripeCustomerRefRepository.class, Supplier.class);
        ctor.setAccessible(true);
        return ctor.newInstance(props, mock(StripeCatalogRefRepository.class), mock(StripeCustomerRefRepository.class),
                (Supplier<StripeClient>) () -> new StripeClient(getter));
    }

    private static String listWith(String... transactions) {
        return "{\"object\":\"list\",\"has_more\":false,\"data\":[" + String.join(",", transactions) + "]}";
    }

    private static String tx(String id, long amount, String orderId, String kind) {
        String metadata = orderId == null ? "{}" : "{\"orderId\":\"" + orderId + "\",\"kind\":\"" + kind + "\"}";
        return "{\"id\":\"" + id + "\",\"object\":\"customer_balance_transaction\",\"amount\":" + amount
                + ",\"metadata\":" + metadata + "}";
    }

    @Test
    void upgradeCreditIsANegativeVndBalanceTaggedWithTheOrderAndIdempotentPerOrder() throws Exception {
        adapter().addUpgradeCredit("cus_1", "order-1", 49500);

        var calls = getter.to("/v1/customers/cus_1/balance_transactions");
        assertThat(calls).hasSize(1);
        assertThat(calls.get(0).idempotencyKey()).isEqualTo("upgrade-credit:order-1");
        assertThat(String.valueOf(calls.get(0).params().get("amount"))).startsWith("-49500");
        assertThat(calls.get(0).params()).containsEntry("currency", "vnd");
        assertThat(String.valueOf(calls.get(0).params().get("metadata"))).contains("order-1").contains("upgrade-credit");
    }

    @Test
    void upgradeUsesThePriceIdNoProrationAnchorNowAndPendingIfIncomplete() throws Exception {
        var outcome = adapter().upgradeSubscription("sub_1", "si_1", "price_9", "order-1");

        var calls = getter.to("/v1/subscriptions/sub_1");
        assertThat(calls).hasSize(1);
        assertThat(calls.get(0).idempotencyKey()).isEqualTo("upgrade-update:order-1");
        var params = calls.get(0).params();
        assertThat(String.valueOf(params.get("items"))).contains("si_1").contains("price_9");
        assertThat(String.valueOf(params.get("proration_behavior"))).isEqualTo("none");
        assertThat(String.valueOf(params.get("payment_behavior"))).isEqualTo("pending_if_incomplete");
        // O API hien tai billing_cycle_anchor la object, khong phai chuoi.
        assertThat(String.valueOf(params.get("billing_cycle_anchor"))).contains("type").contains("now");
        assertThat(outcome.pendingUpdate()).isTrue();
        assertThat(outcome.latestInvoiceId()).isEqualTo("in_9");
    }

    @Test
    void anUpgradeThatWasPaidReportsNoPendingUpdate() throws Exception {
        getter.subscriptionJson = "{\"id\":\"sub_1\",\"object\":\"subscription\",\"customer\":\"cus_1\","
                + "\"status\":\"active\",\"latest_invoice\":\"in_9\",\"items\":{\"object\":\"list\",\"has_more\":false,"
                + "\"data\":[{\"id\":\"si_1\",\"object\":\"subscription_item\"}]}}";

        var outcome = adapter().upgradeSubscription("sub_1", "si_1", "price_9", "order-1");

        assertThat(outcome.pendingUpdate()).isFalse();
        assertThat(outcome.latestInvoiceId()).isEqualTo("in_9");
    }

    @Test
    void aProviderFailureOnUpgradeBecomesProviderError() throws Exception {
        getter.failWith = new ApiException("detail", "req_1", "api_error", 500, null);
        assertThatThrownBy(() -> adapter().upgradeSubscription("sub_1", "si_1", "price_9", "order-1"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_PROVIDER_ERROR));
    }

    @Test
    void subscriptionSnapshotExposesTheItemAndLatestInvoice() throws Exception {
        var snapshot = adapter().retrieveSubscription("sub_1");
        assertThat(snapshot.itemId()).isEqualTo("si_1");
        assertThat(snapshot.latestInvoiceId()).isEqualTo("in_9");
    }

    @Test
    void revertAddsBackOnlyTheMissingAmountOfTheSameOrderAndIgnoresStripesOwnEntries() throws Exception {
        // Stripe tu them cac giao dich khong co metadata cua ta (ap dung/hoan credit vao hoa don) -> bi bo qua.
        getter.balanceListJson = listWith(tx("cbtxn_a", 49500, null, null), tx("cbtxn_b", -49500, null, null),
                tx("cbtxn_c", -49500, "order-1", "upgrade-credit"), tx("cbtxn_d", -1000, "order-2", "upgrade-credit"));

        adapter().revertUpgradeCredit("cus_1", "order-1");

        var creates = getter.calls.stream().filter(c -> c.path().equals("/v1/customers/cus_1/balance_transactions")
                && c.idempotencyKey() != null).toList();
        assertThat(creates).hasSize(1);
        assertThat(creates.get(0).idempotencyKey()).isEqualTo("upgrade-credit-revert:order-1");
        assertThat(String.valueOf(creates.get(0).params().get("amount"))).startsWith("49500");
        assertThat(String.valueOf(creates.get(0).params().get("metadata"))).contains("upgrade-credit-revert");
    }

    @Test
    void revertIsANoOpWhenAlreadyRevertedOrNeverCredited() throws Exception {
        getter.balanceListJson = listWith(tx("cbtxn_c", -49500, "order-1", "upgrade-credit"),
                tx("cbtxn_e", 49500, "order-1", "upgrade-credit-revert"));
        adapter().revertUpgradeCredit("cus_1", "order-1");

        getter.balanceListJson = listWith(tx("cbtxn_d", -1000, "order-2", "upgrade-credit"));
        adapter().revertUpgradeCredit("cus_1", "order-1");

        assertThat(getter.calls.stream().filter(c -> c.idempotencyKey() != null)).isEmpty();
    }

    @Test
    void voidingAnOpenInvoiceCallsStripeButAnAlreadyVoidInvoiceIsLeftAlone() throws Exception {
        var adapter = adapter();
        adapter.voidInvoice("in_9");
        assertThat(getter.to("/v1/invoices/in_9/void")).hasSize(1);

        getter.invoiceJson = "{\"id\":\"in_9\",\"object\":\"invoice\",\"status\":\"void\"}";
        adapter.voidInvoice("in_9");
        assertThat(getter.to("/v1/invoices/in_9/void")).hasSize(1);
    }
}
