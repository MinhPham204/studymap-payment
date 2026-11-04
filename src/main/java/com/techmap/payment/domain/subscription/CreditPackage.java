package com.techmap.payment.domain.subscription;

public record CreditPackage(String code, String displayName, long amountVnd,
                            long creditAmount, boolean active, boolean visible) {
}
