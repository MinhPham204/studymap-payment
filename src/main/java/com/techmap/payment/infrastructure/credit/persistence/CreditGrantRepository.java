package com.techmap.payment.infrastructure.credit.persistence;

import com.techmap.payment.domain.credit.CreditGrantStatus;
import com.techmap.payment.domain.credit.CreditSource;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CreditGrantRepository extends MongoRepository<CreditGrantDocument, String> {
    Optional<CreditGrantDocument> findByGrantKey(String grantKey);
    List<CreditGrantDocument> findByUserIdAndStatusAndStartsAtLessThanEqualAndRemainingAmountGreaterThanOrderByExpiresAtAsc(
            String userId, CreditGrantStatus status, Instant now, long remainingAmount);
    List<CreditGrantDocument> findByUserIdAndStatusAndStartsAtLessThanEqualAndRemainingAmountGreaterThanAndExpiresAtAfter(
            String userId, CreditGrantStatus status, Instant now, long remainingAmount, Instant expiresAfter);
    List<CreditGrantDocument> findByUserIdAndStatusAndStartsAtLessThanEqualAndRemainingAmountGreaterThanAndExpiresAtIsNull(
            String userId, CreditGrantStatus status, Instant now, long remainingAmount);
    List<CreditGrantDocument> findByUserIdAndSourceAndPeriodKey(String userId, CreditSource source, String periodKey);
    List<CreditGrantDocument> findByUserIdAndSourceAndStatusAndRemainingAmountGreaterThanAndStartsAtLessThanEqual(
            String userId, CreditSource source, CreditGrantStatus status, long remainingAmount, Instant startsAt);
    List<CreditGrantDocument> findByUserIdAndSourceAndStatusAndStartsAtLessThanEqualAndRemainingAmountGreaterThanAndExpiresAtAfterOrderByExpiresAtAsc(
            String userId, CreditSource source, CreditGrantStatus status, Instant startsAt,
            long remainingAmount, Instant expiresAfter);
    List<CreditGrantDocument> findByUserIdAndSourceAndStatusAndStartsAtLessThanEqualAndRemainingAmountGreaterThanAndExpiresAtIsNull(
            String userId, CreditSource source, CreditGrantStatus status, Instant startsAt, long remainingAmount);
    List<CreditGrantDocument> findByUserIdAndSourceAndStatusAndExpiresAtLessThanEqualAndRemainingAmountGreaterThan(
            String userId, CreditSource source, CreditGrantStatus status, Instant expiresAt, long remainingAmount);
}
