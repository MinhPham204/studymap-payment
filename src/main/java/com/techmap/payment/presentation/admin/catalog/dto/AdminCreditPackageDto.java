package com.techmap.payment.presentation.admin.catalog.dto;

import com.techmap.payment.domain.subscription.CreditPackage;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

public record AdminCreditPackageDto(
        @NotBlank String code,
        @NotBlank String displayName,
        @Positive long amountVnd,
        @Positive long creditAmount,
        boolean active,
        boolean visible) {
    public static AdminCreditPackageDto from(CreditPackage creditPackage) {
        return new AdminCreditPackageDto(creditPackage.code(), creditPackage.displayName(),
                creditPackage.amountVnd(), creditPackage.creditAmount(), creditPackage.active(),
                creditPackage.visible());
    }

    public CreditPackage toDomain() {
        return new CreditPackage(code, displayName, amountVnd, creditAmount, active, visible);
    }
}
