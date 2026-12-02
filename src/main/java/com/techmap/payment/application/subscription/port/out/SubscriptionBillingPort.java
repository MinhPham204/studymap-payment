package com.techmap.payment.application.subscription.port.out;

import com.techmap.payment.domain.subscription.PeriodUnit;

import java.time.Instant;
import java.util.Map;

/**
 * Hop dong voi nha cung cap thanh toan the cho goi tu gia han (Stripe). PayOS khong dung port nay:
 * no chi ho tro link tra tien mot lan qua {@code PaymentGatewayPort}.
 */
public interface SubscriptionBillingPort {

    /** Kenh the da bat va cau hinh hop le (key sandbox + webhook secret). */
    boolean isAvailable();

    /** Tra ve (tao neu chua co) customer cua user tai nha cung cap. */
    String ensureCustomer(String userId);

    /** Mo trang thanh toan cua nha cung cap cho lan dang ky dau tien. */
    HostedCheckout createSubscriptionCheckout(CheckoutCommand command);

    /** Het han checkout chua hoan tat de nguoi dung khong tiep tuc thanh toan voi gia catalog cu. */
    default void expireCheckout(String sessionId) {
        throw new UnsupportedOperationException("Checkout expiration is not supported by this provider");
    }

    /** Tra ve (tao neu chua co) Price idempotent theo gia snapshot; dung cho nang cap goi. */
    String ensurePriceId(PriceCommand command);

    /**
     * Xac minh chu ky va thoi gian cua webhook; nem {@code AppException(PAYMENT_SIGNATURE_INVALID)} khi sai.
     * Chi tra ve dinh danh su kien: trang thai that duoc doc lai tu nha cung cap, khong tin payload.
     */
    BillingEvent verifyWebhook(String payload, String signatureHeader);

    InvoiceSnapshot retrieveInvoice(String invoiceId);

    SubscriptionSnapshot retrieveSubscription(String subscriptionId);

    CheckoutSessionSnapshot retrieveCheckoutSession(String sessionId);

    /** Dat hoac go bo huy vao cuoi ky tai nha cung cap. */
    void setCancelAtPeriodEnd(String subscriptionId, boolean cancelAtPeriodEnd);

    /** Ghi credit (so du am) cho customer bang dung khoan khau tru nang cap; idempotent theo order. */
    void addUpgradeCredit(String customerId, String orderId, long amountVnd);

    /**
     * Xoa credit nang cap cua order sau khi nang cap that bai: chi bu phan con thieu nen goi lai khong anh huong.
     * Stripe tu tra lai credit khi hoa don bi void, nen goi ham nay sau (hoac truoc) khi void deu cho tong bang 0.
     */
    void revertUpgradeCredit(String customerId, String orderId);

    /** Doi gia ngay, thu bu bang hoa don moi va chi ap dung neu thanh toan thanh cong (pending update). */
    UpgradeOutcome upgradeSubscription(String subscriptionId, String itemId, String priceId, String orderId);

    /** Void hoa don chua tra (huy pending update); bo qua neu hoa don da void. */
    void voidInvoice(String invoiceId);

    /** Tao phien trang quan ly the (chi cap nhat the va xem hoa don); tra ve URL co hieu luc ngan. */
    String createPortalSession(String customerId);

    record CheckoutCommand(String orderId, long orderCode, String userId, String customerId, String planCode,
                           String displayName, long amountVnd, PeriodUnit periodUnit, int periodCount) {}

    record HostedCheckout(String sessionId, String url, Instant expiresAt) {}

    record PriceCommand(String planCode, String displayName, long amountVnd,
                        PeriodUnit periodUnit, int periodCount) {}

    /** Su kien webhook da xac minh: loai, id su kien va id doi tuong (hoa don, subscription, phien). */
    record BillingEvent(String id, String type, String objectId) {}

    record InvoiceSnapshot(String id, String customerId, String subscriptionId, String billingReason,
                           String status, long amountPaid, String currency, Instant paidAt,
                           Instant periodStart, Instant periodEnd, Map<String, String> subscriptionMetadata) {}

    /** status la trang thai goc cua nha cung cap (active, past_due, unpaid, incomplete, canceled...). */
    record SubscriptionSnapshot(String id, String customerId, String status, boolean cancelAtPeriodEnd,
                                Instant currentPeriodEnd, boolean pendingUpdate, Map<String, String> metadata,
                                String itemId, String latestInvoiceId) {}

    /** pendingUpdate=true: thanh toan chua hoan tat nen gia moi chua duoc ap dung. */
    record UpgradeOutcome(boolean pendingUpdate, String latestInvoiceId) {}

    record CheckoutSessionSnapshot(String id, String customerId, String subscriptionId, String orderId,
                                   String userId, String status) {}
}
