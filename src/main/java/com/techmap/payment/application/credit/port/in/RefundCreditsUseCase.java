package com.techmap.payment.application.credit.port.in;

public interface RefundCreditsUseCase {
    RefundResponse refund(RefundCommand command);

    /** originalReferenceId identifies the USAGE row to undo; refundReferenceId is the idempotency key. */
    record RefundCommand(String userId, String originalReferenceId, String refundReferenceId, String reason) {}

    /** refundedAmount is the credit actually returned; grants that expired in the meantime are not restored. */
    record RefundResponse(long newBalance, String transactionId, long refundedAmount) {}
}
