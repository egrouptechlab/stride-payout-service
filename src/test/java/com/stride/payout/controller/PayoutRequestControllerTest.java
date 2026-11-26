package com.stride.payout.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stride.payout.dto.CreatePayoutRequest;
import com.stride.payout.dto.PayoutRequestResponse;
import com.stride.payout.enums.PayoutStatus;
import com.stride.payout.service.PayoutLookupService;
import com.stride.payout.service.PayoutRequestService;
import com.stride.shared.dto.TokenClaims;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

class PayoutRequestControllerTest {
    private final PayoutRequestService service = mock(PayoutRequestService.class);
    private final PayoutLookupService lookups = mock(PayoutLookupService.class);
    private final PayoutRequestController controller = new PayoutRequestController(service, lookups);

    @Test
    void submitsForAuthenticatedOrganisation() {
        CreatePayoutRequest request = new CreatePayoutRequest();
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

    private UsernamePasswordAuthenticationToken authentication(Long organisationId) {
        var authentication = new UsernamePasswordAuthenticationToken("user", null);
        authentication.setDetails(TokenClaims.builder().organisationId(organisationId).build());
        return authentication;
    }
}
