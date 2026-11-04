package com.techmap.payment;

import com.techmap.payment.application.credit.port.in.GetHistoryUseCase;
import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.application.credit.port.out.CreditTransactionPersistencePort;
import com.techmap.payment.application.credit.service.GetHistoryService;
import com.techmap.payment.domain.credit.*;
import com.techmap.payment.infrastructure.credit.persistence.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GetHistoryServiceAttributionTest {
    @Mock CreditAccountPersistencePort accountPort;
    @Mock CreditTransactionPersistencePort transactionPort;
    @Mock CreditTransactionAllocationRepository allocationRepository;
    @Mock CreditGrantRepository grantRepository;

    @Test
    void historyReturnsGrantSourceExpiryAndUsageAllocations() {
        Instant expiration = Instant.parse("2026-12-01T00:00:00Z");
        var account = new CreditAccount("account-1", "user-1", 0, 100, 0, true, null, null, null);
        var usage = new CreditTransaction("tx-1", "account-1", TransactionType.USAGE, 30,
                FeatureType.AI_GENERATION, "AI usage", "request-1", true, Instant.now(), null, null);
        when(accountPort.findOrCreateByUserId("user-1")).thenReturn(account);
        when(transactionPort.findByAccountId(eq("account-1"), isNull(), isNull(), isNull(), isNull(), any()))
                .thenReturn(new PageImpl<>(List.of(usage)));
        when(allocationRepository.findByTransactionIdOrderByCreatedAtAsc("tx-1")).thenReturn(List.of(
                CreditTransactionAllocationDocument.builder().transactionId("tx-1").grantId("grant-pro")
                        .source(CreditSource.PRO).amount(20).build(),
                CreditTransactionAllocationDocument.builder().transactionId("tx-1").grantId("grant-buy")
                        .source(CreditSource.PURCHASE).amount(10).build()));
        when(grantRepository.findById("grant-pro")).thenReturn(Optional.of(CreditGrantDocument.builder()
                .expiresAt(expiration).build()));
        when(grantRepository.findById("grant-buy")).thenReturn(Optional.of(CreditGrantDocument.builder()
                .expiresAt(null).build()));

        var result = new GetHistoryService(accountPort, transactionPort, allocationRepository, grantRepository)
                .getHistory("user-1", new GetHistoryUseCase.Filter(null, null, null, null), PageRequest.of(0, 20));

        assertThat(result.getContent().getFirst().getAllocations()).containsExactly(
                new CreditAllocation(CreditSource.PRO, 20, expiration),
                new CreditAllocation(CreditSource.PURCHASE, 10, null));
    }
}
