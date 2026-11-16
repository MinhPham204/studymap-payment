package com.techmap.payment;

import com.techmap.payment.application.subscription.service.SubscriptionReminderService;
import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderDocument;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderRepository;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderStatus;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** Nhac thanh toan lai kieu PayOS khong hien cho subscription the dang tu gia han. */
@ExtendWith(MockitoExtension.class)
class SubscriptionReminderCardChannelTest {
    @Mock RenewalReminderRepository reminders;
    @Mock SubscriptionRepository subscriptions;
    private SubscriptionReminderService service;
    private static final Instant NOW = Instant.parse("2026-12-15T12:00:00Z");

    @BeforeEach
    void setUp() {
        service = new SubscriptionReminderService(reminders, subscriptions);
        when(reminders.findTopByUserIdOrderByExpiredPeriodEndDesc("user-1")).thenReturn(Optional.of(
                RenewalReminderDocument.builder().id("r1").userId("user-1")
                        .expiredPeriodEnd(NOW.minusSeconds(3600)).eventId("e1")
                        .status(RenewalReminderStatus.ACTIVE).build()));
    }

    private void currentSubscription(PlanType plan, BillingChannel channel) {
        when(subscriptions.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(SubscriptionDocument.builder()
                .id("s1").userId("user-1").planType(plan).status(SubscriptionStatus.ACTIVE).billingChannel(channel)
                .active(true).build()));
    }

    @Test
    void reminderIsHiddenWhileACardSubscriptionIsRunning() {
        currentSubscription(PlanType.PRO, BillingChannel.STRIPE);
        assertThat(service.getForUser("user-1", NOW).visible()).isFalse();
    }

    @Test
    void reminderStaysVisibleForPayosUsersAndForAccountsBackOnFree() {
        currentSubscription(PlanType.PRO, BillingChannel.PAYOS);
        assertThat(service.getForUser("user-1", NOW).visible()).isTrue();

        currentSubscription(PlanType.FREE, BillingChannel.STRIPE);
        assertThat(service.getForUser("user-1", NOW).visible()).isTrue();
    }
}
