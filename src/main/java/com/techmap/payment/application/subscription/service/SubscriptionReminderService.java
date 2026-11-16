package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.domain.subscription.BillingChannel;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderDocument;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderRepository;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderStatus;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
@RequiredArgsConstructor
public class SubscriptionReminderService {
    private final RenewalReminderRepository reminderRepository;
    private final SubscriptionRepository subscriptionRepository;

    @Transactional
    public ReminderState getForUser(String userId, Instant now) {
        RenewalReminderDocument reminder = reminderRepository.findTopByUserIdOrderByExpiredPeriodEndDesc(userId)
                .orElse(null);
        if (reminder == null) return new ReminderState(false, null, null, null);
        if (reminder.getStatus() == RenewalReminderStatus.SNOOZED && reminder.getSnoozedUntil() != null
                && !reminder.getSnoozedUntil().isAfter(now)) {
            reminder.setStatus(RenewalReminderStatus.ACTIVE);
            reminder.setSnoozedUntil(null);
            reminderRepository.save(reminder);
        }
        boolean visible = reminder.getStatus() == RenewalReminderStatus.ACTIVE
                && !hasRunningCardSubscription(userId);
        if (reminder.getStatus() == RenewalReminderStatus.SNOOZED
                && reminder.getSnoozedUntil() != null && reminder.getSnoozedUntil().isAfter(now)) {
            visible = false;
        }
        return new ReminderState(visible, reminder.getStatus(), reminder.getExpiredPeriodEnd(),
                reminder.getSnoozedUntil());
    }

    /** Subscription the tu gia han: khong nhac thanh toan lai kieu PayOS. */
    private boolean hasRunningCardSubscription(String userId) {
        return subscriptionRepository.findByUserIdAndActiveTrue(userId)
                .filter(subscription -> subscription.getBillingChannel() == BillingChannel.STRIPE
                        && subscription.getPlanType() != null && subscription.getPlanType().isPaid())
                .isPresent();
    }

    @Transactional
    public ReminderState snooze(String userId, Instant now) {
        RenewalReminderDocument reminder = activeReminder(userId, now);
        reminder.setStatus(RenewalReminderStatus.SNOOZED);
        reminder.setSnoozedUntil(now.plus(24, ChronoUnit.HOURS));
        return toState(reminderRepository.save(reminder), false);
    }

    @Transactional
    public ReminderState decline(String userId, Instant now) {
        RenewalReminderDocument reminder = activeReminder(userId, now);
        reminder.setStatus(RenewalReminderStatus.DECLINED);
        reminder.setSnoozedUntil(null);
        return toState(reminderRepository.save(reminder), false);
    }

    private RenewalReminderDocument activeReminder(String userId, Instant now) {
        RenewalReminderDocument reminder = reminderRepository.findTopByUserIdOrderByExpiredPeriodEndDesc(userId)
                .orElseThrow(() -> new AppException(ErrorCode.RENEWAL_REMINDER_NOT_ACTIVE));
        if (reminder.getStatus() != RenewalReminderStatus.ACTIVE
                && reminder.getStatus() != RenewalReminderStatus.SNOOZED) {
            throw new AppException(ErrorCode.RENEWAL_REMINDER_NOT_ACTIVE);
        }
        if (reminder.getStatus() == RenewalReminderStatus.SNOOZED && reminder.getSnoozedUntil() != null
                && reminder.getSnoozedUntil().isAfter(now)) {
            throw new AppException(ErrorCode.RENEWAL_REMINDER_NOT_ACTIVE);
        }
        return reminder;
    }

    private ReminderState toState(RenewalReminderDocument reminder, boolean visible) {
        return new ReminderState(visible, reminder.getStatus(), reminder.getExpiredPeriodEnd(),
                reminder.getSnoozedUntil());
    }

    public record ReminderState(boolean visible, RenewalReminderStatus status,
                                Instant expiredPeriodEnd, Instant snoozedUntil) {}
}
