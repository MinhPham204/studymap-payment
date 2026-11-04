package com.techmap.payment.infrastructure.messaging;

import com.techmap.payment.infrastructure.config.RabbitConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "payment.outbox", name = "enabled", havingValue = "true", matchIfMissing = true)
public class PaymentOutboxDispatcher {
    private final PaymentOutboxRepository repository;
    private final RabbitTemplate rabbitTemplate;

    @Scheduled(fixedDelayString = "${payment.outbox.interval-ms:5000}")
    public void dispatchPending() {
        Instant now = Instant.now();
        List<PaymentOutboxDocument> due = repository
                .findTop100ByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc("PENDING", now);
        for (PaymentOutboxDocument event : due) dispatch(event, now);
    }

    private void dispatch(PaymentOutboxDocument event, Instant now) {
        try {
            rabbitTemplate.convertAndSend(RabbitConfig.PAYMENT_EVENTS_EXCHANGE,
                    event.getRoutingKey(), event.getPayload());
        } catch (Exception failure) {
            scheduleRetry(event, now);
            return;
        }
        event.setStatus("SENT");
        event.setSentAt(now);
        try {
            repository.save(event);
        } catch (Exception persistenceFailure) {
            // Database still has PENDING, so a later retry may redeliver the same stable eventId.
            log.error("Payment outbox sent marker failed eventId={}", event.getEventId());
        }
    }

    private void scheduleRetry(PaymentOutboxDocument event, Instant now) {
        int attempts = event.getAttemptCount() + 1;
        event.setAttemptCount(attempts);
        long delaySeconds = Math.min(300, 1L << Math.min(attempts, 8));
        event.setNextAttemptAt(now.plusSeconds(delaySeconds));
        try {
            repository.save(event);
        } catch (Exception persistenceFailure) {
            log.error("Payment outbox retry state update failed eventId={}", event.getEventId());
        }
        log.warn("Payment event delivery will retry eventId={} attempt={}", event.getEventId(), attempts);
    }
}
