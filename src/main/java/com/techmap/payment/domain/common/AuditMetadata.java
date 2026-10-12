package com.techmap.payment.domain.common;

import java.time.Instant;

public record AuditMetadata(
        Instant createdAt,
        Instant updatedAt,
        boolean active,
        Instant deletedAt
) {
    public static AuditMetadata newRecord() {
        Instant now = Instant.now();
        return new AuditMetadata(now, now, true, null);
    }
}
