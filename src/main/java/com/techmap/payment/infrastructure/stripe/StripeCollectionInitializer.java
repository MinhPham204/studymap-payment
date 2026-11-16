package com.techmap.payment.infrastructure.stripe;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.stereotype.Component;

/** Tao collection va unique index cho kenh Stripe; khong xoa hay doi du lieu co san. */
@Component
@RequiredArgsConstructor
public class StripeCollectionInitializer implements ApplicationRunner {
    static final String WEBHOOK_EVENT_INDEX = "uq_stripe_webhook_event_id";
    static final String CATALOG_REF_INDEX = "uq_stripe_catalog_ref_key";
    static final String CUSTOMER_REF_INDEX = "uq_stripe_customer_user_id";

    private final MongoTemplate mongoTemplate;

    @Override
    public void run(ApplicationArguments args) {
        ensure(StripeWebhookEventDocument.class, "event_id", WEBHOOK_EVENT_INDEX);
        ensure(StripeCatalogRefDocument.class, "ref_key", CATALOG_REF_INDEX);
        ensure(StripeCustomerRefDocument.class, "user_id", CUSTOMER_REF_INDEX);
    }

    private void ensure(Class<?> type, String field, String indexName) {
        if (!mongoTemplate.collectionExists(type)) {
            mongoTemplate.createCollection(type);
        }
        mongoTemplate.indexOps(type).ensureIndex(
                new Index().on(field, Sort.Direction.ASC).unique().named(indexName));
    }
}
