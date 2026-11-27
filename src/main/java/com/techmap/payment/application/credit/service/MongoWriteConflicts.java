package com.techmap.payment.application.credit.service;

import com.mongodb.MongoException;

/**
 * Two transactions touching the same account or grant abort one of them with a write conflict. MongoDB asks the
 * caller to run the whole transaction again; the idempotency checks then give the loser the right answer.
 */
final class MongoWriteConflicts {
    private static final int WRITE_CONFLICT = 112;

    private MongoWriteConflicts() {}

    static boolean isWriteConflict(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof MongoException mongo && (mongo.getCode() == WRITE_CONFLICT
                    || mongo.hasErrorLabel(MongoException.TRANSIENT_TRANSACTION_ERROR_LABEL))) return true;
        }
        return false;
    }

    /** Short growing pause so the winning transaction can commit before the next attempt. */
    static void pause(int attempt) {
        try {
            Thread.sleep(25L * attempt);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
