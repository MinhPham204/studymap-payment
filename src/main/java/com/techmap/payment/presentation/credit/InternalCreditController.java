package com.techmap.payment.presentation.credit;

import com.techmap.payment.application.common.ApiResponse;
import com.techmap.payment.application.credit.port.in.ConsumeCreditsUseCase;
import com.techmap.payment.application.credit.port.in.RefundCreditsUseCase;
import com.techmap.payment.presentation.credit.dto.ConsumeCreditsRequest;
import com.techmap.payment.presentation.credit.dto.ConsumeResponseDto;
import com.techmap.payment.presentation.credit.dto.CreditWebMapper;
import com.techmap.payment.presentation.credit.dto.RefundCreditsRequest;
import com.techmap.payment.presentation.credit.dto.RefundResponseDto;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/internal/credits")
@RequiredArgsConstructor
public class InternalCreditController {
    private final ConsumeCreditsUseCase consumeCreditsUseCase;
    private final RefundCreditsUseCase refundCreditsUseCase;

    @PostMapping("/consume")
    public ResponseEntity<ApiResponse<ConsumeResponseDto>> consume(@Valid @RequestBody ConsumeCreditsRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(CreditWebMapper.toDto(
                consumeCreditsUseCase.consume(CreditWebMapper.toCommand(request)))));
    }

    @PostMapping("/refund")
    public ResponseEntity<ApiResponse<RefundResponseDto>> refund(@Valid @RequestBody RefundCreditsRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(CreditWebMapper.toDto(
                refundCreditsUseCase.refund(CreditWebMapper.toCommand(request)))));
    }
}
