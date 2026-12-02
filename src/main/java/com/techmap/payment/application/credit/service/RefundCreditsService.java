package com.techmap.payment.application.credit.service;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.credit.port.in.RefundCreditsUseCase;
import com.techmap.payment.application.credit.port.out.CreditAccountPersistencePort;
import com.techmap.payment.application.credit.port.out.CreditTransactionPersistencePort;
import com.techmap.payment.domain.credit.CreditTransaction;
import com.techmap.payment.domain.credit.TransactionType;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

@Service
@RequiredArgsConstructor
public class RefundCreditsService implements RefundCreditsUseCase {
    private static final int MAX_ATTEMPTS = 5;

    private final CreditAccountPersistencePort accountPort;
    private final CreditTransactionPersistencePort transactionPort;
    private final CreditGrantRefundWorker refundWorker;

    @Override
    @CacheEvict(value = "creditBalance", key = "#command.userId()")
    public RefundResponse refund(RefundCommand command) {
        String fingerprint = fingerprint(command);
        var replay = transactionPort.findByReferenceId(command.refundReferenceId());
        if (replay.isPresent()) return replayed(command, fingerprint, replay.get());

        CreditTransaction usage = transactionPort.findByReferenceId(command.originalReferenceId())
                .filter(tx -> tx.getType() == TransactionType.USAGE)
                .filter(tx -> accountPort.findByUserId(command.userId())
                        .map(account -> account.getId().equals(tx.getAccountId())).orElse(false))
                .orElseThrow(() -> new AppException(ErrorCode.CREDIT_TRANSACTION_NOT_FOUND));
        // A USAGE row is refunded once; a different refund key cannot return the same credit again.
        if (transactionPort.findRefundOf(usage.getId()).isPresent()) {
            throw new AppException(ErrorCode.DUPLICATE_TRANSACTION);
        }

        for (int attempt = 1; ; attempt++) {
            try {
                return refundWorker.refund(command, usage, fingerprint);
            } catch (OptimisticLockingFailureException conflict) {
                if (attempt >= MAX_ATTEMPTS) throw conflict;
            } catch (DuplicateKeyException duplicate) {
                var concurrent = transactionPort.findByReferenceId(command.refundReferenceId());
                if (concurrent.isPresent()) return replayed(command, fingerprint, concurrent.get());
                throw new AppException(ErrorCode.DUPLICATE_TRANSACTION);
            } catch (DataAccessException conflict) {
                if (attempt >= MAX_ATTEMPTS || !MongoWriteConflicts.isWriteConflict(conflict)) throw conflict;
                MongoWriteConflicts.pause(attempt);
            }
        }
    }

    private RefundResponse replayed(RefundCommand command, String fingerprint, CreditTransaction tx) {
        var account = accountPort.findByUserId(command.userId())
                .filter(candidate -> candidate.getId().equals(tx.getAccountId()))
                .orElseThrow(() -> new AppException(ErrorCode.IDEMPOTENCY_KEY_CONFLICT));
        if (tx.getType() != TransactionType.REFUND || tx.getRequestFingerprint() == null
                || !MessageDigest.isEqual(tx.getRequestFingerprint().getBytes(StandardCharsets.UTF_8),
                fingerprint.getBytes(StandardCharsets.UTF_8))) {
            throw new AppException(ErrorCode.IDEMPOTENCY_KEY_CONFLICT);
        }
        return new RefundResponse(account.getBalance(), tx.getId(), tx.getAmount());
    }

    private String fingerprint(RefundCommand command) {
        String canonical = command.userId() + "\n" + command.originalReferenceId();
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the JRE", impossible);
        }
    }
}
