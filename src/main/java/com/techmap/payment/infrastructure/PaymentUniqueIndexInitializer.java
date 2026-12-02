package com.techmap.payment.infrastructure;

import com.techmap.payment.infrastructure.credit.persistence.CreditAccountDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.PartialIndexFilter;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.stereotype.Component;

/**
 * Cau hinh hien tai khong bat auto-index-creation, nen {@code @Indexed(unique = true)} khong tao index that.
 * Khi hai request dong thoi cung tao mot ban ghi "moi user chi co mot" (ky FREE, tai khoan credit, subscription),
 * DB nhan hai ban ghi va moi truy van Optional sau do nem IncorrectResultSizeDataAccessException
 * (vi du webhook thanh toan tra 500). Initializer nay tao cac unique index can thiet. Moi index doc lap: neu DB da
 * co du lieu trung thi chi log loi, khong chan khoi dong va khong xoa du lieu.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentUniqueIndexInitializer implements ApplicationRunner {
    static final String ENTITLEMENT_PERIOD_INDEX = "uq_entitlement_period_id";
    static final String CREDIT_ACCOUNT_INDEX = "uq_credit_account_active_user";
    static final String SUBSCRIPTION_INDEX = "uq_subscription_active_user";

    static final String CREDIT_REFERENCE_INDEX = "uq_credit_tx_debit_refund_reference";
    static final String CREDIT_REFUND_OF_INDEX = "uq_credit_tx_refund_of";

    private final MongoTemplate mongoTemplate;

    @Override
    public void run(ApplicationArguments args) {
        ensure(EntitlementPeriodDocument.class, new Index().on("period_id", Sort.Direction.ASC)
                .unique().named(ENTITLEMENT_PERIOD_INDEX), "tbl_entitlement_periods.period_id");
        ensure(CreditAccountDocument.class, new Index().on("user_id", Sort.Direction.ASC).unique()
                .named(CREDIT_ACCOUNT_INDEX).partial(PartialIndexFilter.of(Criteria.where("is_active").is(true))),
                "tbl_credit_accounts.user_id (is_active=true)");
        ensure(SubscriptionDocument.class, new Index().on("user_id", Sort.Direction.ASC).unique()
                .named(SUBSCRIPTION_INDEX).partial(PartialIndexFilter.of(Criteria.where("is_active").is(true))),
                "tbl_subscriptions.user_id (is_active=true)");
        // Debit and refund idempotency. Limited to USAGE and REFUND rows: older grant-expiry rows can repeat a reference.
        ensure(CreditTransactionDocument.class, new Index().on("reference_id", Sort.Direction.ASC).unique()
                .named(CREDIT_REFERENCE_INDEX).partial(PartialIndexFilter.of(Criteria.where("is_active").is(true)
                        .and("type").in("USAGE", "REFUND"))),
                "tbl_credit_transactions.reference_id (USAGE, REFUND)");
        // One refund per debit. Sparse: only REFUND rows carry the field.
        ensure(CreditTransactionDocument.class, new Index().on("refund_of_transaction_id", Sort.Direction.ASC)
                .unique().sparse().named(CREDIT_REFUND_OF_INDEX),
                "tbl_credit_transactions.refund_of_transaction_id");
    }

    private void ensure(Class<?> type, Index index, String target) {
        try {
            mongoTemplate.indexOps(type).ensureIndex(index);
        } catch (RuntimeException failure) {
            log.error("Cannot create unique index on {}; remove duplicate documents manually, then restart. Cause: {}",
                    target, failure.getMessage());
        }
    }
}
