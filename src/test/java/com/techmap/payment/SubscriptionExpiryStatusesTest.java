package com.techmap.payment;

import com.techmap.payment.application.subscription.service.SubscriptionExpirationWriter;
import com.techmap.payment.application.subscription.service.SubscriptionExpiryService;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.credit.persistence.CreditAccountRepository;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantRepository;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionRepository;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxRepository;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderRepository;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Ky het han ve FREE ke ca khi dang PAST_DUE (gia han the that bai) hoac da bi huy. */
class SubscriptionExpiryStatusesTest {
    private static final Instant NOW = Instant.parse("2026-12-15T12:00:00Z");

    private static SubscriptionDocument ended(SubscriptionStatus status) {
        return SubscriptionDocument.builder().id("sub-" + status).userId("user-1").planType(PlanType.PRO)
                .status(status).currentPeriodEnd(NOW.minusSeconds(1)).active(true).build();
    }

    @Test
    void endedPeriodsExpireWhetherActivePastDueOrCancelled() {
        for (SubscriptionStatus status : List.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.PAST_DUE,
                SubscriptionStatus.CANCELLED)) {
            SubscriptionRepository repository = mock(SubscriptionRepository.class);
            SubscriptionExpirationWriter writer = mock(SubscriptionExpirationWriter.class);
            SubscriptionDocument doc = ended(status);
            when(repository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(doc));

            new SubscriptionExpiryService(repository, writer).ensureExpiredForUser("user-1", NOW);

            verify(writer).expire(doc.getId(), "user-1", doc.getCurrentPeriodEnd(), NOW);
        }
    }

    @Test
    void incompleteSubscriptionsAndRunningPeriodsAreLeftAlone() {
        SubscriptionRepository repository = mock(SubscriptionRepository.class);
        SubscriptionExpirationWriter writer = mock(SubscriptionExpirationWriter.class);
        when(repository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(ended(SubscriptionStatus.INCOMPLETE)));
        new SubscriptionExpiryService(repository, writer).ensureExpiredForUser("user-1", NOW);

        SubscriptionDocument running = ended(SubscriptionStatus.PAST_DUE);
        running.setCurrentPeriodEnd(NOW.plusSeconds(60));
        when(repository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(running));
        new SubscriptionExpiryService(repository, writer).ensureExpiredForUser("user-1", NOW);

        verify(writer, never()).expire(any(), any(), any(), any());
    }

    @Test
    void theScheduledScanLooksForAllExpirableStatuses() {
        SubscriptionRepository repository = mock(SubscriptionRepository.class);
        SubscriptionExpirationWriter writer = mock(SubscriptionExpirationWriter.class);
        SubscriptionDocument pastDue = ended(SubscriptionStatus.PAST_DUE);
        when(repository.findTop100ByPlanTypeInAndStatusInAndActiveTrueAndCurrentPeriodEndLessThanEqualOrderByCurrentPeriodEndAsc(
                anyList(), anyList(), any())).thenReturn(List.of(pastDue));

        new SubscriptionExpiryService(repository, writer).expireEndedSubscriptions();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SubscriptionStatus>> statuses = ArgumentCaptor.forClass(List.class);
        verify(repository).findTop100ByPlanTypeInAndStatusInAndActiveTrueAndCurrentPeriodEndLessThanEqualOrderByCurrentPeriodEndAsc(
                anyList(), statuses.capture(), any());
        assertThat(statuses.getValue()).containsExactlyInAnyOrder(SubscriptionStatus.ACTIVE,
                SubscriptionStatus.PAST_DUE, SubscriptionStatus.CANCELLED);
        verify(writer).expire(eq(pastDue.getId()), eq("user-1"), eq(pastDue.getCurrentPeriodEnd()), any());
    }

    @Test
    void theWriterClaimAcceptsPastDueAndCancelledPeriods() {
        MongoTemplate mongoTemplate = mock(MongoTemplate.class);
        var writer = new SubscriptionExpirationWriter(mongoTemplate, mock(CreditGrantRepository.class),
                mock(CreditAccountRepository.class), mock(CreditTransactionRepository.class),
                mock(PaymentOutboxRepository.class), mock(RenewalReminderRepository.class));

        // Claim khong thanh cong (khong co ban ghi khop) nen chi can xem dieu kien truy van.
        assertThat(writer.expire("sub-1", "user-1", NOW.minusSeconds(1), NOW)).isFalse();

        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        verify(mongoTemplate).findAndModify(query.capture(), any(Update.class), any(FindAndModifyOptions.class),
                eq(SubscriptionDocument.class));
        String claim = String.valueOf(query.getValue().getQueryObject().get("status"));
        assertThat(claim).contains("ACTIVE").contains("PAST_DUE").contains("CANCELLED").doesNotContain("INCOMPLETE");
    }
}
