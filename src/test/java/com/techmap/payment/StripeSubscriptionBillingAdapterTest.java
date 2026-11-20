package com.techmap.payment;

import com.stripe.StripeClient;
import com.stripe.exception.ApiException;
import com.stripe.exception.StripeException;
import com.stripe.model.StripeObject;
import com.stripe.net.ApiMode;
import com.stripe.net.ApiResource;
import com.stripe.net.BaseAddress;
import com.stripe.net.RequestOptions;
import com.stripe.net.StripeResponseGetter;
import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.infrastructure.stripe.StripeCatalogRefDocument;
import com.techmap.payment.infrastructure.stripe.StripeCatalogRefRepository;
import com.techmap.payment.infrastructure.stripe.StripeCustomerRefDocument;
import com.techmap.payment.infrastructure.stripe.StripeCustomerRefRepository;
import com.techmap.payment.infrastructure.stripe.StripeProperties;
import com.techmap.payment.infrastructure.stripe.StripeSubscriptionBillingAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Type;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Kiem tra tham so gui len Stripe (khong goi mang): metadata, idempotency key, price_data VND. */
class StripeSubscriptionBillingAdapterTest {

    /** Ghi lai moi request va tra ve doi tuong gia theo duong dan. */
    static class RecordingGetter implements StripeResponseGetter {
        record Call(String path, Map<String, Object> params, String idempotencyKey) {}
        final List<Call> calls = new ArrayList<>();
        StripeException failWith;
        /** Cho phep test thay JSON tra ve cua subscription / danh sach so du / hoa don. */
        String subscriptionJson;
        String balanceListJson = "{\"object\":\"list\",\"has_more\":false,\"data\":[]}";
        String invoiceJson;

        @Override
        public <T extends StripeObject> T request(BaseAddress address, ApiResource.RequestMethod method, String path,
                                                  Map<String, Object> params, Type type, RequestOptions options,
                                                  ApiMode apiMode) throws StripeException {
            if (failWith != null) throw failWith;
            calls.add(new Call(path, params, options == null ? null : options.getIdempotencyKey()));
            long expires = Instant.now().getEpochSecond() + 1860;
            String json = switch (path) {
                case "/v1/customers" -> "{\"id\":\"cus_1\",\"object\":\"customer\"}";
                case "/v1/products" -> "{\"id\":\"prod_1\",\"object\":\"product\"}";
                case "/v1/prices" -> "{\"id\":\"price_1\",\"object\":\"price\"}";
                case "/v1/test_helpers/test_clocks" -> "{\"id\":\"clock_1\",\"object\":\"test_helpers.test_clock\"}";
                case "/v1/checkout/sessions" -> "{\"id\":\"cs_1\",\"object\":\"checkout.session\","
                        + "\"url\":\"https://checkout.stripe.test/c/cs_1\",\"expires_at\":" + expires + "}";
                case "/v1/invoices/in_1" -> "{\"id\":\"in_1\",\"object\":\"invoice\",\"customer\":\"cus_1\","
                        + "\"status\":\"paid\",\"billing_reason\":\"subscription_cycle\",\"currency\":\"vnd\","
                        + "\"amount_paid\":99000,\"status_transitions\":{\"paid_at\":1795000000},"
                        + "\"parent\":{\"type\":\"subscription_details\",\"subscription_details\":"
                        + "{\"subscription\":\"sub_1\",\"metadata\":{\"orderId\":\"order-1\",\"userId\":\"user-1\"}}},"
                        + "\"lines\":{\"object\":\"list\",\"has_more\":false,\"data\":[{\"id\":\"il_1\","
                        + "\"object\":\"line_item\",\"amount\":99000,"
                        + "\"period\":{\"start\":1795000000,\"end\":1797592000}}]}}";
                case "/v1/customers/cus_1/balance_transactions" -> method == ApiResource.RequestMethod.POST
                        ? "{\"id\":\"cbtxn_1\",\"object\":\"customer_balance_transaction\",\"amount\":-1}"
                        : balanceListJson;
                case "/v1/invoices/in_9" -> invoiceJson != null ? invoiceJson
                        : "{\"id\":\"in_9\",\"object\":\"invoice\",\"status\":\"open\",\"customer\":\"cus_1\"}";
                case "/v1/invoices/in_9/void" -> "{\"id\":\"in_9\",\"object\":\"invoice\",\"status\":\"void\"}";
                case "/v1/subscriptions/sub_1" -> subscriptionJson != null ? subscriptionJson
                        : "{\"id\":\"sub_1\",\"object\":\"subscription\",\"customer\":\"cus_1\","
                        + "\"status\":\"past_due\",\"cancel_at_period_end\":true,\"metadata\":{\"orderId\":\"order-1\"},"
                        + "\"latest_invoice\":\"in_9\",\"pending_update\":{\"expires_at\":1795100000},"
                        + "\"items\":{\"object\":\"list\",\"has_more\":false,\"data\":[{\"id\":\"si_1\","
                        + "\"object\":\"subscription_item\",\"current_period_end\":1797592000}]}}";
                case "/v1/checkout/sessions/cs_1" -> "{\"id\":\"cs_1\",\"object\":\"checkout.session\","
                        + "\"customer\":\"cus_1\",\"subscription\":\"sub_1\",\"client_reference_id\":\"order-1\","
                        + "\"status\":\"complete\",\"metadata\":{\"userId\":\"user-1\",\"orderId\":\"order-1\"}}";
                case "/v1/billing_portal/configurations" -> "{\"id\":\"bpc_1\",\"object\":\"billing_portal.configuration\"}";
                case "/v1/billing_portal/sessions" -> "{\"id\":\"bps_1\",\"object\":\"billing_portal.session\","
                        + "\"url\":\"https://billing.stripe.test/p/session/bps_1\"}";
                default -> throw new IllegalStateException("unexpected path " + path);
            };
            return ApiResource.GSON.fromJson(json, type);
        }

        @Override
        public InputStream requestStream(BaseAddress address, ApiResource.RequestMethod method, String path,
                                         Map<String, Object> params, RequestOptions options, ApiMode apiMode) {
            throw new UnsupportedOperationException();
        }

        List<Call> to(String path) { return calls.stream().filter(c -> c.path().equals(path)).toList(); }
    }

    private RecordingGetter getter;
    private final Map<String, StripeCustomerRefDocument> customers = new HashMap<>();
    private final Map<String, StripeCatalogRefDocument> catalog = new HashMap<>();
    private StripeCatalogRefRepository catalogRepo;
    private StripeCustomerRefRepository customerRepo;

    @BeforeEach
    void setUp() {
        getter = new RecordingGetter();
        customerRepo = mock(StripeCustomerRefRepository.class);
        catalogRepo = mock(StripeCatalogRefRepository.class);
        when(customerRepo.findByUserId(any())).thenAnswer(c -> Optional.ofNullable(customers.get(c.getArgument(0))));
        when(customerRepo.save(any())).thenAnswer(c -> {
            StripeCustomerRefDocument doc = c.getArgument(0);
            customers.put(doc.getUserId(), doc);
            return doc;
        });
        when(catalogRepo.findByRefKey(any())).thenAnswer(c -> Optional.ofNullable(catalog.get(c.getArgument(0))));
        when(catalogRepo.save(any())).thenAnswer(c -> {
            StripeCatalogRefDocument doc = c.getArgument(0);
            catalog.put(doc.getRefKey(), doc);
            return doc;
        });
    }

    private StripeSubscriptionBillingAdapter adapter(StripeProperties props) throws Exception {
        Constructor<StripeSubscriptionBillingAdapter> ctor = StripeSubscriptionBillingAdapter.class
                .getDeclaredConstructor(StripeProperties.class, StripeCatalogRefRepository.class,
                        StripeCustomerRefRepository.class, java.util.function.Supplier.class);
        ctor.setAccessible(true);
        return ctor.newInstance(props, catalogRepo, customerRepo, (java.util.function.Supplier<StripeClient>)
                () -> new StripeClient(getter));
    }

    private static StripeProperties ready(boolean testClock) {
        return new StripeProperties(true, "sk_test_abc", "whsec_x", "http://localhost:3000/billing/success",
                "http://localhost:3000/billing/cancel", "http://localhost:3000/billing", testClock);
    }

    private static SubscriptionBillingPort.CheckoutCommand command(String orderId) {
        return new SubscriptionBillingPort.CheckoutCommand(orderId, 123, "user-1", "cus_1", "PRO_MONTHLY",
                "StudyMap Pro", 99000, PeriodUnit.MONTH, 1);
    }

    @Test
    void channelNotReadyThrowsFeaturePendingWithoutCallingStripe() throws Exception {
        var disabled = new StripeProperties(false, "sk_test_abc", "whsec_x", "s", "c", "p", false);
        var adapter = new StripeSubscriptionBillingAdapter(disabled, catalogRepo, customerRepo);
        assertThat(adapter.isAvailable()).isFalse();
        assertThatThrownBy(() -> adapter.ensureCustomer("user-1")).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.FEATURE_PENDING));
        assertThatThrownBy(() -> adapter.createSubscriptionCheckout(command("order-1")))
                .isInstanceOf(AppException.class);
        assertThat(getter.calls).isEmpty();
    }

    @Test
    void customerIsCreatedOnceWithUserMetadataAndIdempotencyKey() throws Exception {
        var adapter = adapter(ready(false));
        assertThat(adapter.ensureCustomer("user-1")).isEqualTo("cus_1");
        assertThat(adapter.ensureCustomer("user-1")).isEqualTo("cus_1");

        var calls = getter.to("/v1/customers");
        assertThat(calls).hasSize(1);
        assertThat(calls.get(0).idempotencyKey()).isEqualTo("customer:user-1");
        assertThat(String.valueOf(calls.get(0).params().get("metadata"))).contains("user-1");
        assertThat(calls.get(0).params()).doesNotContainKey("test_clock");
        assertThat(getter.to("/v1/test_helpers/test_clocks")).isEmpty();
    }

    @Test
    void testClockIsCreatedAndAttachedOnlyWhenEnabled() throws Exception {
        var adapter = adapter(ready(true));
        adapter.ensureCustomer("user-1");

        assertThat(getter.to("/v1/test_helpers/test_clocks")).hasSize(1);
        assertThat(getter.to("/v1/customers").get(0).params()).containsEntry("test_clock", "clock_1");
        assertThat(customers.get("user-1").getTestClockId()).isEqualTo("clock_1");
    }

    @Test
    void checkoutSessionUsesVndPriceDataMetadataAndIdempotencyKey() throws Exception {
        var adapter = adapter(ready(false));
        var checkout = adapter.createSubscriptionCheckout(command("order-1"));

        assertThat(checkout.sessionId()).isEqualTo("cs_1");
        assertThat(checkout.url()).isEqualTo("https://checkout.stripe.test/c/cs_1");
        assertThat(checkout.expiresAt()).isAfter(Instant.now());

        var products = getter.to("/v1/products");
        assertThat(products).hasSize(1);
        assertThat(products.get(0).idempotencyKey()).isEqualTo("PRODUCT:PRO_MONTHLY");

        var session = getter.to("/v1/checkout/sessions");
        assertThat(session).hasSize(1);
        assertThat(session.get(0).idempotencyKey()).isEqualTo("checkout:order-1");
        Map<String, Object> params = session.get(0).params();
        assertThat(String.valueOf(params.get("mode"))).isEqualTo("subscription");
        assertThat(params.get("customer")).isEqualTo("cus_1");
        assertThat(params.get("client_reference_id")).isEqualTo("order-1");
        assertThat(String.valueOf(params.get("success_url"))).contains("orderCode=123").contains("orderId=order-1")
                .contains("provider=stripe");
        assertThat(String.valueOf(params.get("cancel_url"))).contains("orderCode=123").contains("provider=stripe");
        assertThat(String.valueOf(params.get("metadata"))).contains("order-1").contains("user-1").contains("PRO_MONTHLY");
        assertThat(String.valueOf(params.get("subscription_data"))).contains("order-1").contains("user-1");
        String lineItem = String.valueOf(params.get("line_items"));
        assertThat(lineItem).contains("vnd").contains("99000").contains("prod_1").containsIgnoringCase("month");
    }

    @Test
    void productIsCachedAcrossCheckouts() throws Exception {
        var adapter = adapter(ready(false));
        adapter.createSubscriptionCheckout(command("order-1"));
        adapter.createSubscriptionCheckout(command("order-2"));

        assertThat(getter.to("/v1/products")).hasSize(1);
        assertThat(getter.to("/v1/checkout/sessions")).extracting(RecordingGetter.Call::idempotencyKey)
                .containsExactly("checkout:order-1", "checkout:order-2");
    }

    @Test
    void priceIsCreatedIdempotentlyPerSnapshotAndCached() throws Exception {
        var adapter = adapter(ready(false));
        var cmd = new SubscriptionBillingPort.PriceCommand("PREMIUM_MONTHLY", "Premium", 180000, PeriodUnit.MONTH, 1);

        assertThat(adapter.ensurePriceId(cmd)).isEqualTo("price_1");
        assertThat(adapter.ensurePriceId(cmd)).isEqualTo("price_1");

        var prices = getter.to("/v1/prices");
        assertThat(prices).hasSize(1);
        assertThat(prices.get(0).idempotencyKey()).isEqualTo("PRICE:PREMIUM_MONTHLY:180000:MONTH:1");
        assertThat(String.valueOf(prices.get(0).params().get("currency"))).isEqualTo("vnd");
        assertThat(String.valueOf(prices.get(0).params().get("unit_amount"))).startsWith("180000");
        assertThat(catalog).containsKeys("PRODUCT:PREMIUM_MONTHLY", "PRICE:PREMIUM_MONTHLY:180000:MONTH:1");
    }

    @Test
    void providerFailureBecomesProviderErrorWithoutLeakingDetails() throws Exception {
        getter.failWith = new ApiException("secret-detail-from-stripe", "req_1", "api_error", 500, null);
        var adapter = adapter(ready(false));

        assertThatThrownBy(() -> adapter.createSubscriptionCheckout(command("order-1")))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_PROVIDER_ERROR);
                    assertThat(e.getMessage()).doesNotContain("secret-detail");
                });
    }
}
