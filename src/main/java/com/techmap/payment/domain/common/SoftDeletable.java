package com.techmap.payment.domain.common;

import java.time.Instant;

public interface SoftDeletable {
    boolean isActive();
    Instant getDeletedAt();
    Instant getCreatedAt();
    Instant getUpdatedAt();
}
