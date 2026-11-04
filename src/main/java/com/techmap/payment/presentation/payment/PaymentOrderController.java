package com.techmap.payment.presentation.payment;

import com.techmap.payment.application.common.ApiResponse;
import com.techmap.payment.application.payment.service.PaymentOrderCheckoutService;
import com.techmap.payment.presentation.payment.dto.CreatePaymentOrderRequest;
import com.techmap.payment.presentation.payment.dto.PaymentOrderResponseDto;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/payment-orders")
@RequiredArgsConstructor
public class PaymentOrderController {
    private final PaymentOrderCheckoutService checkoutService;

    @PostMapping
    public ResponseEntity<ApiResponse<PaymentOrderResponseDto>> create(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CreatePaymentOrderRequest request) {
        var order = checkoutService.createCheckout(jwt.getSubject(), request.orderType(),
                request.productCode(), idempotencyKey);
        return ResponseEntity.ok(ApiResponse.ok(PaymentOrderResponseDto.from(order)));
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<ApiResponse<PaymentOrderResponseDto>> get(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String orderId) {
        return ResponseEntity.ok(ApiResponse.ok(PaymentOrderResponseDto.from(
                checkoutService.getOwnedOrder(jwt.getSubject(), orderId))));
    }

    @GetMapping("/by-order-code/{orderCode}")
    public ResponseEntity<ApiResponse<PaymentOrderResponseDto>> getByOrderCode(
            @AuthenticationPrincipal Jwt jwt, @PathVariable long orderCode) {
        return ResponseEntity.ok(ApiResponse.ok(PaymentOrderResponseDto.from(
                checkoutService.getOwnedOrderByOrderCode(jwt.getSubject(), orderCode))));
    }

    @PostMapping("/{orderId}/cancel")
    public ResponseEntity<ApiResponse<PaymentOrderResponseDto>> cancel(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String orderId) {
        return ResponseEntity.ok(ApiResponse.ok(PaymentOrderResponseDto.from(
                checkoutService.cancelOwnedOrder(jwt.getSubject(), orderId))));
    }
}
