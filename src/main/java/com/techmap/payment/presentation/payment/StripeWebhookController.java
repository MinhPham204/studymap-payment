package com.techmap.payment.presentation.payment;

import com.techmap.payment.application.payment.service.StripeWebhookService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Webhook Stripe: nhan body goc (de kiem tra chu ky); endpoint cong khai, xac thuc bang chu ky. */
@RestController
@RequestMapping("/webhooks")
@RequiredArgsConstructor
public class StripeWebhookController {
    private final StripeWebhookService webhookService;

    @PostMapping("/stripe")
    public ResponseEntity<Map<String, Object>> handle(
            @RequestBody String payload,
            @RequestHeader(value = "Stripe-Signature", required = false) String signature) {
        String result = webhookService.process(payload, signature);
        return ResponseEntity.ok(Map.of("received", true, "result", result));
    }
}
