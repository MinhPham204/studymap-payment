package com.techmap.payment.application.credit.service;

import com.techmap.payment.application.credit.port.in.ConsumeCreditsUseCase;
import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.application.credit.port.out.CreditTransactionPersistencePort;
import com.techmap.payment.domain.credit.CreditTransaction;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

@Service
@RequiredArgsConstructor
public class ConsumeCreditsService implements ConsumeCreditsUseCase {
    private static final int MAX_DEBIT_ATTEMPTS = 5;

    private final CreditAccountPersistencePort accountPort;
    private final CreditTransactionPersistencePort transactionPort;
    private final CreditGrantDebitWorker debitWorker;

    @Override
    @CacheEvict(value = "creditBalance", key = "#command.userId()")
    public ConsumeResponse consume(ConsumeCommand command) {
        String fingerprint = fingerprint(command);
        // Idempotency: return existing result if referenceId already processed
        Optional<CreditTransaction> existing = transactionPort.findByReferenceId(command.referenceId());
        if (existing.isPresent()) {
            return existingResponse(command, fingerprint, existing.get());
        }

        for (int attempt = 1; ; attempt++) {
            try {
                return debitWorker.debit(command, fingerprint);
            } catch (OptimisticLockingFailureException conflict) {
                if (attempt >= MAX_DEBIT_ATTEMPTS) throw conflict;
            } catch (DuplicateKeyException duplicate) {
                CreditTransaction concurrent = transactionPort.findByReferenceId(command.referenceId())
                        .orElseThrow(() -> duplicate);
                return existingResponse(command, fingerprint, concurrent);
            } catch (org.springframework.dao.DataAccessException conflict) {
                if (attempt >= MAX_DEBIT_ATTEMPTS || !MongoWriteConflicts.isWriteConflict(conflict)) throw conflict;
                MongoWriteConflicts.pause(attempt);
            }
        }
    }

    private ConsumeResponse existingResponse(ConsumeCommand command, String fingerprint, CreditTransaction tx) {
        var account = accountPort.findByUserId(command.userId())
                .filter(candidate -> candidate.getId().equals(tx.getAccountId()))
                .orElseThrow(() -> new com.techmap.payment.application.common.AppException(
                        com.techmap.payment.application.common.ErrorCode.IDEMPOTENCY_KEY_CONFLICT));
        if (tx.getRequestFingerprint() == null || !MessageDigest.isEqual(
                tx.getRequestFingerprint().getBytes(StandardCharsets.UTF_8), fingerprint.getBytes(StandardCharsets.UTF_8))) {
            throw new com.techmap.payment.application.common.AppException(
                    com.techmap.payment.application.common.ErrorCode.IDEMPOTENCY_KEY_CONFLICT);
        }
        return new ConsumeResponse(account.getBalance(), tx.getId());
    }

    private String fingerprint(ConsumeCommand command) {
        String canonical = command.userId() + "\n" + command.featureType() + "\n" + command.amount()
                + "\n" + (command.description() == null ? "" : command.description());
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the JRE", impossible);
        }
    }
}
