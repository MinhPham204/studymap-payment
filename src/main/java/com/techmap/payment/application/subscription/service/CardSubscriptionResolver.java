package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.subscription.port.out.SubscriptionBillingPort;
import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Tim subscription the cua chinh user (khong bao gio nhan customer/subscription id tu client).
 * Dung chung cho huy, bat lai gia han va mo trang quan ly the.
 */
@Component
@RequiredArgsConstructor
public class CardSubscriptionResolver {
    private final SubscriptionRepository subscriptions;
    private final SubscriptionBillingPort billing;

    /** Subscription the tra phi, con tu gia han hoac con trong ky; neu khong: NO_RECURRING_SUBSCRIPTION. */
    SubscriptionDocument requireRunning(String userId, Instant now) {
        requireChannelAvailable();
        SubscriptionDocument subscription = subscriptions.findByUserIdAndActiveTrue(userId)
                .orElseThrow(() -> new AppException(ErrorCode.NO_RECURRING_SUBSCRIPTION));
        if (subscription.getBillingChannel() != BillingChannel.STRIPE || subscription.getPlanType() == null
                || !subscription.getPlanType().isPaid() || blank(subscription.getProviderSubscriptionId())) {
            throw new AppException(ErrorCode.NO_RECURRING_SUBSCRIPTION);
        }
        Instant end = subscription.getCurrentPeriodEnd();
        if (subscription.getStatus() == SubscriptionStatus.CANCELLED && (end == null || !end.isAfter(now))) {
            throw new AppException(ErrorCode.NO_RECURRING_SUBSCRIPTION);
        }
        return subscription;
    }

    /** Khach hang the da tung thanh toan (ke ca khi goi da het ky) de cap nhat the hoac xem hoa don. */
    SubscriptionDocument requireCardCustomer(String userId) {
        requireChannelAvailable();
        SubscriptionDocument subscription = subscriptions.findByUserIdAndActiveTrue(userId)
                .orElseThrow(() -> new AppException(ErrorCode.NO_RECURRING_SUBSCRIPTION));
        if (subscription.getBillingChannel() != BillingChannel.STRIPE || blank(subscription.getProviderCustomerId())) {
            throw new AppException(ErrorCode.NO_RECURRING_SUBSCRIPTION);
        }
        return subscription;
    }

    private void requireChannelAvailable() {
        if (!billing.isAvailable()) throw new AppException(ErrorCode.FEATURE_PENDING);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
