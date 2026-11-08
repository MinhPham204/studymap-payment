package com.techmap.payment.application.subscription.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodDocument;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementPeriodRepository;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementUsageReservationDocument;
import com.techmap.payment.infrastructure.subscription.persistence.EntitlementUsageReservationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class EntitlementUsageService {
    private final EntitlementPeriodRepository periods;
    private final EntitlementUsageReservationRepository reservations;

    @Transactional
    public void reserve(String userId, String periodId, String resource, String operationId, long amount) {
        validate(userId, periodId, resource, operationId, amount);
        String id = reservationId(periodId, resource, operationId);
        var existing = reservations.findById(id).orElse(null);
        if (existing != null) {
            if (!userId.equals(existing.getUserId()) || existing.getAmount() != amount)
                throw new AppException(ErrorCode.IDEMPOTENCY_KEY_CONFLICT);
            if ("RESERVED".equals(existing.getStatus()) || "COMMITTED".equals(existing.getStatus())) return;
            throw new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT);
        }
        EntitlementPeriodDocument period = periods.findByPeriodId(periodId)
                .filter(value -> userId.equals(value.getUserId()) && "ACTIVE".equals(value.getStatus()))
                .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT));
        if (period.getReservedUpgradeOrderId() != null) {
            if (period.getReservedUpgradeExpiresAt() == null
                    || period.getReservedUpgradeExpiresAt().isAfter(Instant.now())) {
                throw new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT);
            }
            period.setReservedUpgradeOrderId(null);
            period.setReservedUpgradeValueVnd(0);
            period.setReservedUpgradeExpiresAt(null);
        }
        switch (resource) {
            case "ROADMAP" -> {
                if (period.getRoadmapsCreated() + period.getRoadmapsReserved() + amount > period.getRoadmapQuota())
                    throw new AppException(ErrorCode.ENTITLEMENT_QUOTA_EXCEEDED);
                period.setRoadmapsReserved(period.getRoadmapsReserved() + amount);
            }
            case "UPLOAD" -> {
                if (period.getUploadUsedBytes() + period.getUploadReservedBytes() + amount > period.getUploadQuotaBytes())
                    throw new AppException(ErrorCode.ENTITLEMENT_QUOTA_EXCEEDED);
                period.setUploadReservedBytes(period.getUploadReservedBytes() + amount);
            }
            default -> throw new AppException(ErrorCode.INVALID_REQUEST);
        }
        periods.save(period);
        reservations.save(EntitlementUsageReservationDocument.builder().id(id).userId(userId).periodId(periodId)
                .resource(resource).operationId(operationId).amount(amount).status("RESERVED")
                .createdAt(Instant.now()).updatedAt(Instant.now()).build());
    }

    @Transactional
    public void commit(String userId, String periodId, String resource, String operationId) {
        EntitlementUsageReservationDocument reservation = require(userId, periodId, resource, operationId);
        if ("COMMITTED".equals(reservation.getStatus())) return;
        if (!"RESERVED".equals(reservation.getStatus())) throw new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT);
        EntitlementPeriodDocument period = periods.findByPeriodId(periodId)
                .filter(value -> userId.equals(value.getUserId()))
                .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT));
        if ("ROADMAP".equals(resource)) {
            period.setRoadmapsReserved(Math.max(0, period.getRoadmapsReserved() - reservation.getAmount()));
            period.setRoadmapsCreated(period.getRoadmapsCreated() + reservation.getAmount());
        } else {
            period.setUploadReservedBytes(Math.max(0, period.getUploadReservedBytes() - reservation.getAmount()));
            period.setUploadUsedBytes(period.getUploadUsedBytes() + reservation.getAmount());
        }
        periods.save(period);
        reservation.setStatus("COMMITTED");
        reservation.setUpdatedAt(Instant.now());
        reservations.save(reservation);
    }

    @Transactional
    public void release(String userId, String periodId, String resource, String operationId) {
        EntitlementUsageReservationDocument reservation = require(userId, periodId, resource, operationId);
        if ("RELEASED".equals(reservation.getStatus())) return;
        if (!"RESERVED".equals(reservation.getStatus())) return;
        EntitlementPeriodDocument period = periods.findByPeriodId(periodId)
                .filter(value -> userId.equals(value.getUserId()))
                .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT));
        if ("ROADMAP".equals(resource)) period.setRoadmapsReserved(Math.max(0, period.getRoadmapsReserved() - reservation.getAmount()));
        else period.setUploadReservedBytes(Math.max(0, period.getUploadReservedBytes() - reservation.getAmount()));
        periods.save(period);
        reservation.setStatus("RELEASED");
        reservation.setUpdatedAt(Instant.now());
        reservations.save(reservation);
    }

    private EntitlementUsageReservationDocument require(String userId, String periodId, String resource, String operationId) {
        return reservations.findById(reservationId(periodId, resource, operationId))
                .filter(value -> userId.equals(value.getUserId()))
                .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_ORDER_CONFLICT));
    }

    private String reservationId(String periodId, String resource, String operationId) {
        return periodId + ":" + resource + ":" + operationId;
    }

    private void validate(String userId, String periodId, String resource, String operationId, long amount) {
        if (userId == null || userId.isBlank() || periodId == null || periodId.isBlank()
                || operationId == null || operationId.isBlank() || amount <= 0
                || !("ROADMAP".equals(resource) || "UPLOAD".equals(resource)))
            throw new AppException(ErrorCode.INVALID_REQUEST);
    }
}
