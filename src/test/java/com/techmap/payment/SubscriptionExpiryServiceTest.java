package com.techmap.payment;

import com.techmap.payment.application.subscription.service.SubscriptionExpirationWriter;
import com.techmap.payment.application.subscription.service.SubscriptionExpiryService;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SubscriptionExpiryServiceTest {
    @Mock SubscriptionRepository repository;
    @Mock SubscriptionExpirationWriter writer;

    @Test
    void ensureOnReadExpiresEndedProAndDoesNotTouchCurrentPro() {
        Instant now = Instant.parse("2026-11-04T12:00:00Z");
        SubscriptionDocument ended = SubscriptionDocument.builder().id("sub-ended").userId("user-1")
                .planType(PlanType.PRO).status(SubscriptionStatus.ACTIVE).currentPeriodEnd(now.minusSeconds(1))
                .active(true).build();
        when(repository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(ended));
        SubscriptionExpiryService service = new SubscriptionExpiryService(repository, writer);

        service.ensureExpiredForUser("user-1", now);

        verify(writer).expire("sub-ended", "user-1", ended.getCurrentPeriodEnd(), now);
        SubscriptionDocument current = SubscriptionDocument.builder().id("sub-current").userId("user-1")
                .planType(PlanType.PRO).status(SubscriptionStatus.ACTIVE).currentPeriodEnd(now.plusSeconds(1))
                .active(true).build();
        when(repository.findByUserIdAndActiveTrue("user-2")).thenReturn(Optional.of(current));
        service.ensureExpiredForUser("user-2", now);
        verify(writer, never()).expire(eq("sub-current"), anyString(), any(), any());
    }
}
