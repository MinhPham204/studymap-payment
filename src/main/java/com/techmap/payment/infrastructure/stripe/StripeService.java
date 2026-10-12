package com.techmap.payment.infrastructure.stripe;

import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.Customer;
import com.stripe.model.Event;
import com.stripe.model.checkout.Session;
import com.stripe.net.Webhook;
import com.stripe.param.CustomerCreateParams;
import com.stripe.param.checkout.SessionCreateParams;
import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

@Service
@Slf4j
public class StripeService implements PaymentGatewayPort {

    @Value("${stripe.webhook-secret:}")
    private String webhookSecret;

    @Override
    public String createCustomer(String userId, String email) {
        try {
            CustomerCreateParams params = CustomerCreateParams.builder()
                    .setEmail(email)
                    .putMetadata("userId", userId)
                    .build();
            Customer customer = Customer.create(params);
            return customer.getId();
        } catch (StripeException e) {
            log.error("Failed to create Stripe customer for userId={}", userId, e);
            throw new AppException(ErrorCode.STRIPE_API_ERROR);
        }
    }

    @Override
    public String createCreditCheckoutSession(String stripeCustomerId, String priceId,
                                               String userId, String successUrl, String cancelUrl) {
        try {
            SessionCreateParams params = SessionCreateParams.builder()
                    .setMode(SessionCreateParams.Mode.PAYMENT)
                    .setCustomer(stripeCustomerId)
                    .setClientReferenceId(userId)
                    .setSuccessUrl(successUrl)
                    .setCancelUrl(cancelUrl)
                    .addLineItem(SessionCreateParams.LineItem.builder()
                            .setPrice(priceId)
                            .setQuantity(1L)
                            .build())
                    .build();
            Session session = Session.create(params);
            return session.getUrl();
        } catch (StripeException e) {
            log.error("Failed to create credit checkout session for userId={}", userId, e);
            throw new AppException(ErrorCode.STRIPE_API_ERROR);
        }
    }

    @Override
    public String createSubscriptionCheckoutSession(String stripeCustomerId, String priceId,
                                                     String userId, String successUrl, String cancelUrl) {
        try {
            SessionCreateParams params = SessionCreateParams.builder()
                    .setMode(SessionCreateParams.Mode.SUBSCRIPTION)
                    .setCustomer(stripeCustomerId)
                    .setClientReferenceId(userId)
                    .setSuccessUrl(successUrl)
                    .setCancelUrl(cancelUrl)
                    .addLineItem(SessionCreateParams.LineItem.builder()
                            .setPrice(priceId)
                            .setQuantity(1L)
                            .build())
                    .build();
            Session session = Session.create(params);
            return session.getUrl();
        } catch (StripeException e) {
            log.error("Failed to create subscription checkout session for userId={}", userId, e);
            throw new AppException(ErrorCode.STRIPE_API_ERROR);
        }
    }

    @Override
    public void cancelSubscription(String stripeSubscriptionId) {
        throw new AppException(ErrorCode.FEATURE_PENDING);
    }

    @Override
    public void changeSubscription(String stripeSubscriptionId, String newPriceId) {
        throw new AppException(ErrorCode.FEATURE_PENDING);
    }

    @Override
    public Event verifyWebhook(byte[] payload, String sigHeader) {
        try {
            String payloadStr = new String(payload, StandardCharsets.UTF_8);
            return Webhook.constructEvent(payloadStr, sigHeader, webhookSecret);
        } catch (SignatureVerificationException e) {
            throw new AppException(ErrorCode.STRIPE_SIGNATURE_INVALID);
        }
    }
}
