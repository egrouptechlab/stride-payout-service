package com.stride.payout.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stride.payout.advice.PayoutRequestExceptionHandler;
import com.stride.payout.provider.spi.ProviderDisabledException;
import com.stride.payout.service.PayoutLookupService;
import com.stride.payout.service.PayoutRequestService;
import com.stride.shared.advice.GlobalExceptionHandler;
import com.stride.shared.dto.TokenClaims;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class PayoutProviderDisabledResponseTest {
    @Test
    void disabledProviderIsReportedAsServiceUnavailableDespiteTheGlobalHandler() throws Exception {
        var service = mock(PayoutRequestService.class);
        var lookups = mock(PayoutLookupService.class);
        when(lookups.get(any(), any())).thenThrow(new ProviderDisabledException("IM_KE"));
        var claims = mock(TokenClaims.class);
        when(claims.getOrganisationId()).thenReturn(1001L);
        var authentication = new UsernamePasswordAuthenticationToken("1", null, List.of());
        authentication.setDetails(claims);
        var mvc = MockMvcBuilders.standaloneSetup(new PayoutRequestController(service, lookups))
                .setControllerAdvice(new GlobalExceptionHandler(), new PayoutRequestExceptionHandler())
                .build();

        mvc.perform(get("/payouts/{id}", UUID.randomUUID()).principal(authentication))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value(
                        "payout provider is temporarily unavailable; retry later with the same merchantTransactionId"));
    }
}
