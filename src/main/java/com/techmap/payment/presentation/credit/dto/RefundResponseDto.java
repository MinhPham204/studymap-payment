package com.techmap.payment.presentation.credit.dto;

public record RefundResponseDto(long newBalance, String transactionId, long refundedAmount) {}
