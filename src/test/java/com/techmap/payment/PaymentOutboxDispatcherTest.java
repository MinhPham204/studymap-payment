package com.techmap.payment;

import com.techmap.payment.infrastructure.config.RabbitConfig;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxDispatcher;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxDocument;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentOutboxDispatcherTest {
    @Mock PaymentOutboxRepository repository;
    @Mock RabbitTemplate rabbitTemplate;

    @Test
    void publishesStableEventThenMarksItSent() {
        PaymentOutboxDocument event = event();
        when(repository.findTop100ByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(eq("PENDING"), any()))
                .thenReturn(List.of(event));
        PaymentOutboxDispatcher dispatcher = new PaymentOutboxDispatcher(repository, rabbitTemplate);

        dispatcher.dispatchPending();

        verify(rabbitTemplate).convertAndSend(RabbitConfig.PAYMENT_EVENTS_EXCHANGE, "credit.consumed", event.getPayload());
        ArgumentCaptor<PaymentOutboxDocument> saved = ArgumentCaptor.forClass(PaymentOutboxDocument.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo("SENT");
        assertThat(saved.getValue().getSentAt()).isNotNull();
        assertThat(saved.getValue().getEventId()).isEqualTo("credit-usage:usage-123");
    }

    @Test
    void brokerFailureKeepsEventPendingAndSchedulesBackoff() {
        PaymentOutboxDocument event = event();
        when(repository.findTop100ByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(eq("PENDING"), any()))
                .thenReturn(List.of(event));
        doThrow(new RuntimeException("broker unavailable")).when(rabbitTemplate)
                .convertAndSend(eq(RabbitConfig.PAYMENT_EVENTS_EXCHANGE), eq("credit.consumed"), any(Object.class));
        PaymentOutboxDispatcher dispatcher = new PaymentOutboxDispatcher(repository, rabbitTemplate);
        Instant before = Instant.now();

        dispatcher.dispatchPending();

        assertThat(event.getStatus()).isEqualTo("PENDING");
        assertThat(event.getAttemptCount()).isEqualTo(1);
        assertThat(event.getNextAttemptAt()).isAfter(before);
        verify(repository).save(event);
    }

    private PaymentOutboxDocument event() {
        return PaymentOutboxDocument.builder().eventId("credit-usage:usage-123").eventType("credit.consumed")
                .routingKey("credit.consumed").aggregateId("user-1")
                .payload(Map.of("eventId", "credit-usage:usage-123", "userId", "user-1"))
                .status("PENDING").attemptCount(0).nextAttemptAt(Instant.now().minusSeconds(2)).build();
    }
}
