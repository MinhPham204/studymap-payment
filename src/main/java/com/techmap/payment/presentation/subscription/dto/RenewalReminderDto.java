package com.techmap.payment.presentation.subscription.dto;

import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderStatus;

import java.time.Instant;

public record RenewalReminderDto(boolean visible, RenewalReminderStatus status,
                                 Instant expiredPeriodEnd, Instant snoozedUntil) {
}
