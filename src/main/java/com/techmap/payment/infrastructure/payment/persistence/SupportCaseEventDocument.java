package com.techmap.payment.infrastructure.payment.persistence;

import com.techmap.payment.domain.payment.SupportCaseOutcome;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SupportCaseEventDocument {
    @Field("request_id") private String requestId;
    @Field("action") private String action;
    @Field("actor") private String actor;
    @Field("note") private String note;
    @Field("outcome") private SupportCaseOutcome outcome;
    @Field("occurred_at") private Instant occurredAt;
}
