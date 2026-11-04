package com.techmap.payment.presentation.credit;

import com.techmap.payment.application.common.ApiResponse;
import com.techmap.payment.application.credit.port.in.GetBalanceUseCase;
import com.techmap.payment.application.credit.port.in.GetHistoryUseCase;
import com.techmap.payment.application.subscription.service.GetCreditPackagesService;
import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.domain.credit.TransactionType;
import com.techmap.payment.presentation.credit.dto.BalanceResponseDto;
import com.techmap.payment.presentation.credit.dto.CreditWebMapper;
import com.techmap.payment.presentation.credit.dto.TransactionResponseDto;
import com.techmap.payment.presentation.credit.dto.CreditPackageDto;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1/credits")
@RequiredArgsConstructor
public class CreditController {

    private final GetBalanceUseCase getBalanceUseCase;
    private final GetHistoryUseCase getHistoryUseCase;
    private final GetCreditPackagesService getCreditPackagesService;

    @GetMapping("/packages")
    public ResponseEntity<ApiResponse<java.util.List<CreditPackageDto>>> getPackages() {
        var packages = getCreditPackagesService.getPackages().stream()
                .map(item -> new CreditPackageDto(item.code(), item.displayName(), item.amountVnd(), item.creditAmount()))
                .toList();
        return ResponseEntity.ok(ApiResponse.ok(packages));
    }

    @GetMapping("/balance")
    public ResponseEntity<ApiResponse<BalanceResponseDto>> getBalance(@AuthenticationPrincipal Jwt jwt) {
        String userId = jwt.getSubject();
        BalanceResponseDto dto = CreditWebMapper.toDto(getBalanceUseCase.getBalance(userId));
        return ResponseEntity.ok(ApiResponse.ok(dto));
    }

    @GetMapping("/history")
    public ResponseEntity<ApiResponse<Page<TransactionResponseDto>>> getHistory(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) FeatureType featureType,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @PageableDefault(size = 20) Pageable pageable) {
        String userId = jwt.getSubject();
        var filter = new GetHistoryUseCase.Filter(type, featureType, from, to);
        Page<TransactionResponseDto> page = getHistoryUseCase.getHistory(userId, filter, pageable)
                .map(CreditWebMapper::toDto);
        return ResponseEntity.ok(ApiResponse.ok(page));
    }

}
