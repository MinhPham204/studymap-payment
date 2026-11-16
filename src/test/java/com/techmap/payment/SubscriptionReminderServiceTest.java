package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.subscription.service.SubscriptionReminderService;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderDocument;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderRepository;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SubscriptionReminderServiceTest {
    @Mock RenewalReminderRepository repository;

    @Test
    void snoozeHidesForExactly24HoursThenBecomesVisibleAgain() {
        Instant now = Instant.parse("2026-11-04T12:00:00Z");
        RenewalReminderDocument reminder = reminder(RenewalReminderStatus.ACTIVE, null);
        when(repository.findTopByUserIdOrderByExpiredPeriodEndDesc("user-1")).thenReturn(Optional.of(reminder));
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
        SubscriptionReminderService service = new SubscriptionReminderService(repository, org.mockito.Mockito.mock(com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository.class));

        var snoozed = service.snooze("user-1", now);
        assertThat(snoozed.visible()).isFalse();
        assertThat(snoozed.status()).isEqualTo(RenewalReminderStatus.SNOOZED);
        assertThat(snoozed.snoozedUntil()).isEqualTo(now.plusSeconds(24 * 60 * 60));

        assertThat(service.getForUser("user-1", now.plusSeconds(24 * 60 * 60 - 1)).visible()).isFalse();
        assertThat(service.getForUser("user-1", now.plusSeconds(24 * 60 * 60)).visible()).isTrue();
        assertThat(reminder.getStatus()).isEqualTo(RenewalReminderStatus.ACTIVE);
        assertThat(reminder.getSnoozedUntil()).isNull();
    }

    @Test
    void declineHidesReminderForThatPeriodAndCannotBeReused() {
        RenewalReminderDocument reminder = reminder(RenewalReminderStatus.ACTIVE, null);
        when(repository.findTopByUserIdOrderByExpiredPeriodEndDesc("user-1")).thenReturn(Optional.of(reminder));
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
        SubscriptionReminderService service = new SubscriptionReminderService(repository, org.mockito.Mockito.mock(com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository.class));

        var declined = service.decline("user-1", Instant.now());

        assertThat(declined.visible()).isFalse();
        assertThat(declined.status()).isEqualTo(RenewalReminderStatus.DECLINED);
        assertThat(service.getForUser("user-1", Instant.now()).visible()).isFalse();
        assertThatThrownBy(() -> service.snooze("user-1", Instant.now())).isInstanceOf(AppException.class);
    }

    private RenewalReminderDocument reminder(RenewalReminderStatus status, Instant snoozedUntil) {
        return RenewalReminderDocument.builder().id("reminder-1").userId("user-1")
                .expiredPeriodEnd(Instant.parse("2026-11-04T11:00:00Z")).eventId("event-1")
                .status(status).snoozedUntil(snoozedUntil).build();
    }
}
