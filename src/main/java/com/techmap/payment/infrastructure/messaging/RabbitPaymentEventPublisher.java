package com.techmap.payment.infrastructure.messaging;

import com.techmap.payment.application.messaging.PaymentEventPublisher;
import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.infrastructure.config.RabbitConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;

@Component
@RequiredArgsConstructor
@Slf4j
public class RabbitPaymentEventPublisher implements PaymentEventPublisher {

    private final RabbitTemplate rabbitTemplate;

    @Override
    public void publishCreditGranted(String userId, long amount) {
        publish(RabbitConfig.ROUTING_KEY_CREDIT_GRANTED, Map.of(
                "userId", userId, "amount", amount, "timestamp", Instant.now().toString()));
    }

    @Override
    public void publishCreditConsumed(String userId, long amount, FeatureType featureType) {
        publish(RabbitConfig.ROUTING_KEY_CREDIT_CONSUMED, Map.of(
                "userId", userId, "amount", amount,
                "featureType", featureType != null ? featureType.name() : "",
                "timestamp", Instant.now().toString()));
    }

    @Override
    public void publishSubscriptionCreated(String userId, String planType) {
        publish(RabbitConfig.ROUTING_KEY_SUBSCRIPTION_CREATED, Map.of(
                "userId", userId, "planType", planType, "timestamp", Instant.now().toString()));
    }

    @Override
    public void publishSubscriptionCancelled(String userId, String planType) {
        publish(RabbitConfig.ROUTING_KEY_SUBSCRIPTION_CANCELLED, Map.of(
                "userId", userId, "planType", planType, "timestamp", Instant.now().toString()));
    }

    private void publish(String routingKey, Object payload) {
        try {
            rabbitTemplate.convertAndSend(RabbitConfig.PAYMENT_EVENTS_EXCHANGE, routingKey, payload);
        } catch (Exception e) {
            log.error("Failed to publish event routingKey={}", routingKey, e);
        }
    }
}
