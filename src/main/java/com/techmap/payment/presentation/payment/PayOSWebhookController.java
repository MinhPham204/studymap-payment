package com.techmap.payment.presentation.payment;

import com.techmap.payment.application.payment.service.PayOSWebhookService;
import com.techmap.payment.presentation.payment.dto.PayOSWebhookRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/webhooks")
@RequiredArgsConstructor
public class PayOSWebhookController {
    private final PayOSWebhookService webhookService;

    @PostMapping("/payos")
    public ResponseEntity<Map<String, Object>> handle(@Valid @RequestBody PayOSWebhookRequest request) {
        String result = webhookService.process(request.toGatewayPayload());
        return ResponseEntity.ok(Map.of("received", true, "result", result));
    }
}
