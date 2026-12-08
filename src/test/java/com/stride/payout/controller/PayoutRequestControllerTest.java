package com.stride.payout.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stride.payout.provider.spi.ProviderDisabledException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stride.payout.advice.PayoutRequestExceptionHandler;
import com.stride.payout.dto.CreatePayoutRequest;
import com.stride.payout.dto.PayoutRequestResponse;
import com.stride.payout.dto.PayoutSummaryResponse;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.enums.PayoutType;
import org.mockito.ArgumentCaptor;
import com.stride.payout.exception.PayoutRequestConflictException;
import com.stride.payout.service.PayoutLookupService;
import com.stride.payout.service.PayoutRequestService;
import com.stride.shared.advice.GlobalExceptionHandler;
import com.stride.shared.config.security.FinanceSystemAuthentication;
import com.stride.shared.dto.TokenClaims;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

class PayoutRequestControllerTest {
    private final PayoutRequestService service = mock(PayoutRequestService.class);

    private final PayoutLookupService lookups = mock(PayoutLookupService.class);

    private final PayoutRequestController controller = new PayoutRequestController(service, lookups);

    private final ObjectMapper json = new ObjectMapper();

    private MockMvc mvc() {
        return MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler(), new PayoutRequestExceptionHandler())
                .build();
    }

    private CreatePayoutRequest quotedRequest() {
        CreatePayoutRequest request = new CreatePayoutRequest();
        request.setMerchantTransactionId("merchant-1");
        request.setServiceCode("payouts");
        request.setPayoutAccountIdentifier("700333");
        request.setRecipientIdentifier("0712345678");
        request.setAmount(new BigDecimal("100.00"));
        request.setCurrency("KES");
        request.setReference("invoice-1");
        request.setPayoutId(UUID.randomUUID());
        request.setQuotedCustomerCharges(new BigDecimal("5.00"));
        request.setQuotedMerchantCharges(new BigDecimal("2.00"));
        return request;
    }

    private UsernamePasswordAuthenticationToken authentication(Long organisationId) {
        var authentication = new UsernamePasswordAuthenticationToken("user", null, List.of());
        authentication.setDetails(TokenClaims.builder().organisationId(organisationId).build());
        return authentication;
    }

    @Nested
    @DisplayName("Creating a payout uses the organisation from the caller's token claims and refuses a caller without one with 403")
    class Submission {
        @Test
        void submitsForAuthenticatedOrganisation() {
            CreatePayoutRequest request = quotedRequest();
            var response = new PayoutRequestResponse(UUID.randomUUID(), "merchant-1", PayoutStatus.PENDING);
            when(service.create(12L, request)).thenReturn(response);

            assertThat(controller.create(request, authentication(12L)).getBody()).isSameAs(response);
            verify(service).create(12L, request);
        }

        @Test
        void rejectsMissingOrganisationClaim() {
            assertThatThrownBy(() -> controller.create(new CreatePayoutRequest(), authentication(null)))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("403");
        }
    }

    @Nested
    @DisplayName("Refusals keep their meaning over HTTP: changed charges are 409 with their code, a missing payoutId is 400, a disabled provider is 503 despite the global handler")
    class Refusals {
        @Test
        void chargesChangedAnswers409WithItsCode() throws Exception {
            when(service.create(anyLong(), any())).thenThrow(new PayoutRequestConflictException("CHARGES_CHANGED"));
            var mvc = mvc();

            mvc.perform(post("/payout").principal(authentication(12L))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(quotedRequest())))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("CHARGES_CHANGED"));
        }

        @Test
        void missingPayoutIdIsABadRequest() throws Exception {
            CreatePayoutRequest request = quotedRequest();
            request.setPayoutId(null);
            var mvc = mvc();

            mvc.perform(post("/payout").principal(authentication(12L))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(request)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("payoutId and quoted charges are required"));
        }

        @Test
        void aReversalWithNoRecipientIsAccepted() throws Exception {
            CreatePayoutRequest request = quotedRequest();
            request.setRecipientIdentifier(null);
            request.setType(PayoutType.REVERSAL);
            request.setAccountReference("SKE52PAWR9");
            when(service.create(eq(12L), any())).thenReturn(
                    new PayoutRequestResponse(UUID.randomUUID(), "merchant-1", PayoutStatus.PENDING));

            mvc().perform(post("/payout").principal(authentication(12L))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(request)))
                    .andExpect(status().is2xxSuccessful());
        }

        @Test
        void aPayoutWithNoRecipientIsABadRequest() throws Exception {
            CreatePayoutRequest request = quotedRequest();
            request.setRecipientIdentifier(null);

            mvc().perform(post("/payout").principal(authentication(12L))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(request)))
                    .andExpect(status().isBadRequest());
            verifyNoInteractions(service);
        }

        @Test
        void unknownTypeValueIsABadRequest() throws Exception {
            var mvc = mvc();
            String body = """
                    {"merchantTransactionId":"merchant-1","serviceCode":"payouts",
                     "payoutAccountIdentifier":"700333","recipientIdentifier":"0712345678",
                     "amount":100.00,"currency":"KES","reference":"invoice-1",
                     "payoutId":"%s","quotedCustomerCharges":5.00,"quotedMerchantCharges":2.00,
                     "type":"CHARGEBACK"}
                    """.formatted(UUID.randomUUID());

            mvc.perform(post("/payout").principal(authentication(12L))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest());
        }

        @Test
        void disabledProviderIsReportedAsServiceUnavailableDespiteTheGlobalHandler() throws Exception {
            when(lookups.getPayout(any(), any())).thenThrow(new ProviderDisabledException("IM_KE"));
            var mvc = MockMvcBuilders.standaloneSetup(controller)
                    .setControllerAdvice(new GlobalExceptionHandler(), new PayoutRequestExceptionHandler())
                    .build();

            mvc.perform(get("/payout/{id}", UUID.randomUUID()).principal(authentication(1001L)))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.detail").value(
                            "payout provider is temporarily unavailable; retry later with the same merchantTransactionId"));
        }
    }

    @Nested
    @DisplayName("A Finance system caller, authenticated by token alone, is served the create and quote routes with no organisation; reads stay closed to it except a system merchant payout by id")
    class SystemCaller {
        private final FinanceSystemAuthentication finance = new FinanceSystemAuthentication();

        @Test
        void quoteIsCalledWithNoOrganisation() throws Exception {
            CreatePayoutRequest request = quotedRequest();
            request.setApplySystemCharges(false);
            request.setServiceCode(null);

            mvc().perform(post("/payout/quote").principal(finance)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(request)))
                    .andExpect(status().isOk());
            verify(service).quote(eq(null), any());
        }

        @Test
        void createIsCalledWithNoOrganisation() throws Exception {
            CreatePayoutRequest request = quotedRequest();
            request.setApplySystemCharges(false);
            request.setServiceCode(null);
            when(service.create(eq(null), any())).thenReturn(
                    new PayoutRequestResponse(UUID.randomUUID(), "merchant-1", PayoutStatus.PENDING));

            mvc().perform(post("/payout").principal(finance)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(request)))
                    .andExpect(status().isAccepted());
            verify(service).create(eq(null), any());
        }

        @Test
        void aPlatformPaymentWithNoMerchantHeadersIsQuotedAndCreatedAsTheSystemMerchant() throws Exception {
            String body = """
                    {"merchantTransactionId":"platform_payment:7","payoutAccountIdentifier":"700333",
                     "method":"pesalink","recipientIdentifier":"0123456789","recipientName":"Acme Ltd",
                     "bankCode":"68","amount":1000,"currency":"KES","reference":"INV-7",
                     "type":"PLATFORM_PAYMENT","applySystemCharges":false,"applyProviderCharges":true,
                     "payoutId":"%s","quotedCustomerCharges":0,"quotedMerchantCharges":15.00}
                    """.formatted(UUID.randomUUID());
            when(service.create(eq(null), any())).thenReturn(
                    new PayoutRequestResponse(UUID.randomUUID(), "platform_payment:7", PayoutStatus.PENDING));

            mvc().perform(post("/payout/quote").principal(finance)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk());
            mvc().perform(post("/payout").principal(finance)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isAccepted());

            ArgumentCaptor<CreatePayoutRequest> captured = ArgumentCaptor.forClass(CreatePayoutRequest.class);
            verify(service).quote(eq(null), captured.capture());
            assertThat(captured.getValue().getType()).isEqualTo(PayoutType.PLATFORM_PAYMENT);
            assertThat(captured.getValue().getBankCode()).isEqualTo("68");
            verify(service).create(eq(null), any());
        }

        @Test
        void readingASystemMerchantPayoutIsServedWithNoOrganisation() throws Exception {
            UUID payoutId = UUID.randomUUID();
            PayoutSummaryResponse summary = new PayoutSummaryResponse(payoutId, "refund_hold:41", PayoutStatus.PENDING,
                    null, null, null, null, "REFUND", null, null, null, null, new BigDecimal("100.00"), "KES",
                    BigDecimal.ZERO, BigDecimal.ZERO, null, null);
            when(lookups.getSystemPayout(payoutId)).thenReturn(summary);

            mvc().perform(get("/payout/{id}", payoutId).principal(finance))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.payoutId").value(payoutId.toString()));
            verify(lookups).getSystemPayout(payoutId);
            verify(lookups, never()).getPayout(any(), any());
        }

        @Test
        void readingAnotherMerchantsPayoutIsStillForbidden() throws Exception {
            UUID payoutId = UUID.randomUUID();
            when(lookups.getSystemPayout(payoutId)).thenThrow(
                    new ResponseStatusException(HttpStatus.FORBIDDEN, "merchant organisation claim required"));

            mvc().perform(get("/payout/{id}", payoutId).principal(finance))
                    .andExpect(status().isForbidden());
        }

        @Test
        void otherReadsAreStillForbidden() throws Exception {
            mvc().perform(get("/payout/{id}/attempts", UUID.randomUUID()).principal(finance))
                    .andExpect(status().isForbidden());
            mvc().perform(get("/payout").principal(finance))
                    .andExpect(status().isForbidden());
            verifyNoInteractions(lookups);
        }
    }

    @Nested
    @DisplayName("A merchant caller's missing service code is refused by the service, which knows whether the caller is a merchant")
    class MerchantCaller {
        @Test
        void aMissingServiceCodeIsLeftToTheServiceToRefuse() throws Exception {
            CreatePayoutRequest request = quotedRequest();
            request.setServiceCode(null);
            when(service.quote(eq(12L), any())).thenThrow(
                    new ResponseStatusException(HttpStatus.BAD_REQUEST, "serviceCode is required"));

            mvc().perform(post("/payout/quote").principal(authentication(12L))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(request)))
                    .andExpect(status().isBadRequest());
            verify(service).quote(eq(12L), any());
        }
    }
}
