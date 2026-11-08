package com.techmap.payment.application.admin.support;

import com.techmap.payment.infrastructure.payment.persistence.PaymentSupportCaseDocument;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AdminPaymentSupportCaseCollectionInitializer implements ApplicationRunner {
    private final MongoTemplate mongoTemplate;

    @Override
    public void run(ApplicationArguments args) {
        if (!mongoTemplate.collectionExists(PaymentSupportCaseDocument.class)) {
            mongoTemplate.createCollection(PaymentSupportCaseDocument.class);
        }
        mongoTemplate.indexOps(PaymentSupportCaseDocument.class).ensureIndex(
                new Index().on("order_code", Sort.Direction.ASC).unique().named("uq_support_case_order_code"));
    }
}
