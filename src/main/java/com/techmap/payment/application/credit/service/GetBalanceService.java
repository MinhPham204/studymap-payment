package com.techmap.payment.application.credit.service;

import com.techmap.payment.application.credit.port.in.GetBalanceUseCase;
import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.domain.credit.CreditAccount;
import com.techmap.payment.domain.credit.CreditGrantStatus;
import com.techmap.payment.domain.credit.CreditSource;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantDocument;
import com.techmap.payment.infrastructure.credit.persistence.CreditGrantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class GetBalanceService implements GetBalanceUseCase {

    private final CreditAccountPersistencePort creditAccountPersistencePort;
    private final CreditGrantRepository grantRepository;
    private final MonthlyFreeCreditService monthlyFreeCreditService;

    @Override
    public BalanceResponse getBalance(String userId) {
        monthlyFreeCreditService.ensureCurrentPeriod(userId, Instant.now());
        CreditAccount account = creditAccountPersistencePort.findOrCreateByUserId(userId);
        Instant now = Instant.now();
        List<CreditGrantDocument> available = new ArrayList<>(grantRepository
                .findByUserIdAndStatusAndStartsAtLessThanEqualAndRemainingAmountGreaterThanAndExpiresAtAfter(
                        userId, CreditGrantStatus.ACTIVE, now, 0, now));
        available.addAll(grantRepository
                .findByUserIdAndStatusAndStartsAtLessThanEqualAndRemainingAmountGreaterThanAndExpiresAtIsNull(
                        userId, CreditGrantStatus.ACTIVE, now, 0));

        Map<CreditSource, Long> balances = new EnumMap<>(CreditSource.class);
        Map<CreditSource, Instant> expiry = new EnumMap<>(CreditSource.class);
        for (CreditSource source : CreditSource.values()) balances.put(source, 0L);
        for (CreditGrantDocument grant : available) {
            balances.merge(grant.getSource(), grant.getRemainingAmount(), Long::sum);
            if (grant.getExpiresAt() != null) {
                expiry.merge(grant.getSource(), grant.getExpiresAt(),
                        (a, b) -> a.isBefore(b) ? a : b);
            }
        }
        List<SourceBalance> breakdown = List.of(
                new SourceBalance(CreditSource.FREE, balances.get(CreditSource.FREE), expiry.get(CreditSource.FREE)),
                new SourceBalance(CreditSource.PRO, balances.get(CreditSource.PRO), expiry.get(CreditSource.PRO)),
                new SourceBalance(CreditSource.PURCHASE, balances.get(CreditSource.PURCHASE), null));
        long availableBalance = balances.values().stream().mapToLong(Long::longValue).sum();
        return new BalanceResponse(availableBalance, account.getLifetimeEarned(), account.getLifetimeSpent(), breakdown);
    }
}
