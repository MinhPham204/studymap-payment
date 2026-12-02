package com.techmap.payment.infrastructure.config;

import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitConfig {

    public static final String PAYMENT_EVENTS_EXCHANGE = "payment.events";
    public static final String ROUTING_KEY_CREDIT_GRANTED = "credit.granted";
    public static final String ROUTING_KEY_CREDIT_CONSUMED = "credit.consumed";
    public static final String ROUTING_KEY_CREDIT_REFUNDED = "credit.refunded";
    public static final String ROUTING_KEY_SUBSCRIPTION_CREATED = "subscription.created";
    public static final String ROUTING_KEY_SUBSCRIPTION_CANCELLED = "subscription.cancelled";
    public static final String ROUTING_KEY_SUBSCRIPTION_EXPIRED = "subscription.expired";

    @Bean
    public TopicExchange paymentEventsExchange() {
        return new TopicExchange(PAYMENT_EVENTS_EXCHANGE, true, false);
    }

    @Bean
    public Jackson2JsonMessageConverter messageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory) {
        if (connectionFactory instanceof CachingConnectionFactory caching) {
            caching.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
            caching.setPublisherReturns(true);
        }
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(messageConverter());
        template.setMandatory(true);
        return template;
    }
}
