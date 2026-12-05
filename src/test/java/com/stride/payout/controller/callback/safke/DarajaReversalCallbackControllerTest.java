package com.stride.payout.controller.callback.safke;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stride.payout.provider.safke.callback.DarajaReversalCallbackProcessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DarajaReversalCallbackControllerTest {
    private final DarajaReversalCallbackProcessor processor = mock(DarajaReversalCallbackProcessor.class);

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new DarajaReversalCallbackController(processor)).build();
    }

    private String sampleReversalCallbackJson() {
        return """
                {"Result":{"ResultType":0,"ResultCode":0,
                "ResultDesc":"The service request is processed successfully.",
                "OriginatorConversationID":"origin-1","ConversationID":"AG_1",
                "TransactionID":"SKE52PAWR9","ResultParameters":{"ResultParameter":[
                {"Key":"Amount","Value":1},
                {"Key":"OriginalTransactionID","Value":"SKE52PAWR9"}]}}}
                """;
    }

    @Test
    void confirmAcknowledgesAReversalCallbackBody() throws Exception {
        String body = sampleReversalCallbackJson();
        mvc.perform(post("/callbacks/safke/reversal/confirmation").contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ResultCode").value(0));
        verify(processor).processCallback(body);
    }
}
