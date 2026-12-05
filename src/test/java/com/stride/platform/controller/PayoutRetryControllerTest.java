package com.stride.platform.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stride.payout.enums.PayoutType;
import com.stride.platform.dto.PayoutRetryPreparedResponse;
import com.stride.platform.service.PayoutRetryService;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** The ops-only {@code POST /ops/payouts/{publicId}/retry} route. */
class PayoutRetryControllerTest {
    private final PayoutRetryService retryService = mock(PayoutRetryService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new PayoutRetryController(retryService)).build();

    @Test
    void postsToTheServiceWithThePathVariableAndReturnsItsPreparedResponseAsThePayload() throws Exception {
        UUID id = UUID.randomUUID();
        when(retryService.retry(id)).thenReturn(new PayoutRetryPreparedResponse(
                "PROPOSAL_ONLY", UUID.randomUUID(), 12L, "RETRY-x-y", "payouts", "700333", "mpesa_till",
                "0712345678", "Jane Doe", new BigDecimal("100.00"), "KES", "invoice-1", null, "ref-1",
                PayoutType.PAYOUT, new BigDecimal("5.00"), new BigDecimal("2.00")));

        mvc.perform(post("/ops/payouts/{publicId}/retry-proposal", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.payload.status").value("PROPOSAL_ONLY"))
                .andExpect(jsonPath("$.payload.merchantTransactionId").value("RETRY-x-y"))
                .andExpect(jsonPath("$.payload.quotedCustomerCharges").value(5.00));

        verify(retryService).retry(id);
    }
}
