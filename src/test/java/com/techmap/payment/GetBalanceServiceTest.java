package com.techmap.payment;

import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.application.credit.service.GetBalanceService;
import com.techmap.payment.application.credit.service.MonthlyFreeCreditService;
import com.techmap.payment.domain.credit.CreditAccount;
import com.techmap.payment.domain.credit.CreditGrantStatus;
import com.techmap.payment.domain.credit.CreditSource;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GetBalanceServiceTest {
    @Mock CreditAccountPersistencePort accountPort;
    @Mock CreditGrantRepository grantRepository;
    @Mock MonthlyFreeCreditService monthlyFreeCreditService;

    @Test
    void projectsOnlyStartedUnexpiredAvailableGrantsAndReturnsSourceBreakdown() {
        Instant soonExpiry = Instant.now().plusSeconds(3600);
        when(accountPort.findOrCreateByUserId("user-1")).thenReturn(
                new CreditAccount("account-1", "user-1", 999, 1000, 1, true, null, null, null));
        when(grantRepository.findByUserIdAndStatusAndStartsAtLessThanEqualAndRemainingAmountGreaterThanAndExpiresAtAfter(
                eq("user-1"), eq(CreditGrantStatus.ACTIVE), any(), eq(0L), any()))
                .thenReturn(List.of(grant(CreditSource.FREE, 40, soonExpiry), grant(CreditSource.PRO, 200, soonExpiry)));
        when(grantRepository.findByUserIdAndStatusAndStartsAtLessThanEqualAndRemainingAmountGreaterThanAndExpiresAtIsNull(
                eq("user-1"), eq(CreditGrantStatus.ACTIVE), any(), eq(0L)))
                .thenReturn(List.of(grant(CreditSource.PURCHASE, 75, null)));

        var balance = new GetBalanceService(accountPort, grantRepository, monthlyFreeCreditService).getBalance("user-1");

        assertThat(balance.balance()).isEqualTo(315);
        assertThat(balance.lifetimeEarned()).isEqualTo(1000);
        assertThat(balance.breakdown()).extracting("source").containsExactly(
                CreditSource.FREE, CreditSource.PRO, CreditSource.PURCHASE);
        assertThat(balance.breakdown()).extracting("balance").containsExactly(40L, 200L, 75L);
        assertThat(balance.breakdown().get(0).nextExpiryAt()).isEqualTo(soonExpiry);
        assertThat(balance.breakdown().get(2).nextExpiryAt()).isNull();
        ArgumentCaptor<Instant> expirationCutoff = ArgumentCaptor.forClass(Instant.class);
        verify(grantRepository).findByUserIdAndStatusAndStartsAtLessThanEqualAndRemainingAmountGreaterThanAndExpiresAtAfter(
                eq("user-1"), eq(CreditGrantStatus.ACTIVE), any(), eq(0L), expirationCutoff.capture());
        assertThat(expirationCutoff.getValue()).isBefore(soonExpiry);
    }

    private CreditGrantDocument grant(CreditSource source, long remaining, Instant expiresAt) {
        return CreditGrantDocument.builder().userId("user-1").source(source).originalAmount(remaining)
                .remainingAmount(remaining).startsAt(Instant.now().minusSeconds(60)).expiresAt(expiresAt)
                .status(com.techmap.payment.domain.credit.CreditGrantStatus.ACTIVE).build();
    }
}
