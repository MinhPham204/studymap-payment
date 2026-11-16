package com.techmap.payment;

import com.techmap.payment.application.credit.service.FreeCreditGrantWriter;
import com.techmap.payment.application.credit.service.MonthlyFreeCreditService;
import com.techmap.payment.application.subscription.service.SubscriptionExpiryService;
import com.techmap.payment.domain.credit.CreditSource;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantRepository;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import com.techmap.payment.application.subscription.port.out.PlanCatalogPort;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.Plan;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MockitoExtension.class)
class MonthlyFreeCreditServiceTest {
    @Mock CreditGrantRepository grantRepository;
    @Mock SubscriptionRepository subscriptionRepository;
    @Mock FreeCreditGrantWriter grantWriter;
    @Mock SubscriptionExpiryService expiryService;
    @Mock EntitlementPeriodRepository entitlementPeriodRepository;
    @Mock PlanCatalogPort planCatalogPort;

    @Test
    void grantsExactlyOneLocalCalendarMonthAndSkipsActivePro() {
        Instant now = Instant.parse("2026-11-30T17:30:00Z"); // Dec 1 in Ho Chi Minh City.
        when(subscriptionRepository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.empty());
        when(grantRepository.findByUserIdAndSourceAndPeriodKey("user-1", CreditSource.FREE, "2026-12"))
                .thenReturn(List.of());
        MonthlyFreeCreditService service = new MonthlyFreeCreditService(grantRepository,
                subscriptionRepository, grantWriter, expiryService, planCatalogPort, entitlementPeriodRepository);
        when(planCatalogPort.findByType(PlanType.FREE)).thenReturn(Optional.of(new Plan("FREE", "Free",
                PlanType.FREE, 0, PeriodUnit.MONTH, 1, 50, 1, 10, true, true)));
        when(entitlementPeriodRepository.findByPeriodId(anyString())).thenReturn(Optional.empty());
        when(entitlementPeriodRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        service.ensureCurrentPeriod("user-1", now);

        ArgumentCaptor<Instant> start = ArgumentCaptor.forClass(Instant.class);
        ArgumentCaptor<Instant> end = ArgumentCaptor.forClass(Instant.class);
        verify(grantWriter).create(eq("user-1"), eq("2026-12"), start.capture(), end.capture(), eq(now), anyString());
        assertThat(start.getValue()).isEqualTo(Instant.parse("2026-11-30T17:00:00Z"));
        assertThat(end.getValue()).isEqualTo(Instant.parse("2026-12-31T17:00:00Z"));

        when(subscriptionRepository.findByUserIdAndActiveTrue("pro-user")).thenReturn(Optional.of(
                SubscriptionDocument.builder().planType(PlanType.PRO).status(SubscriptionStatus.ACTIVE)
                        .currentPeriodEnd(now.plusSeconds(3600)).active(true).build()));
        service.ensureCurrentPeriod("pro-user", now);
        verify(grantRepository, never()).findByUserIdAndSourceAndPeriodKey("pro-user", CreditSource.FREE, "2026-12");
    }

    @Test
    void existingMonthlyGrantMakesRefreshIdempotent() {
        Instant now = Instant.parse("2026-11-04T12:00:00Z");
        when(subscriptionRepository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.empty());
        when(grantRepository.findByUserIdAndSourceAndPeriodKey("user-1", CreditSource.FREE, "2026-11"))
                .thenReturn(List.of(com.techmap.payment.infrastructure.credit.persistence.CreditGrantDocument.builder()
                        .status(com.techmap.payment.domain.credit.CreditGrantStatus.ACTIVE).build()));

        when(planCatalogPort.findByType(PlanType.FREE)).thenReturn(Optional.of(new Plan("FREE", "Free",
                PlanType.FREE, 0, PeriodUnit.MONTH, 1, 50, 1, 10, true, true)));
        when(entitlementPeriodRepository.findByPeriodId(anyString())).thenReturn(Optional.empty());
        new MonthlyFreeCreditService(grantRepository, subscriptionRepository, grantWriter, expiryService,
                planCatalogPort, entitlementPeriodRepository)
                .ensureCurrentPeriod("user-1", now);

        verifyNoInteractions(grantWriter);
    }

    @Test
    void concurrentCreateOfTheSameFreePeriodReusesTheWinnerInsteadOfFailing() {
        Instant now = Instant.parse("2026-11-04T12:00:00Z");
        when(subscriptionRepository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.empty());
        when(planCatalogPort.findByType(PlanType.FREE)).thenReturn(Optional.of(new Plan("FREE", "Free",
                PlanType.FREE, 0, PeriodUnit.MONTH, 1, 50, 1, 10, true, true)));
        var winner = com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument.builder()
                .periodId("p").build();
        when(entitlementPeriodRepository.findByPeriodId(anyString()))
                .thenReturn(Optional.empty()).thenReturn(Optional.of(winner));
        when(entitlementPeriodRepository.save(any())).thenThrow(new org.springframework.dao.DuplicateKeyException("dup"));
        when(grantRepository.findByUserIdAndSourceAndPeriodKey("user-1", CreditSource.FREE, "2026-11"))
                .thenReturn(List.of(com.techmap.payment.infrastructure.credit.persistence.CreditGrantDocument.builder()
                        .status(com.techmap.payment.domain.credit.CreditGrantStatus.ACTIVE).build()));

        new MonthlyFreeCreditService(grantRepository, subscriptionRepository, grantWriter, expiryService,
                planCatalogPort, entitlementPeriodRepository).ensureCurrentPeriod("user-1", now);

        verify(entitlementPeriodRepository, times(2)).findByPeriodId(anyString());
        verify(entitlementPeriodRepository, times(1)).save(any());
    }
}
