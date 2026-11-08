package com.techmap.payment.application.admin.metrics;

import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.infrastructure.payment.persistence.PaymentOrderDocument;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminPaymentMetricsServiceTest {
    @Test
    void countsPersistentPendingAndReviewCasesAndMarksMissingJobLedgerUnavailable() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(mongo.count(any(Query.class), eq(PaymentOrderDocument.class))).thenReturn(7L, 2L);
        var metrics = new AdminPaymentMetricsService(mongo).get();
        assertThat(metrics.pendingOrders()).isEqualTo(7);
        assertThat(metrics.reviewRequiredOrders()).isEqualTo(2);
        assertThat(metrics.asOf()).isNotNull();
        assertThat(metrics.backgroundJobsStatus()).isEqualTo("UNAVAILABLE");
        assertThat(com.techmap.payment.presentation.admin.metrics.AdminPaymentMetricsController.class
                .getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class).value())
                .contains("ADMIN");
    }
}
