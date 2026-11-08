package com.techmap.payment;

import com.techmap.payment.domain.subscription.CreditPackage;
import com.techmap.payment.domain.subscription.PeriodUnit;
import com.techmap.payment.domain.subscription.Plan;
import com.techmap.payment.domain.subscription.PlanType;
import com.techmap.payment.application.admin.audit.AdminPaymentAuditOutboxWriter;
import com.techmap.payment.infrastructure.messaging.PaymentOutboxDocument;
import com.techmap.payment.infrastructure.subscription.persistence.PlanCatalogStateDocument;
import com.techmap.payment.infrastructure.subscription.persistence.PlanCatalogVersionDocument;
import com.techmap.payment.infrastructure.subscription.persistence.PlanCatalogVersionStore;
import com.techmap.payment.infrastructure.subscription.persistence.PlanCatalogVersionPublisher;
import com.techmap.payment.infrastructure.subscription.persistence.PlanCatalogStateRepository;
import com.techmap.payment.infrastructure.subscription.persistence.PlanCatalogVersionRepository;
import com.techmap.payment.infrastructure.subscription.PlanCatalogProperties;
import com.techmap.payment.infrastructure.config.MongoConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.data.mongo.DataMongoTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataMongoTest
@ActiveProfiles("test")
@Import({PlanCatalogVersionStore.class, PlanCatalogVersionPublisher.class, AdminPaymentAuditOutboxWriter.class, MongoConfig.class})
@EnableConfigurationProperties(PlanCatalogProperties.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@org.springframework.test.context.TestPropertySource(properties =
        "spring.data.mongodb.uri=${TEST_MONGO_URI:mongodb://localhost:27017/payment_catalog_test?replicaSet=rs0&directConnection=true}")
class PlanCatalogVersionPersistenceIT {
    @Autowired PlanCatalogVersionStore store;
    @Autowired org.springframework.data.mongodb.core.MongoTemplate mongoTemplate;
    @Autowired PlanCatalogStateRepository stateRepository;
    @Autowired PlanCatalogVersionRepository versionRepository;
    @Autowired PlanCatalogProperties properties;
    @Autowired PlanCatalogVersionPublisher publisher;

    @BeforeEach
    void cleanCatalogCollections() {
        mongoTemplate.dropCollection("payment_catalog_state");
        mongoTemplate.dropCollection("payment_catalog_versions");
        mongoTemplate.dropCollection("tbl_payment_outbox");
    }

    @Test
    void publishedVersionSurvivesStoreRecreationAndStalePublishRollsBack() {
        var published = store.publish(0, "admin-one", plans(99000), packages());
        var recreatedStore = new PlanCatalogVersionStore(stateRepository, versionRepository, properties, publisher);

        assertThat(recreatedStore.currentOrConfigured().sequence()).isEqualTo(1);
        assertThat(recreatedStore.currentOrConfigured().plans()).contains(plans(99000).get(1));
        assertThatThrownBy(() -> store.publish(0, "admin-two", plans(120000), packages()))
                .isInstanceOf(PlanCatalogVersionStore.CatalogVersionConflictException.class);
        var current = store.currentOrConfigured();
        assertThat(current.sequence()).isEqualTo(published.sequence());
        assertThat(current.publishedBy()).isEqualTo(published.publishedBy());
        assertThat(current.plans()).isEqualTo(published.plans());
        assertThat(current.creditPackages()).isEqualTo(published.creditPackages());
        var historyEntry = recreatedStore.history().getFirst();
        assertThat(historyEntry.before().sequence()).isZero();
        assertThat(historyEntry.before().publishedBy()).isEqualTo("configuration");
        assertThat(historyEntry.after().sequence()).isEqualTo(1);
        assertThat(mongoTemplate.findAll(PlanCatalogVersionDocument.class, "payment_catalog_versions")).hasSize(1);
        assertThat(mongoTemplate.findById(PlanCatalogStateDocument.ACTIVE_ID,
                PlanCatalogStateDocument.class).getSequence()).isEqualTo(1);
        var auditEvents = mongoTemplate.findAll(PaymentOutboxDocument.class).stream()
                .filter(event -> "admin.audit".equals(event.getEventType())).toList();
        assertThat(auditEvents).isNotEmpty();
        assertThat(auditEvents.toString()).contains("CATALOG_PUBLISH").doesNotContain("secret", "rawPayload");
    }

    @Test
    void simultaneousPublishRequestsOnlyCommitOneVersion() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> publishAfter(start, 99000));
            var second = executor.submit(() -> publishAfter(start, 120000));
            start.countDown();
            int successes = (first.get(10, TimeUnit.SECONDS) ? 1 : 0) + (second.get(10, TimeUnit.SECONDS) ? 1 : 0);
            assertThat(successes).isEqualTo(1);
            assertThat(mongoTemplate.findAll(PlanCatalogVersionDocument.class, "payment_catalog_versions")).hasSize(1);
            assertThat(mongoTemplate.findById(PlanCatalogStateDocument.ACTIVE_ID,
                    PlanCatalogStateDocument.class).getSequence()).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    private boolean publishAfter(CountDownLatch start, long amount) throws Exception {
        assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
        try {
            store.publish(0, "admin-test", plans(amount), packages());
            return true;
        } catch (PlanCatalogVersionStore.CatalogVersionConflictException | OptimisticLockingFailureException conflict) {
            return false;
        }
    }

    private static List<Plan> plans(long proAmount) {
        return List.of(new Plan("FREE", "Free", PlanType.FREE, 0, PeriodUnit.MONTH, 1, 50, 1, 5, true, true),
                new Plan("PRO", "Pro", PlanType.PRO, proAmount, PeriodUnit.MONTH, 1, 500, 20, 50, true, true));
    }

    private static List<CreditPackage> packages() {
        return List.of(new CreditPackage("CREDIT_100", "100 credits", 10000, 100, true, true));
    }

}
