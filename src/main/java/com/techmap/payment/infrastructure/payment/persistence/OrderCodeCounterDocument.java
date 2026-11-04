package com.techmap.payment.infrastructure.payment.persistence;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

@Document(collection = "tbl_payment_order_counters")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class OrderCodeCounterDocument {
    @Id
    private String id;

    @Field("sequence_value")
    private long sequenceValue;
}
