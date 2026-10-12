package com.techmap.payment.presentation.payment;

import com.stripe.model.Event;
import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.payment.port.out.PaymentGatewayPort;
import com.techmap.payment.application.payment.service.StripeWebhookDispatchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/webhooks")
@RequiredArgsConstructor
@Slf4j
public class WebhookController {

    private final PaymentGatewayPort paymentGatewayPort;
    private final StripeWebhookDispatchService dispatchService;

    @PostMapping("/stripe")
    public ResponseEntity<?> handleStripeWebhook(
            @RequestBody byte[] payload,
            @RequestHeader("Stripe-Signature") String sigHeader) {
        try {
            Event event = paymentGatewayPort.verifyWebhook(payload, sigHeader);
            dispatchService.dispatch(event);
            return ResponseEntity.ok(Map.of("received", true));
        } catch (AppException ex) {
            if (ex.getErrorCode() == ErrorCode.STRIPE_SIGNATURE_INVALID) {
                return ResponseEntity.badRequest().body(Map.of("error", "Invalid signature"));
            }
            throw ex;
        }
    }
}
