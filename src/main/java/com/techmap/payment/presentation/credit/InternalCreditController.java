package com.techmap.payment.presentation.credit;

import com.techmap.payment.application.common.ApiResponse;
import com.techmap.payment.application.credit.port.in.ConsumeCreditsUseCase;
import com.techmap.payment.presentation.credit.dto.ConsumeCreditsRequest;
import com.techmap.payment.presentation.credit.dto.ConsumeResponseDto;
import com.techmap.payment.presentation.credit.dto.CreditWebMapper;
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

    @PostMapping("/consume")
    public ResponseEntity<ApiResponse<ConsumeResponseDto>> consume(@Valid @RequestBody ConsumeCreditsRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(CreditWebMapper.toDto(
                consumeCreditsUseCase.consume(CreditWebMapper.toCommand(request)))));
    }
}
