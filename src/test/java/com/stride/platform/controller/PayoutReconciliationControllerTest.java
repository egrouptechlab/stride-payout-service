package com.stride.platform.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stride.platform.dto.PayoutReconciliationResponse;
import com.stride.platform.service.PayoutReconciliationService;
import com.stride.shared.dto.PageResponse;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * The ops-only {@code GET /ops/payouts/unknown} route: it pages through payouts left UNKNOWN for
 * manual reconciliation and returns them in the shared success envelope.
 */
class PayoutReconciliationControllerTest {
    private final PayoutReconciliationService reconciliation = mock(PayoutReconciliationService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new PayoutReconciliationController(reconciliation))
            .build();

    private static PageResponse<PayoutReconciliationResponse> emptyPage(int page, int size) {
        return PageResponse.of(new PageImpl<PayoutReconciliationResponse>(List.of(), PageRequest.of(page, size), 0),
                row -> row);
    }

    @Nested
    @DisplayName("Paging defaults to the first page of 20 and passes explicit page and size through unchanged")
    class Paging {
        @Test
        void withoutParametersItAsksForTheFirstPageOfTwenty() throws Exception {
            when(reconciliation.listUnknownPayouts(0, 20)).thenReturn(emptyPage(0, 20));

            mvc.perform(get("/ops/payouts/unknown")).andExpect(status().isOk());

            verify(reconciliation).listUnknownPayouts(0, 20);
        }

        @Test
        void explicitPageAndSizeArePassedThrough() throws Exception {
            when(reconciliation.listUnknownPayouts(2, 50)).thenReturn(emptyPage(2, 50));

            mvc.perform(get("/ops/payouts/unknown").param("page", "2").param("size", "50"))
                    .andExpect(status().isOk());

            verify(reconciliation).listUnknownPayouts(2, 50);
        }
    }

    @Nested
    @DisplayName("The page of UNKNOWN payouts is returned as the payload of the shared 200 success envelope")
    class ResponseEnvelope {
        @Test
        void thePageIsTheSuccessPayload() throws Exception {
            when(reconciliation.listUnknownPayouts(0, 20)).thenReturn(emptyPage(0, 20));

            mvc.perform(get("/ops/payouts/unknown"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(true))
                    .andExpect(jsonPath("$.resultCode").value(200))
                    .andExpect(jsonPath("$.payload.page").value(0))
                    .andExpect(jsonPath("$.payload.size").value(20))
                    .andExpect(jsonPath("$.payload.content").isEmpty());
        }
    }
}
