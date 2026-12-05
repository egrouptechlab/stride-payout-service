package com.stride.payout.controller.callback.safke;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stride.payout.provider.safke.callback.DarajaB2cCallbackProcessor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DarajaB2cCallbackControllerTest {
    private final DarajaB2cCallbackProcessor processor = mock(DarajaB2cCallbackProcessor.class);

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new DarajaB2cCallbackController(processor)).build();
    }

    @Nested
    @DisplayName("The Daraja result route hands the body to the processor and acknowledges Safaricom with ResultCode 0 straight away")
    class ResultRoute {
        @Test
        void confirmationRouteHandsTheBodyToTheProcessorAndAcknowledgesImmediately() throws Exception {
            String body = """
                    {"Result":{"ResultType":0,"ResultCode":0,
                    "ResultDesc":"The service request is processed successfully.",
                    "OriginatorConversationID":"origin-1","ConversationID":"C1",
                    "TransactionID":"R1","ResultParameters":{"ResultParameter":[
                    {"Key":"TransactionAmount","Value":100},
                    {"Key":"TransactionReceipt","Value":"R1"}]}}}
                    """;
            mvc.perform(post("/callbacks/safke/b2c/confirmation")
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.ResultCode").value(0));
            verify(processor).processCallback(body);
        }
    }

    @Nested
    @DisplayName("Timeout and legacy callback routes are not exposed and answer 404")
    class RetiredRoutes {
        @Test
        void doesNotExposeTimeoutOrLegacyRoutes() throws Exception {
            String body = "{\"Result\":{\"ConversationID\":\"C3\"}}";
            for (String path : new String[]{"/callbacks/safke/b2c/timeout",
                    "/callbacks/safke/b2c/result", "/callbacks/safke/b2c/1/confirmation"}) {
                mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                        .andExpect(status().isNotFound());
            }
        }
    }
}
