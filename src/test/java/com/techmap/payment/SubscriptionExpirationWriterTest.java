package com.techmap.payment;

import com.techmap.payment.domain.credit.CreditGrantStatus;
import com.techmap.payment.domain.credit.CreditSource;
import com.techmap.payment.domain.credit.TransactionType;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.credit.persistence.*;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxDocument;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxRepository;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.RenewalReminderRepository;
import com.techmap.payment.application.subscription.service.SubscriptionExpirationWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SubscriptionExpirationWriterTest {
    @Mock MongoTemplate mongoTemplate;
    @Mock CreditGrantRepository grantRepository;
    @Mock CreditAccountRepository accountRepository;
    @Mock CreditTransactionRepository transactionRepository;
    @Mock PaymentOutboxRepository outboxRepository;
    @Mock RenewalReminderRepository reminderRepository;

    @Test
    void expiresProAndGrantInSameTransitionThenQueuesOneStableEvent() {
        Instant periodEnd = Instant.parse("2026-11-04T11:00:00Z");
        Instant now = periodEnd.plusSeconds(1);
        CreditGrantDocument grant = CreditGrantDocument.builder().id("pro-grant").userId("user-1")
                .source(CreditSource.PRO).remainingAmount(125).originalAmount(500).startsAt(periodEnd.minusSeconds(30))
                .expiresAt(periodEnd).grantKey("PRO:order-1").status(CreditGrantStatus.ACTIVE).build();
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(SubscriptionDocument.class))).thenReturn(SubscriptionDocument.builder().id("sub-1")
                .userId("user-1").planType(PlanType.FREE).status(SubscriptionStatus.ACTIVE).active(true).build());
        when(grantRepository.findByUserIdAndSourceAndStatusAndExpiresAtLessThanEqualAndRemainingAmountGreaterThan(
                "user-1", CreditSource.PRO, CreditGrantStatus.ACTIVE, now, 0)).thenReturn(List.of(grant));
        when(accountRepository.findByUserIdAndActiveTrue("user-1")).thenReturn(Optional.of(
                CreditAccountDocument.builder().id("account-1").userId("user-1").balance(180).active(true).build()));
        when(grantRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(transactionRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(accountRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(outboxRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(reminderRepository.findByUserIdAndExpiredPeriodEnd("user-1", periodEnd)).thenReturn(Optional.empty());
        when(reminderRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        boolean expired = new SubscriptionExpirationWriter(mongoTemplate, grantRepository, accountRepository,
                transactionRepository, outboxRepository, reminderRepository).expire("sub-1", "user-1", periodEnd, now);

        assertThat(expired).isTrue();
        assertThat(grant.getRemainingAmount()).isZero();
        assertThat(grant.getStatus()).isEqualTo(CreditGrantStatus.EXPIRED);
        ArgumentCaptor<CreditAccountDocument> account = ArgumentCaptor.forClass(CreditAccountDocument.class);
        verify(accountRepository).save(account.capture());
        assertThat(account.getValue().getBalance()).isEqualTo(55);
        ArgumentCaptor<CreditTransactionDocument> ledger = ArgumentCaptor.forClass(CreditTransactionDocument.class);
        verify(transactionRepository).save(ledger.capture());
        assertThat(ledger.getValue().getType()).isEqualTo(TransactionType.EXPIRATION);
        assertThat(ledger.getValue().getSource()).isEqualTo(CreditSource.PRO);
        ArgumentCaptor<PaymentOutboxDocument> event = ArgumentCaptor.forClass(PaymentOutboxDocument.class);
        verify(outboxRepository).save(event.capture());
        assertThat(event.getValue().getEventId()).isEqualTo("subscription-expired:sub-1:" + periodEnd.toEpochMilli());
        assertThat(event.getValue().getEventType()).isEqualTo("subscription.expired");
    }

    @Test
    void alreadyTransitionedSubscriptionIsIdempotent() {
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(SubscriptionDocument.class))).thenReturn(null);

        boolean expired = new SubscriptionExpirationWriter(mongoTemplate, grantRepository, accountRepository,
                transactionRepository, outboxRepository, reminderRepository).expire("sub-1", "user-1", Instant.now(), Instant.now());

        assertThat(expired).isFalse();
        verifyNoInteractions(grantRepository, accountRepository, transactionRepository, outboxRepository, reminderRepository);
    }
}
