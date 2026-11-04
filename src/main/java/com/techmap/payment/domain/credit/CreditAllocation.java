package com.techmap.payment.domain.credit;

import java.time.Instant;

public record CreditAllocation(CreditSource source, long amount, Instant expiresAt) {
}
