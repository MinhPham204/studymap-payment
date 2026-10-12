package com.techmap.payment.application.payment.service;

import com.stripe.model.Event;
import com.techmap.payment.application.payment.port.out.ProcessedEventPersistencePort;
import com.techmap.payment.domain.stripe.ProcessedStripeEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
@RequiredArgsConstructor
@Slf4j
public class StripeWebhookDispatchService {

    private final ProcessedEventPersistencePort processedEventPort;

    public void dispatch(Event event) {
        String eventId = event.getId();
        String eventType = event.getType();

        if (processedEventPort.existsByEventId(eventId)) {
            log.info("Skipping already processed Stripe event id={} type={}", eventId, eventType);
            return;
        }

        switch (eventType) {
            case "checkout.session.completed" -> handleCheckoutSessionCompleted(event);
            case "payment_intent.succeeded" -> handlePaymentIntentSucceeded(event);
            case "customer.subscription.created" -> handleSubscriptionCreated(event);
            case "customer.subscription.updated" -> handleSubscriptionUpdated(event);
            case "customer.subscription.deleted" -> handleSubscriptionDeleted(event);
            case "invoice.payment_succeeded" -> handleInvoicePaymentSucceeded(event);
            case "invoice.payment_failed" -> handleInvoicePaymentFailed(event);
            default -> log.info("Unhandled Stripe event type={} id={}", eventType, eventId);
        }

        processedEventPort.save(new ProcessedStripeEvent(null, eventId, eventType, Instant.now()));
    }

    private void handleCheckoutSessionCompleted(Event event) {
        log.warn("NOT_IMPLEMENTED handler invoked: checkout.session.completed eventId={}", event.getId());
    }

    private void handlePaymentIntentSucceeded(Event event) {
        log.warn("NOT_IMPLEMENTED handler invoked: payment_intent.succeeded eventId={}", event.getId());
    }

    private void handleSubscriptionCreated(Event event) {
        log.warn("NOT_IMPLEMENTED handler invoked: customer.subscription.created eventId={}", event.getId());
    }

    private void handleSubscriptionUpdated(Event event) {
        log.warn("NOT_IMPLEMENTED handler invoked: customer.subscription.updated eventId={}", event.getId());
    }

    private void handleSubscriptionDeleted(Event event) {
        log.warn("NOT_IMPLEMENTED handler invoked: customer.subscription.deleted eventId={}", event.getId());
    }

    private void handleInvoicePaymentSucceeded(Event event) {
        log.warn("NOT_IMPLEMENTED handler invoked: invoice.payment_succeeded eventId={}", event.getId());
    }

    private void handleInvoicePaymentFailed(Event event) {
        log.warn("NOT_IMPLEMENTED handler invoked: invoice.payment_failed eventId={}", event.getId());
    }
}
