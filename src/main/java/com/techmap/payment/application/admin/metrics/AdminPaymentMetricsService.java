package com.techmap.payment.application.admin.metrics;

import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.infrastructure.payment.persistence.PaymentOrderDocument;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class AdminPaymentMetricsService {
    private final MongoTemplate mongoTemplate;

    public record Metrics(long pendingOrders, long reviewRequiredOrders, Instant asOf,
                          String status, Long failedBackgroundJobs, String backgroundJobsStatus) {}

    public Metrics get() {
        long pending = mongoTemplate.count(Query.query(Criteria.where("status").is(PaymentOrderStatus.PENDING)),
                PaymentOrderDocument.class);
        long review = mongoTemplate.count(Query.query(Criteria.where("status").is(PaymentOrderStatus.REVIEW_REQUIRED)),
                PaymentOrderDocument.class);
        return new Metrics(pending, review, Instant.now(), "AVAILABLE", null, "UNAVAILABLE");
    }
}
