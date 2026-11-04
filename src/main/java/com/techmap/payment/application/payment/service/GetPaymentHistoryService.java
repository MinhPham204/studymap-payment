package com.techmap.payment.application.payment.service;

import com.techmap.payment.infrastructure.payment.persistence.PaymentOrderRepository;
import com.techmap.payment.infrastructure.payment.persistence.PaymentRecordDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentRecordRepository;
import com.techmap.payment.presentation.payment.dto.PaymentHistoryItemDto;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class GetPaymentHistoryService {
    private static final int MAX_PAGE_SIZE = 100;
    private final PaymentRecordRepository paymentRepository;
    private final PaymentOrderRepository orderRepository;

    public Page<PaymentHistoryItemDto> getForUser(String userId, Pageable pageable) {
        int pageSize = Math.min(Math.max(pageable.getPageSize(), 1), MAX_PAGE_SIZE);
        Pageable bounded = PageRequest.of(pageable.getPageNumber(), pageSize, pageable.getSort());
        return paymentRepository.findByUserIdOrderByPaidAtDesc(userId, bounded).map(this::toDto);
    }

    private PaymentHistoryItemDto toDto(PaymentRecordDocument payment) {
        var order = orderRepository.findById(payment.getOrderId()).orElse(null);
        String productCode = order == null ? null : order.getProductSnapshot().productCode();
        String productName = order == null ? null : order.getProductSnapshot().displayName();
        return new PaymentHistoryItemDto(payment.getOrderCode(),
                order == null ? null : order.getOrderType(), productCode, productName,
                payment.getAmountVnd(), payment.getCurrency(), payment.getStatus(), payment.getPaidAt());
    }
}
