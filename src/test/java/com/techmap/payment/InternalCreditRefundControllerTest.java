package com.techmap.payment;

import com.techmap.payment.application.common.AppException;
import com.techmap.payment.application.common.ErrorCode;
import com.techmap.payment.application.credit.port.in.ConsumeCreditsUseCase;
import com.techmap.payment.application.credit.port.in.GetBalanceUseCase;
import com.techmap.payment.application.credit.port.in.RefundCreditsUseCase;
import com.techmap.payment.presentation.credit.InternalCreditController;
import com.techmap.payment.presentation.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class InternalCreditRefundControllerTest {
    @Mock ConsumeCreditsUseCase consume;
    @Mock GetBalanceUseCase getBalance;
    @Mock RefundCreditsUseCase refund;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new InternalCreditController(consume, getBalance, refund))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void returnsTheRefundResult() throws Exception {
        when(refund.refund(new RefundCreditsUseCase.RefundCommand("user-1", "ref-1", "refund-1", "job failed")))
                .thenReturn(new RefundCreditsUseCase.RefundResponse(110, "tx-9", 10));

        mvc.perform(post("/api/v1/internal/credits/refund").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"userId\":\"user-1\",\"originalReferenceId\":\"ref-1\","
                                + "\"refundReferenceId\":\"refund-1\",\"reason\":\"job failed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.newBalance").value(110))
                .andExpect(jsonPath("$.data.transactionId").value("tx-9"))
                .andExpect(jsonPath("$.data.refundedAmount").value(10));
    }

    @Test
    void rejectsABodyWithoutReferences() throws Exception {
        mvc.perform(post("/api/v1/internal/credits/refund").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"user-1\",\"originalReferenceId\":\"\"}"))
                .andExpect(status().isBadRequest());
        verify(refund, never()).refund(any());
    }

    @Test
    void mapsAForeignOrMissingUsageRowToNotFound() throws Exception {
        when(refund.refund(any())).thenThrow(new AppException(ErrorCode.CREDIT_TRANSACTION_NOT_FOUND));

        mvc.perform(post("/api/v1/internal/credits/refund").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"userId\":\"user-2\",\"originalReferenceId\":\"ref-1\",\"refundReferenceId\":\"refund-1\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void mapsASecondRefundToConflict() throws Exception {
        when(refund.refund(any())).thenThrow(new AppException(ErrorCode.DUPLICATE_TRANSACTION));

        mvc.perform(post("/api/v1/internal/credits/refund").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"userId\":\"user-1\",\"originalReferenceId\":\"ref-1\",\"refundReferenceId\":\"refund-2\"}"))
                .andExpect(status().isConflict());
    }
}
