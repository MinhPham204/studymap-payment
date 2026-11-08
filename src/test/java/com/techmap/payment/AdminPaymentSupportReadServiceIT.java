package com.techmap.payment;

import com.techmap.payment.application.admin.support.AdminPaymentSupportReadService;
import com.techmap.payment.application.admin.support.AdminPaymentSupportCaseService;
import com.techmap.payment.application.admin.audit.AdminPaymentAuditOutboxWriter;
import com.techmap.payment.application.common.AppException;
import com.techmap.payment.domain.credit.CreditSource;
import com.techmap.payment.domain.credit.FeatureType;
import com.techmap.payment.domain.credit.TransactionType;
import com.techmap.payment.domain.payment.PaymentOrderSnapshot;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.payment.PaymentOrderType;
import com.techmap.payment.domain.payment.SupportCaseOutcome;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.config.MongoConfig;
import com.techmap.payment.infrastructure.credit.persistence.CreditAccountDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditAccountRepository;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentOrderDocument;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentRecordDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.presentation.admin.support.dto.AdminSupportCaseDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.data.mongo.DataMongoTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataMongoTest
@ActiveProfiles("test")
@Import({AdminPaymentSupportReadService.class, AdminPaymentSupportCaseService.class,
        AdminPaymentAuditOutboxWriter.class, MongoConfig.class})
@EnableConfigurationProperties
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestPropertySource(properties =
        "spring.data.mongodb.uri=${TEST_MONGO_URI:mongodb://localhost:27017/payment_support_test?replicaSet=rs0&directConnection=true}")
class AdminPaymentSupportReadServiceIT {
    private static final Instant NOW = Instant.parse("2026-11-07T00:00:00Z");

    @Autowired AdminPaymentSupportReadService service;
    @Autowired AdminPaymentSupportCaseService caseService;
    @Autowired MongoTemplate mongoTemplate;
    @Autowired CreditAccountRepository accountRepository;

    @BeforeEach
    void cleanSupportTestCollections() {
        mongoTemplate.dropCollection("tbl_payment_orders");
        mongoTemplate.dropCollection("tbl_payments");
        mongoTemplate.dropCollection("tbl_subscriptions");
        mongoTemplate.dropCollection("tbl_credit_accounts");
        mongoTemplate.dropCollection("tbl_credit_transactions");
        mongoTemplate.dropCollection("tbl_payment_support_cases");
        mongoTemplate.createCollection("tbl_payment_support_cases");
        mongoTemplate.dropCollection("tbl_payment_outbox");
    }

    @Test
    void filtersOrdersServerSideAndReturnsFilteredTotalAndReviewReason() {
        mongoTemplate.insert(order("order-review", 81001, "user-1", PaymentOrderStatus.REVIEW_REQUIRED,
                "PAYOS_AMOUNT_MISMATCH"));
        mongoTemplate.insert(order("order-pending", 81002, "user-1", PaymentOrderStatus.PENDING, null));
        mongoTemplate.insert(order("order-other-user", 81003, "user-2", PaymentOrderStatus.REVIEW_REQUIRED,
                "OTHER_USER_REASON"));

        var result = service.findOrders("user-1", null, PaymentOrderStatus.REVIEW_REQUIRED, 0, 1);

        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().getFirst().orderCode()).isEqualTo(81001);
        assertThat(result.getContent().getFirst().reviewReason()).isEqualTo("PAYOS_AMOUNT_MISMATCH");
        assertThat(result.getContent().getFirst()).hasNoNullFieldsOrPropertiesExcept(
                "paymentId", "paymentStatus", "paidAt", "fulfilledAt", "updatedAt");
    }

    @Test
    void paymentAndLedgerRowsIncludeSafeLinksWithoutProviderSecrets() {
        PaymentOrderDocument order = mongoTemplate.insert(order("order-1", 82001, "user-1",
                PaymentOrderStatus.REVIEW_REQUIRED, "CONFLICTING_PAYMENT"));
        mongoTemplate.insert(PaymentRecordDocument.builder().id("payment-1").orderId(order.getId())
                .providerTransactionId("provider-secret-id").orderCode(82001L).userId("user-1")
                .provider("PAYOS").amountVnd(99000).currency("VND").status("PAID")
                .paymentLinkId("private-payment-link").paidAt(NOW).createdAt(NOW).build());
        accountRepository.save(CreditAccountDocument.builder().id("account-1").userId("user-1")
                .active(true).balance(500).build());
        mongoTemplate.insert(CreditTransactionDocument.builder().id("ledger-1").accountId("account-1")
                .type(TransactionType.PURCHASE).amount(500).featureType(null).source(CreditSource.PRO)
                .expiresAt(NOW.plusSeconds(86400)).referenceId("payment-order:82001")
                .description("Credit grant from payment order 82001").active(true).createdAt(NOW).build());

        var paymentPage = service.findPayments("user-1", 82001L, "PAID", 0, 10);
        var ledgerPage = service.findCreditLedger("user-1", 82001L, TransactionType.PURCHASE, 0, 10);

        assertThat(paymentPage.getTotalElements()).isEqualTo(1);
        assertThat(paymentPage.getContent().getFirst().orderId()).isEqualTo(order.getId());
        assertThat(paymentPage.getContent().getFirst().relatedOrderStatus()).isEqualTo("REVIEW_REQUIRED");
        assertThat(paymentPage.getContent().getFirst().reviewReason()).isEqualTo("CONFLICTING_PAYMENT");
        assertThat(paymentPage.getContent().getFirst().toString()).doesNotContain("provider-secret-id", "private-payment-link");
        assertThat(ledgerPage.getTotalElements()).isEqualTo(1);
        assertThat(ledgerPage.getContent().getFirst().relatedOrderCode()).isEqualTo(82001L);
        assertThat(ledgerPage.getContent().getFirst().relatedOrderStatus()).isEqualTo("REVIEW_REQUIRED");
        assertThat(ledgerPage.getContent().getFirst().toString()).doesNotContain("account-1", "payment-order:82001");
    }

    @Test
    void subscriptionProjectionExcludesProviderIdentifiersAndHonorsStatusFilter() {
        mongoTemplate.insert(SubscriptionDocument.builder().id("sub-1").userId("user-1")
                .providerCustomerId("customer-secret").providerSubscriptionId("subscription-secret")
                .planType(PlanType.PRO).status(SubscriptionStatus.PAST_DUE).currentPeriodStart(NOW)
                .currentPeriodEnd(NOW.plusSeconds(86400)).active(true).createdAt(NOW).updatedAt(NOW).build());
        mongoTemplate.insert(SubscriptionDocument.builder().id("sub-2").userId("user-2")
                .planType(PlanType.PRO).status(SubscriptionStatus.ACTIVE).active(true).createdAt(NOW).build());

        var result = service.findSubscriptions("user-1", SubscriptionStatus.PAST_DUE, 0, 10);

        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(result.getContent().getFirst().status()).isEqualTo(SubscriptionStatus.PAST_DUE);
        assertThat(result.getContent().getFirst().toString()).doesNotContain("customer-secret", "subscription-secret");
    }

    @Test
    void caseClaimIsExclusiveAndIdempotentAndRecordsNotesAndOutcomeWithoutFinancialMutation() throws Exception {
        PaymentOrderDocument order = mongoTemplate.insert(order("case-order", 83001, "user-1",
                PaymentOrderStatus.REVIEW_REQUIRED, "PAYOS_RECONCILIATION"));
        String originalStatus = order.getStatus().name();

        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            var first = pool.submit(() -> claimAfterGate(start, "admin-1", "claim-request-1"));
            var second = pool.submit(() -> claimAfterGate(start, "admin-2", "claim-request-2"));
            start.countDown();
            List<String> results = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
            assertThat(results.stream().filter(value -> value.startsWith("CLAIMED:")).count()).isEqualTo(1);
            assertThat(results.stream().filter("CONFLICT"::equals).count()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        String owner = caseService.find(83001).assignedTo();
        String ownerRequestId = "admin-1".equals(owner) ? "claim-request-1" : "claim-request-2";
        var claimed = caseService.claim(83001, owner, ownerRequestId);
        assertThat(claimed.assignedTo()).isEqualTo(owner);
        var replayed = caseService.claim(83001, owner, ownerRequestId);
        assertThat(replayed.events()).hasSize(1);
        assertThat(replayed.assignedTo()).isEqualTo(owner);
        String otherAdmin = "admin-1".equals(owner) ? "admin-2" : "admin-1";
        assertThatThrownBy(() -> caseService.claim(83001, otherAdmin, "claim-request-3"))
                .isInstanceOf(AppException.class);

        var noted = caseService.addNote(83001, owner, "note-request-1", "Đã đối chiếu mã giao dịch với khách hàng.");
        var noteReplay = caseService.addNote(83001, owner, "note-request-1", "Đã đối chiếu mã giao dịch với khách hàng.");
        assertThat(noteReplay.events()).hasSize(noted.events().size());
        assertThatThrownBy(() -> caseService.addNote(83001, owner, "note-request-1", "Nội dung khác"))
                .isInstanceOf(AppException.class);
        var outcome = caseService.setOutcome(83001, owner, "outcome-request-1",
                SupportCaseOutcome.ESCALATED_FOR_FINANCIAL_REVIEW);

        PaymentOrderDocument after = mongoTemplate.findById("case-order", PaymentOrderDocument.class);
        assertThat(outcome.assignedTo()).isEqualTo(owner);
        assertThat(outcome.events()).extracting(AdminSupportCaseDto.Event::actor)
                .containsOnly(owner);
        assertThat(after.getStatus().name()).isEqualTo(originalStatus);
        assertThat(mongoTemplate.count(new org.springframework.data.mongodb.core.query.Query(),
                PaymentRecordDocument.class)).isZero();
        assertThat(mongoTemplate.count(new org.springframework.data.mongodb.core.query.Query(),
                CreditTransactionDocument.class)).isZero();
        var auditEvents = mongoTemplate.findAll(PaymentOutboxDocument.class).stream()
                .filter(event -> "admin.audit".equals(event.getEventType())).toList();
        assertThat(auditEvents.stream().filter(event -> "SUCCESS".equals(event.getPayload().get("outcome"))).count()).isEqualTo(3);
        assertThat(auditEvents.stream().filter(event -> "REJECTED".equals(event.getPayload().get("outcome"))).count()).isGreaterThanOrEqualTo(1);
        assertThat(auditEvents.toString()).doesNotContain("Đã đối chiếu mã giao dịch");
    }

    private String claimAfterGate(CountDownLatch start, String actor, String requestId) throws InterruptedException {
        start.await(5, TimeUnit.SECONDS);
        try {
            caseService.claim(83001, actor, requestId);
            return "CLAIMED:" + actor;
        } catch (AppException conflict) {
            return "CONFLICT";
        }
    }

    private PaymentOrderDocument order(String id, long orderCode, String userId,
                                       PaymentOrderStatus status, String reviewReason) {
        return PaymentOrderDocument.builder().id(id).orderCode(orderCode).userId(userId)
                .orderType(PaymentOrderType.PRO_PERIOD)
                .productSnapshot(new PaymentOrderSnapshot("PRO", "Pro", 99000, "VND", PlanType.PRO,
                        500, PeriodUnit.MONTH, 1, 20))
                .status(status).provider("PAYOS").reviewReason(reviewReason)
                .createdAt(NOW).updatedAt(NOW).build();
    }
}
