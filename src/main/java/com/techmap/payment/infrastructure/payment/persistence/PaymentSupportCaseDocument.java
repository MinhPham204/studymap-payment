package com.techmap.payment.infrastructure.payment.persistence;

import com.techmap.payment.domain.payment.SupportCaseOutcome;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Document(collection = "tbl_payment_support_cases")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentSupportCaseDocument {
    @Id
    private String id;

    @Field("order_code")
    private Long orderCode;

    @Field("assigned_to")
    private String assignedTo;

    @Field("outcome")
    private SupportCaseOutcome outcome;

    @Builder.Default
    @Field("events")
    private List<SupportCaseEventDocument> events = new ArrayList<>();

    @Field("created_at")
    private Instant createdAt;

    @Field("updated_at")
    private Instant updatedAt;

    @Version
    @Field("version")
    private Long version;
}

