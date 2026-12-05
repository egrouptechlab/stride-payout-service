package com.stride.platform.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stride.payout.dto.PayoutRequestResponse;
import com.stride.payout.enums.PayoutStatus;
import com.stride.platform.service.PayoutRetryService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** The ops-only {@code POST /ops/payouts/{publicId}/retry} route. */
class PayoutRetryControllerTest {
    private final PayoutRetryService retryService = mock(PayoutRetryService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new PayoutRetryController(retryService)).build();

    @Test
    void postsToTheServiceWithThePathVariableAndReturnsItsResponseAsThePayload() throws Exception {
        UUID id = UUID.randomUUID();
        when(retryService.retry(id)).thenReturn(
                new PayoutRequestResponse(UUID.randomUUID(), "RETRY-x-y", PayoutStatus.PENDING));

        mvc.perform(post("/ops/payouts/{publicId}/retry", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.payload.merchantTransactionId").value("RETRY-x-y"));

        verify(retryService).retry(id);
    }
}
