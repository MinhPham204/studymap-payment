package com.techmap.payment.application.payment.port.out;

import com.stripe.model.Event;

public interface PaymentGatewayPort {
    String createCustomer(String userId, String email);
    String createCreditCheckoutSession(String stripeCustomerId, String priceId, String userId, String successUrl, String cancelUrl);
    String createSubscriptionCheckoutSession(String stripeCustomerId, String priceId, String userId, String successUrl, String cancelUrl);
    void cancelSubscription(String stripeSubscriptionId);
    void changeSubscription(String stripeSubscriptionId, String newPriceId);
    Event verifyWebhook(byte[] payload, String sigHeader);
}
