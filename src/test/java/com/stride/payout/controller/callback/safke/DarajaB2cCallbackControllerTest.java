package com.stride.payout.controller.callback.safke;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stride.payout.provider.safke.callback.DarajaB2cCallbackAdapter;
import com.stride.payout.provider.spi.ProviderCallbackResult;
import com.stride.payout.service.callback.PayoutCallbackService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DarajaB2cCallbackControllerTest {
    private final DarajaB2cCallbackAdapter adapter = mock(DarajaB2cCallbackAdapter.class);
    private final PayoutCallbackService callbacks = mock(PayoutCallbackService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new DarajaB2cCallbackController(adapter, callbacks)).build();
    }

    @Test
    void confirmationRouteAcknowledgesSuccessfulResult() throws Exception {
        String body = """
                {"Result":{"ResultType":0,"ResultCode":0,
                "ResultDesc":"The service request is processed successfully.",
                "OriginatorConversationID":"origin-1","ConversationID":"C1",
                "TransactionID":"R1","ResultParameters":{"ResultParameter":[
                {"Key":"TransactionAmount","Value":100},
                {"Key":"TransactionReceipt","Value":"R1"}]}}}
                """;
        ProviderCallbackResult result = mock(ProviderCallbackResult.class);
        when(adapter.result(body)).thenReturn(result);
        mvc.perform(post("/callbacks/safke/b2c/1/confirmation")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ResultCode").value(0));
        verify(callbacks).receive(1L, body, result);
    }

    @Test
    void confirmationRouteAcknowledgesFailedResult() throws Exception {
        String body = """
                {"Result":{"ResultType":0,"ResultCode":2001,
                "ResultDesc":"The initiator information is invalid.",
                "OriginatorConversationID":"origin-2","ConversationID":"C2",
                "TransactionID":"R2"}}
                """;
        ProviderCallbackResult result = mock(ProviderCallbackResult.class);
        when(adapter.result(body)).thenReturn(result);
        mvc.perform(post("/callbacks/safke/b2c/1/confirmation")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ResultCode").value(0));
        verify(callbacks).receive(1L, body, result);
    }

    @Test
    void doesNotExposeTimeoutOrLegacyRoutes() throws Exception {
        String body = "{\"Result\":{\"ConversationID\":\"C3\"}}";
        for (String path : new String[]{"/callbacks/safke/b2c/1/timeout",
                "/callbacks/safke/b2c/1/result", "/callbacks/safke/b2c/1/old-token/confirmation"}) {
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isNotFound());
        }
    }
}
