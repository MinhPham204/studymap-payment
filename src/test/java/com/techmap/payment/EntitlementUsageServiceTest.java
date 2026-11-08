package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.subscription.service.EntitlementUsageService;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementUsageReservationRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class EntitlementUsageServiceTest {
    private final EntitlementPeriodRepository periods = mock(EntitlementPeriodRepository.class);
    private final EntitlementUsageReservationRepository reservations = mock(EntitlementUsageReservationRepository.class);
    private final EntitlementUsageService service = new EntitlementUsageService(periods, reservations);

    @Test
    void reserveCommitAndRepeatedCommitAccountRoadmapExactlyOnce() {
        EntitlementPeriodDocument period = period();
        when(periods.findByPeriodId("period-1")).thenReturn(Optional.of(period));
        when(periods.save(any())).thenAnswer(call -> call.getArgument(0));
        when(reservations.findById("period-1:ROADMAP:create-1")).thenReturn(Optional.empty());
        when(reservations.save(any())).thenAnswer(call -> call.getArgument(0));

        service.reserve("user-1", "period-1", "ROADMAP", "create-1", 1);
        var reservation = org.mockito.ArgumentCaptor.forClass(
                com.techmap.payment.infrastructure.subscription.persistence.EntitlementUsageReservationDocument.class);
        verify(reservations).save(reservation.capture());
        when(reservations.findById("period-1:ROADMAP:create-1")).thenReturn(Optional.of(reservation.getValue()));
        service.commit("user-1", "period-1", "ROADMAP", "create-1");
        var committed = org.mockito.ArgumentCaptor.forClass(
                com.techmap.payment.infrastructure.subscription.persistence.EntitlementUsageReservationDocument.class);
        verify(reservations, times(2)).save(committed.capture());
        when(reservations.findById("period-1:ROADMAP:create-1")).thenReturn(Optional.of(committed.getAllValues().getLast()));

        service.commit("user-1", "period-1", "ROADMAP", "create-1");

        assertThat(period.getRoadmapsReserved()).isZero();
        assertThat(period.getRoadmapsCreated()).isEqualTo(1);
        verify(periods, times(2)).save(period);
    }

    @Test
    void uploadReservationCannotExceedQuotaAndCanBeReleased() {
        EntitlementPeriodDocument period = period();
        period.setUploadQuotaBytes(100);
        period.setUploadUsedBytes(70);
        when(periods.findByPeriodId("period-1")).thenReturn(Optional.of(period));
        when(periods.save(any())).thenAnswer(call -> call.getArgument(0));
        when(reservations.findById(anyString())).thenReturn(Optional.empty());
        when(reservations.save(any())).thenAnswer(call -> call.getArgument(0));

        assertThatThrownBy(() -> service.reserve("user-1", "period-1", "UPLOAD", "too-large", 31))
                .isInstanceOf(AppException.class);
        service.reserve("user-1", "period-1", "UPLOAD", "ok", 30);
        when(reservations.findById("period-1:UPLOAD:ok")).thenReturn(Optional.of(
                com.techmap.payment.infrastructure.subscription.persistence.EntitlementUsageReservationDocument.builder()
                        .id("period-1:UPLOAD:ok").userId("user-1").periodId("period-1").resource("UPLOAD")
                        .operationId("ok").amount(30).status("RESERVED").build()));
        service.release("user-1", "period-1", "UPLOAD", "ok");

        assertThat(period.getUploadUsedBytes()).isEqualTo(70);
        assertThat(period.getUploadReservedBytes()).isZero();
    }

    private EntitlementPeriodDocument period() {
        return EntitlementPeriodDocument.builder().periodId("period-1").userId("user-1").status("ACTIVE")
                .periodStart(Instant.now().minusSeconds(10)).periodEnd(Instant.now().plusSeconds(1000))
                .roadmapQuota(2).roadmapsCreated(0).roadmapsReserved(0)
                .uploadQuotaBytes(100).uploadUsedBytes(0).uploadReservedBytes(0)
                .creditQuota(10).creditUsed(0).creditReserved(0).build();
    }
}
