package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.subscription.port.out.SubscriptionPersistencePort;
import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.Subscription;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Moi tai khoan chi co mot kenh quan ly quyen loi goi tra phi tai mot thoi diem (PayOS hoac the).
 * Mua Credit khong bi anh huong.
 */
@Component
@RequiredArgsConstructor
public class SubscriptionChannelGuard {
    private final SubscriptionPersistencePort subscriptions;

    /** Dang ky goi bang the: tu choi khi da co subscription the hoac dang co ky tra phi qua PayOS. */
    public void assertCardSubscriptionAllowed(String userId, Instant now) {
        Subscription current = subscriptions.findActiveByUserId(userId).orElse(null);
        if (current == null) return;
        if (cardSubscriptionRunning(current, now)) {
            throw new AppException(ErrorCode.ALREADY_SUBSCRIBED);
        }
        if (payosPeriodRunning(current, now)) {
            throw new AppException(ErrorCode.BILLING_CHANNEL_CONFLICT, ErrorCode.BILLING_CHANNEL_CONFLICT.getMessage()
                    + ": a PayOS-paid plan is active until " + current.getCurrentPeriodEnd());
        }
    }

    /** Mua ky goi hoac nang cap qua PayOS: tu choi khi dang co subscription the chua ket thuc. */
    public void assertPayosPlanPurchaseAllowed(String userId, Instant now) {
        Subscription current = subscriptions.findActiveByUserId(userId).orElse(null);
        if (current != null && cardSubscriptionRunning(current, now)) {
            throw new AppException(ErrorCode.BILLING_CHANNEL_CONFLICT, ErrorCode.BILLING_CHANNEL_CONFLICT.getMessage()
                    + ": a card subscription is still active; manage the plan through the card channel");
        }
    }

    /** Subscription the chua ket thuc: chua het ky, hoac het ky nhung chua bi huy/dat huy cuoi ky. */
    static boolean cardSubscriptionRunning(Subscription sub, Instant now) {
        if (sub.getBillingChannel() != BillingChannel.STRIPE || sub.getPlanType() == null
                || !sub.getPlanType().isPaid()) {
            return false;
        }
        Instant end = sub.getCurrentPeriodEnd();
        if (end == null || end.isAfter(now)) return true;
        return sub.getStatus() != SubscriptionStatus.CANCELLED && !sub.isCancelAtPeriodEnd();
    }

    static boolean payosPeriodRunning(Subscription sub, Instant now) {
        return sub.effectiveBillingChannel() == BillingChannel.PAYOS && sub.getPlanType() != null
                && sub.getPlanType().isPaid() && sub.getCurrentPeriodEnd() != null
                && sub.getCurrentPeriodEnd().isAfter(now);
    }
}
