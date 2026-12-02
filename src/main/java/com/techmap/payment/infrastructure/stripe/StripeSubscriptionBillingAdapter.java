package com.techmap.payment.infrastructure.stripe;

import com.stripe.StripeClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.Event;
import com.stripe.model.Invoice;
import com.stripe.model.InvoiceLineItem;
import com.stripe.net.RequestOptions;
import com.stripe.net.Webhook;
import com.stripe.param.CustomerBalanceTransactionCreateParams;
import com.stripe.param.CustomerBalanceTransactionListParams;
import com.stripe.param.SubscriptionUpdateParams;
import com.stripe.param.billingportal.ConfigurationCreateParams;
import com.stripe.param.CustomerCreateParams;
import com.stripe.param.PriceCreateParams;
import com.stripe.param.ProductCreateParams;
import com.stripe.param.checkout.SessionCreateParams;
import com.stripe.param.testhelpers.TestClockCreateParams;
import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.domain.subscription.PeriodUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Adapter Stripe (sandbox) cho thanh toan the. Bean luon ton tai; khi kenh tat hoac cau hinh khong hop le
 * moi thao tac tra loi "tinh nang chua kha dung" va khong goi Stripe.
 */
@Slf4j
@Component
public class StripeSubscriptionBillingAdapter implements SubscriptionBillingPort {
    /** Stripe Checkout chi nhan thoi han song tu 30 phut tro len. */
    static final long CHECKOUT_TTL_SECONDS = 31 * 60L;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String UPGRADE_CREDIT = "upgrade-credit";
    private static final String UPGRADE_CREDIT_REVERT = "upgrade-credit-revert";

    private final StripeProperties properties;
    private final StripeCatalogRefRepository catalogRefs;
    private final StripeCustomerRefRepository customerRefs;
    private final Supplier<StripeClient> clientSupplier;
    private volatile StripeClient client;

    @Autowired
    public StripeSubscriptionBillingAdapter(StripeProperties properties, StripeCatalogRefRepository catalogRefs,
                                            StripeCustomerRefRepository customerRefs) {
        this(properties, catalogRefs, customerRefs, () -> new StripeClient(properties.secretKey().trim()));
    }

    StripeSubscriptionBillingAdapter(StripeProperties properties, StripeCatalogRefRepository catalogRefs,
                                     StripeCustomerRefRepository customerRefs,
                                     Supplier<StripeClient> clientSupplier) {
        this.properties = properties;
        this.catalogRefs = catalogRefs;
        this.customerRefs = customerRefs;
        this.clientSupplier = clientSupplier;
    }

    @Override
    public boolean isAvailable() {
        return properties.isReady();
    }

    @Override
    public String ensureCustomer(String userId) {
        StripeClient stripe = requireClient();
        var existing = customerRefs.findByUserId(userId);
        if (existing.isPresent()) return existing.get().getCustomerId();
        try {
            String testClockId = null;
            if (properties.attachTestClock()) {
                testClockId = stripe.v1().testHelpers().testClocks().create(TestClockCreateParams.builder()
                        .setFrozenTime(Instant.now().getEpochSecond())
                        .setName("memap-" + shortId(userId)).build(), options("testclock:" + userId)).getId();
            }
            CustomerCreateParams.Builder customer = CustomerCreateParams.builder().putMetadata("userId", userId);
            if (testClockId != null) customer.setTestClock(testClockId);
            String customerId = stripe.v1().customers().create(customer.build(), options("customer:" + userId)).getId();
            try {
                customerRefs.save(StripeCustomerRefDocument.builder().userId(userId).customerId(customerId)
                        .testClockId(testClockId).build());
            } catch (DuplicateKeyException concurrent) {
                return customerRefs.findByUserId(userId).map(StripeCustomerRefDocument::getCustomerId)
                        .orElse(customerId);
            }
            return customerId;
        } catch (StripeException e) {
            throw providerError("ensureCustomer", e);
        }
    }

    @Override
    public HostedCheckout createSubscriptionCheckout(CheckoutCommand command) {
        StripeClient stripe = requireClient();
        try {
            String productId = ensureProductId(stripe, command.planCode(), command.displayName());
            long expiresAt = Instant.now().getEpochSecond() + CHECKOUT_TTL_SECONDS;
            SessionCreateParams.SubscriptionData.Builder subscriptionData = SessionCreateParams.SubscriptionData
                    .builder().putMetadata("orderId", command.orderId()).putMetadata("userId", command.userId())
                    .putMetadata("planCode", command.planCode());
            SessionCreateParams params = SessionCreateParams.builder()
                    .setMode(SessionCreateParams.Mode.SUBSCRIPTION)
                    .setCustomer(command.customerId())
                    .setClientReferenceId(command.orderId())
                    .setSuccessUrl(returnUrl(properties.successUrl(), command.orderId(), command.orderCode()))
                    .setCancelUrl(returnUrl(properties.cancelUrl(), command.orderId(), command.orderCode()))
                    .setExpiresAt(expiresAt)
                    .putMetadata("orderId", command.orderId()).putMetadata("userId", command.userId())
                    .putMetadata("planCode", command.planCode())
                    .setSubscriptionData(subscriptionData.build())
                    .addLineItem(SessionCreateParams.LineItem.builder().setQuantity(1L)
                            .setPriceData(SessionCreateParams.LineItem.PriceData.builder()
                                    .setCurrency("vnd").setProduct(productId).setUnitAmount(command.amountVnd())
                                    .setRecurring(SessionCreateParams.LineItem.PriceData.Recurring.builder()
                                            .setInterval(checkoutInterval(command.periodUnit()))
                                            .setIntervalCount((long) command.periodCount()).build())
                                    .build()).build())
                    .build();
            var session = stripe.v1().checkout().sessions().create(params, options("checkout:" + command.orderId()));
            if (session.getUrl() == null || session.getUrl().isBlank()) {
                log.error("Stripe checkout session returned no URL for orderId={}", command.orderId());
                throw new AppException(ErrorCode.PAYMENT_PROVIDER_ERROR);
            }
            Instant sessionExpiry = session.getExpiresAt() == null ? Instant.ofEpochSecond(expiresAt)
                    : Instant.ofEpochSecond(session.getExpiresAt());
            return new HostedCheckout(session.getId(), session.getUrl(), sessionExpiry);
        } catch (StripeException e) {
            throw providerError("createSubscriptionCheckout", e);
        }
    }

    @Override
    public void expireCheckout(String sessionId) {
        StripeClient stripe = requireClient();
        try {
            stripe.v1().checkout().sessions().expire(sessionId, options("checkout-expire:" + sessionId));
        } catch (StripeException e) {
            throw providerError("expireCheckout", e);
        }
    }

    @Override
    public String ensurePriceId(PriceCommand command) {
        StripeClient stripe = requireClient();
        String refKey = "PRICE:" + command.planCode() + ":" + command.amountVnd() + ":"
                + command.periodUnit().name() + ":" + command.periodCount();
        var cached = catalogRefs.findByRefKey(refKey);
        if (cached.isPresent()) return cached.get().getProviderId();
        try {
            String productId = ensureProductId(stripe, command.planCode(), command.displayName());
            String priceId = stripe.v1().prices().create(PriceCreateParams.builder()
                    .setCurrency("vnd").setUnitAmount(command.amountVnd()).setProduct(productId)
                    .putMetadata("planCode", command.planCode())
                    .setRecurring(PriceCreateParams.Recurring.builder()
                            .setInterval(priceInterval(command.periodUnit()))
                            .setIntervalCount((long) command.periodCount()).build())
                    .build(), options(refKey)).getId();
            return saveRef(refKey, priceId);
        } catch (StripeException e) {
            throw providerError("ensurePriceId", e);
        }
    }

    @Override
    public BillingEvent verifyWebhook(String payload, String signatureHeader) {
        if (!properties.isReady()) throw new AppException(ErrorCode.BILLING_CHANNEL_UNAVAILABLE);
        if (payload == null || signatureHeader == null || signatureHeader.isBlank()) {
            throw new AppException(ErrorCode.PAYMENT_SIGNATURE_INVALID);
        }
        try {
            Event event = Webhook.constructEvent(payload, signatureHeader, properties.webhookSecret().trim());
            String raw = event.getDataObjectDeserializer().getRawJson();
            String objectId = null;
            if (raw != null) {
                objectId = JSON.readTree(raw).path("id").asText(null);
            }
            return new BillingEvent(event.getId(), event.getType(), objectId);
        } catch (SignatureVerificationException | RuntimeException | java.io.IOException e) {
            log.warn("Stripe webhook rejected: {}", e.getClass().getSimpleName());
            throw new AppException(ErrorCode.PAYMENT_SIGNATURE_INVALID);
        }
    }

    @Override
    public InvoiceSnapshot retrieveInvoice(String invoiceId) {
        StripeClient stripe = requireClient();
        try {
            Invoice invoice = stripe.v1().invoices().retrieve(invoiceId);
            String subscriptionId = null;
            Map<String, String> metadata = Map.of();
            if (invoice.getParent() != null && invoice.getParent().getSubscriptionDetails() != null) {
                subscriptionId = invoice.getParent().getSubscriptionDetails().getSubscription();
                if (invoice.getParent().getSubscriptionDetails().getMetadata() != null) {
                    metadata = invoice.getParent().getSubscriptionDetails().getMetadata();
                }
            }
            Instant periodStart = null;
            Instant periodEnd = null;
            if (invoice.getLines() != null && invoice.getLines().getData() != null) {
                for (InvoiceLineItem line : invoice.getLines().getData()) {
                    if (line.getPeriod() != null && line.getPeriod().getStart() != null
                            && line.getPeriod().getEnd() != null) {
                        periodStart = Instant.ofEpochSecond(line.getPeriod().getStart());
                        periodEnd = Instant.ofEpochSecond(line.getPeriod().getEnd());
                        break;
                    }
                }
            }
            Instant paidAt = invoice.getStatusTransitions() == null || invoice.getStatusTransitions().getPaidAt() == null
                    ? null : Instant.ofEpochSecond(invoice.getStatusTransitions().getPaidAt());
            return new InvoiceSnapshot(invoice.getId(), invoice.getCustomer(), subscriptionId,
                    invoice.getBillingReason(), invoice.getStatus(),
                    invoice.getAmountPaid() == null ? 0 : invoice.getAmountPaid(), invoice.getCurrency(), paidAt,
                    periodStart, periodEnd, metadata);
        } catch (StripeException e) {
            throw providerError("retrieveInvoice", e);
        }
    }

    @Override
    public SubscriptionSnapshot retrieveSubscription(String subscriptionId) {
        StripeClient stripe = requireClient();
        try {
            var subscription = stripe.v1().subscriptions().retrieve(subscriptionId);
            Instant currentPeriodEnd = null;
            if (subscription.getItems() != null && subscription.getItems().getData() != null
                    && !subscription.getItems().getData().isEmpty()
                    && subscription.getItems().getData().get(0).getCurrentPeriodEnd() != null) {
                currentPeriodEnd = Instant.ofEpochSecond(
                        subscription.getItems().getData().get(0).getCurrentPeriodEnd());
            }
            return new SubscriptionSnapshot(subscription.getId(), subscription.getCustomer(), subscription.getStatus(),
                    Boolean.TRUE.equals(subscription.getCancelAtPeriodEnd()), currentPeriodEnd,
                    subscription.getPendingUpdate() != null,
                    subscription.getMetadata() == null ? Map.of() : subscription.getMetadata(),
                    itemId(subscription), subscription.getLatestInvoice());
        } catch (StripeException e) {
            throw providerError("retrieveSubscription", e);
        }
    }

    @Override
    public CheckoutSessionSnapshot retrieveCheckoutSession(String sessionId) {
        StripeClient stripe = requireClient();
        try {
            var session = stripe.v1().checkout().sessions().retrieve(sessionId);
            Map<String, String> metadata = session.getMetadata() == null ? Map.of() : session.getMetadata();
            String orderId = session.getClientReferenceId() != null ? session.getClientReferenceId()
                    : metadata.get("orderId");
            return new CheckoutSessionSnapshot(session.getId(), session.getCustomer(), session.getSubscription(),
                    orderId, metadata.get("userId"), session.getStatus());
        } catch (StripeException e) {
            throw providerError("retrieveCheckoutSession", e);
        }
    }

    @Override
    public void setCancelAtPeriodEnd(String subscriptionId, boolean cancelAtPeriodEnd) {
        StripeClient stripe = requireClient();
        try {
            // Khong dat idempotency key co dinh: cung mot subscription co the bat roi tat nhieu lan.
            stripe.v1().subscriptions().update(subscriptionId,
                    SubscriptionUpdateParams.builder().setCancelAtPeriodEnd(cancelAtPeriodEnd).build());
        } catch (StripeException e) {
            throw providerError("setCancelAtPeriodEnd", e);
        }
    }

    @Override
    public String createPortalSession(String customerId) {
        StripeClient stripe = requireClient();
        try {
            String configurationId = ensurePortalConfigurationId(stripe);
            var session = stripe.v1().billingPortal().sessions().create(
                    com.stripe.param.billingportal.SessionCreateParams.builder()
                            .setCustomer(customerId).setConfiguration(configurationId)
                            .setReturnUrl(properties.portalReturnUrl()).build());
            if (session.getUrl() == null || session.getUrl().isBlank()) {
                throw new AppException(ErrorCode.PAYMENT_PROVIDER_ERROR);
            }
            return session.getUrl();
        } catch (StripeException e) {
            throw providerError("createPortalSession", e);
        }
    }

    @Override
    public void addUpgradeCredit(String customerId, String orderId, long amountVnd) {
        StripeClient stripe = requireClient();
        try {
            stripe.v1().customers().balanceTransactions().create(customerId,
                    CustomerBalanceTransactionCreateParams.builder().setAmount(-amountVnd).setCurrency("vnd")
                            .setDescription("StudyMap plan upgrade credit")
                            .putMetadata("orderId", orderId).putMetadata("kind", UPGRADE_CREDIT).build(),
                    options("upgrade-credit:" + orderId));
        } catch (StripeException e) {
            throw providerError("addUpgradeCredit", e);
        }
    }

    @Override
    public void revertUpgradeCredit(String customerId, String orderId) {
        StripeClient stripe = requireClient();
        try {
            // Tong cac giao dich so du do chinh order nay tao ra (credit am, hoan lai duong). Stripe tu tru va
            // hoan credit khi hoa don mo/void nhung khong gan metadata cua ta nen khong bi tinh vao day.
            long net = 0;
            var transactions = stripe.v1().customers().balanceTransactions().list(customerId,
                    CustomerBalanceTransactionListParams.builder().setLimit(100L).build());
            for (var transaction : transactions.getData()) {
                Map<String, String> metadata = transaction.getMetadata();
                if (metadata != null && orderId.equals(metadata.get("orderId"))
                        && (UPGRADE_CREDIT.equals(metadata.get("kind")) || UPGRADE_CREDIT_REVERT.equals(metadata.get("kind")))
                        && transaction.getAmount() != null) {
                    net += transaction.getAmount();
                }
            }
            if (net >= 0) return;
            stripe.v1().customers().balanceTransactions().create(customerId,
                    CustomerBalanceTransactionCreateParams.builder().setAmount(-net).setCurrency("vnd")
                            .setDescription("StudyMap plan upgrade credit reverted")
                            .putMetadata("orderId", orderId).putMetadata("kind", UPGRADE_CREDIT_REVERT).build(),
                    options("upgrade-credit-revert:" + orderId));
        } catch (StripeException e) {
            throw providerError("revertUpgradeCredit", e);
        }
    }

    @Override
    public UpgradeOutcome upgradeSubscription(String subscriptionId, String itemId, String priceId, String orderId) {
        StripeClient stripe = requireClient();
        try {
            // billing_cycle_anchor la object o API hien tai; pending_if_incomplete chi ap dung gia moi khi tra tien thanh cong.
            var subscription = stripe.v1().subscriptions().update(subscriptionId, SubscriptionUpdateParams.builder()
                    .addItem(SubscriptionUpdateParams.Item.builder().setId(itemId).setPrice(priceId).build())
                    .setProrationBehavior(SubscriptionUpdateParams.ProrationBehavior.NONE)
                    .setBillingCycleAnchor(SubscriptionUpdateParams.BillingCycleAnchor.builder()
                            .setType(SubscriptionUpdateParams.BillingCycleAnchor.Type.NOW).build())
                    .setPaymentBehavior(SubscriptionUpdateParams.PaymentBehavior.PENDING_IF_INCOMPLETE)
                    .build(), options("upgrade-update:" + orderId));
            return new UpgradeOutcome(subscription.getPendingUpdate() != null, subscription.getLatestInvoice());
        } catch (StripeException e) {
            throw providerError("upgradeSubscription", e);
        }
    }

    @Override
    public void voidInvoice(String invoiceId) {
        StripeClient stripe = requireClient();
        try {
            Invoice invoice = stripe.v1().invoices().retrieve(invoiceId);
            if ("void".equals(invoice.getStatus())) return;
            stripe.v1().invoices().voidInvoice(invoiceId);
        } catch (StripeException e) {
            throw providerError("voidInvoice", e);
        }
    }

    private static String itemId(com.stripe.model.Subscription subscription) {
        if (subscription.getItems() == null || subscription.getItems().getData() == null
                || subscription.getItems().getData().isEmpty()) {
            return null;
        }
        return subscription.getItems().getData().get(0).getId();
    }

    /** Portal chi cho cap nhat the va xem hoa don; doi goi va huy bat buoc di qua API StudyMap (bao gia, giu cho). */
    private String ensurePortalConfigurationId(StripeClient stripe) throws StripeException {
        String refKey = "PORTAL_CONFIG";
        var cached = catalogRefs.findByRefKey(refKey);
        if (cached.isPresent()) return cached.get().getProviderId();
        String id = stripe.v1().billingPortal().configurations().create(ConfigurationCreateParams.builder()
                .setDefaultReturnUrl(properties.portalReturnUrl())
                .putMetadata("purpose", "memap-card-portal")
                .setFeatures(ConfigurationCreateParams.Features.builder()
                        .setPaymentMethodUpdate(ConfigurationCreateParams.Features.PaymentMethodUpdate.builder()
                                .setEnabled(true).build())
                        .setInvoiceHistory(ConfigurationCreateParams.Features.InvoiceHistory.builder()
                                .setEnabled(true).build())
                        .setSubscriptionCancel(ConfigurationCreateParams.Features.SubscriptionCancel.builder()
                                .setEnabled(false).build())
                        .setSubscriptionUpdate(ConfigurationCreateParams.Features.SubscriptionUpdate.builder()
                                .setEnabled(false).build())
                        .build())
                .build(), options(refKey)).getId();
        return saveRef(refKey, id);
    }

    private String ensureProductId(StripeClient stripe, String planCode, String displayName) throws StripeException {
        String refKey = "PRODUCT:" + planCode;
        var cached = catalogRefs.findByRefKey(refKey);
        if (cached.isPresent()) return cached.get().getProviderId();
        String productId = stripe.v1().products().create(ProductCreateParams.builder()
                .setName(displayName == null || displayName.isBlank() ? planCode : displayName)
                .putMetadata("planCode", planCode).build(), options(refKey)).getId();
        return saveRef(refKey, productId);
    }

    private String saveRef(String refKey, String providerId) {
        try {
            catalogRefs.save(StripeCatalogRefDocument.builder().refKey(refKey).providerId(providerId).build());
            return providerId;
        } catch (DuplicateKeyException concurrent) {
            return catalogRefs.findByRefKey(refKey).map(StripeCatalogRefDocument::getProviderId).orElse(providerId);
        }
    }

    private StripeClient requireClient() {
        if (!properties.isReady()) throw new AppException(ErrorCode.FEATURE_PENDING);
        StripeClient local = client;
        if (local == null) {
            synchronized (this) {
                if (client == null) client = clientSupplier.get();
                local = client;
            }
        }
        return local;
    }

    private static RequestOptions options(String idempotencyKey) {
        return RequestOptions.builder().setIdempotencyKey(idempotencyKey).build();
    }

    private AppException providerError(String operation, StripeException e) {
        // Chi ghi loai loi, ma loi va request id; khong ghi message co the chua du lieu khach hang.
        log.error("Stripe {} failed: type={}, code={}, status={}, requestId={}", operation,
                e.getClass().getSimpleName(), e.getCode(), e.getStatusCode(), e.getRequestId());
        return new AppException(ErrorCode.PAYMENT_PROVIDER_ERROR);
    }

    /** Trang ket qua tra cuu order theo orderCode (giong PayOS); them provider de giao dien hien thi dung kenh. */
    private static String returnUrl(String base, String orderId, long orderCode) {
        String separator = base.contains("?") ? "&" : "?";
        return base + separator + "orderCode=" + orderCode + "&orderId="
                + URLEncoder.encode(orderId, StandardCharsets.UTF_8) + "&provider=stripe";
    }

    private static String shortId(String userId) {
        return userId.length() <= 12 ? userId : userId.substring(0, 12);
    }

    private static SessionCreateParams.LineItem.PriceData.Recurring.Interval checkoutInterval(PeriodUnit unit) {
        return unit == PeriodUnit.YEAR ? SessionCreateParams.LineItem.PriceData.Recurring.Interval.YEAR
                : SessionCreateParams.LineItem.PriceData.Recurring.Interval.MONTH;
    }

    private static PriceCreateParams.Recurring.Interval priceInterval(PeriodUnit unit) {
        return unit == PeriodUnit.YEAR ? PriceCreateParams.Recurring.Interval.YEAR
                : PriceCreateParams.Recurring.Interval.MONTH;
    }
}
