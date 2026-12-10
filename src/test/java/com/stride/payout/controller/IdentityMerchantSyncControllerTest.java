package com.stride.payout.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.stride.payout.dto.MerchantIdentitySyncRequest;
import com.stride.payout.service.MerchantSyncService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class IdentityMerchantSyncControllerTest {
    private final MerchantSyncService merchantSyncService = mock(MerchantSyncService.class);
    private final IdentityMerchantSyncController controller =
            new IdentityMerchantSyncController(merchantSyncService);

    @Test
    void syncUpsertsSnapshotAndReturnsNoContent() {
        MerchantIdentitySyncRequest request = new MerchantIdentitySyncRequest();
        request.setTradingName("Acme");
        request.setEmail("acme@example.com");
        request.setCountryCode("KE");
        request.setCurrencyCode("KES");
        request.setIdentityStatus("ACTIVE");

        var response = controller.sync(99L, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(response.getBody()).isNull();
        verify(merchantSyncService).sync(99L, request);
    }
}
