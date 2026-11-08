package com.techmap.payment.infrastructure.subscription.persistence;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "tbl_entitlement_usage_reservations")
@CompoundIndex(name = "entitlement_usage_op_unique", def = "{'periodId': 1, 'resource': 1, 'operationId': 1}", unique = true)
public class EntitlementUsageReservationDocument {
    @Id private String id;
    private String userId;
    private String periodId;
    private String resource;
    private String operationId;
    private long amount;
    private String status;
    private Instant createdAt;
    private Instant updatedAt;
}
