package com.techmap.payment.infrastructure.payment.persistence;

import com.techmap.payment.application.payment.port.out.OrderCodeGeneratorPort;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class MongoOrderCodeGenerator implements OrderCodeGeneratorPort {
    private static final String COUNTER_ID = "payos_order_code";
    private final MongoTemplate mongoTemplate;

    @Override
    public long nextOrderCode() {
        OrderCodeCounterDocument counter = mongoTemplate.findAndModify(
                Query.query(Criteria.where("_id").is(COUNTER_ID)),
                new Update().inc("sequence_value", 1),
                FindAndModifyOptions.options().upsert(true).returnNew(true),
                OrderCodeCounterDocument.class);
        if (counter == null || counter.getSequenceValue() <= 0) {
            throw new IllegalStateException("Could not allocate a positive payment order code");
        }
        return counter.getSequenceValue();
    }
}
