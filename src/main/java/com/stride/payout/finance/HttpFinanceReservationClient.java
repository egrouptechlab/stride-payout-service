package com.stride.payout.finance;

import com.stride.payout.model.Payout;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.PayoutRepository;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.SimpleClientHttpRequestFactory;

@Component
public class HttpFinanceReservationClient implements FinanceReservationClient {
    private final PayoutRepository payouts;
    private final MerchantRepository merchants;
    private final RestClient client;
    private final String token;
    public HttpFinanceReservationClient(PayoutRepository payouts, MerchantRepository merchants,
            RestClient.Builder builder, @Value("${app.finance.base-url:http://localhost:8086}") String baseUrl,
            @Value("${app.finance.api-token:}") String token) {
        this.payouts = payouts;
        this.merchants = merchants;
        var requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(3_000);
        requests.setReadTimeout(5_000);
        this.client = builder.baseUrl(baseUrl).requestFactory(requests).build();
        this.token = token;
    }
    @Override public void reserve(Long payoutId) {
        if (token.isBlank()) throw new IllegalStateException("Finance reserve token is not configured");
        Payout payout = payouts.findById(payoutId).orElseThrow();
        Long org = merchants.findById(payout.getMerchantId()).orElseThrow().getOrganisationId();
        BigDecimal total = payout.getAmount().add(payout.getMerchantCharges());
        HoldResponse response = client.post().uri("/api/v1/holds")
                .header("X-Finance-Token", token).contentType(MediaType.APPLICATION_JSON)
                .body(new ReserveRequest(payout.getPublicId(), payout.getMerchantId(), org,
                        payout.getPayoutAccountId(), total, payout.getCurrency()))
                .retrieve().body(HoldResponse.class);
        if (response == null || !"ACTIVE".equals(response.status()))
            throw new IllegalStateException("Finance did not confirm an active payout hold");
    }
    private record ReserveRequest(UUID payoutId, Long merchantId, Long organisationId,
                                  Long payoutAccountId, BigDecimal amount, String currency) {}
    private record HoldResponse(long holdId, String status) {}
}
