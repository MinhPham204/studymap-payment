package com.techmap.payment.presentation.payment;

import com.techmap.payment.application.common.ApiResponse;
import com.techmap.payment.application.payment.port.out.PaymentHistoryPersistencePort;
import com.techmap.payment.domain.stripe.PaymentHistory;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentHistoryPersistencePort paymentHistoryPort;

    @GetMapping("/history")
    public ResponseEntity<ApiResponse<Page<PaymentHistory>>> getHistory(
            @AuthenticationPrincipal Jwt jwt,
            @PageableDefault(size = 20) Pageable pageable) {
        Page<PaymentHistory> history = paymentHistoryPort.findByUserId(jwt.getSubject(), pageable);
        return ResponseEntity.ok(ApiResponse.ok(history));
    }
}
