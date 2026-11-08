package com.techmap.payment.application.admin.support;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.domain.credit.TransactionType;
import com.techmap.payment.domain.payment.PaymentOrderStatus;
import com.techmap.payment.domain.subscription.SubscriptionStatus;
import com.techmap.payment.infrastructure.credit.persistence.CreditAccountDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditAccountRepository;
import com.techmap.payment.infrastructure.credit.persistence.CreditTransactionDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentOrderDocument;
import com.techmap.payment.infrastructure.payment.persistence.PaymentRecordDocument;
import com.techmap.payment.infrastructure.subscription.persistence.SubscriptionDocument;
import com.techmap.payment.presentation.admin.support.dto.AdminSupportCreditLedgerDto;
import com.techmap.payment.presentation.admin.support.dto.AdminSupportOrderDto;
import com.techmap.payment.presentation.admin.support.dto.AdminSupportPaymentDto;
import com.techmap.payment.presentation.admin.support.dto.AdminSupportSubscriptionDto;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AdminPaymentSupportReadService {
    private static final int MAX_PAGE_SIZE = 100;
    private final MongoTemplate mongoTemplate;
    private final CreditAccountRepository creditAccountRepository;

    public Page<AdminSupportOrderDto> findOrders(String userId, Long orderCode,
                                                  PaymentOrderStatus status, int page, int size) {
        Pageable pageable = boundedPage(page, size);
        Query query = new Query();
        addIfPresent(query, "userId", userId);
        addIfPresent(query, "orderCode", orderCode);
        addIfPresent(query, "status", status);
        query.with(pageable);
        Page<PaymentOrderDocument> orders = findPage(query, PaymentOrderDocument.class, pageable);

        Set<String> orderIds = orders.getContent().stream().map(PaymentOrderDocument::getId).collect(Collectors.toSet());
        Map<String, PaymentRecordDocument> paymentsByOrderId = orderIds.isEmpty() ? Map.of()
                : mongoTemplate.find(Query.query(Criteria.where("orderId").in(orderIds)), PaymentRecordDocument.class)
                .stream().collect(Collectors.toMap(PaymentRecordDocument::getOrderId, Function.identity(),
                        (first, ignored) -> first));
        return orders.map(order -> AdminSupportOrderDto.from(order, paymentsByOrderId.get(order.getId())));
    }

    public Page<AdminSupportPaymentDto> findPayments(String userId, Long orderCode,
                                                     String status, int page, int size) {
        Pageable pageable = boundedPage(page, size);
        Query query = new Query();
        addIfPresent(query, "userId", userId);
        addIfPresent(query, "orderCode", orderCode);
        addIfPresent(query, "status", status);
        query.with(pageable);
        Page<PaymentRecordDocument> payments = findPage(query, PaymentRecordDocument.class, pageable);

        Set<String> orderIds = payments.getContent().stream().map(PaymentRecordDocument::getOrderId)
                .collect(Collectors.toSet());
        Map<String, PaymentOrderDocument> ordersById = orderIds.isEmpty() ? Map.of()
                : mongoTemplate.find(Query.query(Criteria.where("id").in(orderIds)), PaymentOrderDocument.class)
                .stream().collect(Collectors.toMap(PaymentOrderDocument::getId, Function.identity(),
                        (first, ignored) -> first));
        return payments.map(payment -> AdminSupportPaymentDto.from(payment, ordersById.get(payment.getOrderId())));
    }

    public Page<AdminSupportSubscriptionDto> findSubscriptions(String userId, SubscriptionStatus status,
                                                                int page, int size) {
        Pageable pageable = boundedPage(page, size);
        Query query = new Query();
        addIfPresent(query, "userId", userId);
        addIfPresent(query, "status", status);
        query.with(pageable);
        return findPage(query, SubscriptionDocument.class, pageable).map(AdminSupportSubscriptionDto::from);
    }

    public Page<AdminSupportCreditLedgerDto> findCreditLedger(String userId, Long orderCode,
                                                               TransactionType type, int page, int size) {
        if (userId == null || userId.isBlank()) throw new AppException(ErrorCode.INVALID_REQUEST);
        Pageable pageable = boundedPage(page, size);
        CreditAccountDocument account = creditAccountRepository.findByUserIdAndActiveTrue(userId.trim())
                .orElse(null);
        if (account == null) return Page.empty(pageable);

        Query query = Query.query(Criteria.where("accountId").is(account.getId()).and("active").is(true));
        if (orderCode != null) query.addCriteria(Criteria.where("referenceId").is("payment-order:" + orderCode));
        if (type != null) query.addCriteria(Criteria.where("type").is(type));
        query.with(pageable);
        Page<CreditTransactionDocument> transactions = findPage(query, CreditTransactionDocument.class, pageable);

        Set<Long> relatedOrderCodes = transactions.getContent().stream()
                .map(CreditTransactionDocument::getReferenceId)
                .filter(reference -> reference != null && reference.startsWith("payment-order:"))
                .map(reference -> parseOrderCode(reference.substring("payment-order:".length())))
                .filter(code -> code != null)
                .collect(Collectors.toSet());
        Map<Long, PaymentOrderDocument> ordersByCode = relatedOrderCodes.isEmpty() ? Map.of()
                : mongoTemplate.find(Query.query(Criteria.where("orderCode").in(relatedOrderCodes)), PaymentOrderDocument.class)
                .stream().collect(Collectors.toMap(PaymentOrderDocument::getOrderCode, Function.identity(),
                        (first, ignored) -> first));
        return transactions.map(transaction -> {
            Long linkedOrderCode = paymentOrderCode(transaction.getReferenceId());
            return AdminSupportCreditLedgerDto.from(userId.trim(), transaction,
                    linkedOrderCode == null ? null : ordersByCode.get(linkedOrderCode));
        });
    }

    private <T> Page<T> findPage(Query query, Class<T> entityType, Pageable pageable) {
        Query countQuery = Query.of(query).limit(-1).skip(-1);
        long total = mongoTemplate.count(countQuery, entityType);
        List<T> rows = mongoTemplate.find(query, entityType);
        return new PageImpl<>(rows, pageable, total);
    }

    private Pageable boundedPage(int page, int size) {
        if (page < 0 || size < 1) throw new AppException(ErrorCode.INVALID_REQUEST);
        return PageRequest.of(page, Math.min(size, MAX_PAGE_SIZE), Sort.by(Sort.Direction.DESC, "createdAt"));
    }

    private void addIfPresent(Query query, String property, Object value) {
        if (value instanceof String text) {
            if (!text.isBlank()) query.addCriteria(Criteria.where(property).is(text.trim()));
        } else if (value != null) {
            query.addCriteria(Criteria.where(property).is(value));
        }
    }

    private Long paymentOrderCode(String referenceId) {
        if (referenceId == null || !referenceId.startsWith("payment-order:")) return null;
        return parseOrderCode(referenceId.substring("payment-order:".length()));
    }

    private Long parseOrderCode(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
