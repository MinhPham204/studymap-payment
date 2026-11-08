package com.techmap.payment.infrastructure.subscription.persistence;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "tbl_plan_upgrade_value_ledger")
public class PlanUpgradeValueLedgerDocument {
    @Id private String id;
    @Indexed(unique = true) private String orderId;
    private String userId;
    private String fromPeriodId;
    private String toPeriodId;
    private long carriedValueVnd;
    private long cashPaidVnd;
    private long destinationValueVnd;
    private Instant createdAt;
}
