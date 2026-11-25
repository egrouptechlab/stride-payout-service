package com.stride.payout.finance;

import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.ResourceAccessException;
import java.util.Set;
import java.net.ConnectException;
import java.net.UnknownHostException;
import lombok.extern.slf4j.Slf4j;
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
@Slf4j
public class HttpFinanceReservationClient implements FinanceReservationClient {
    private static final Set<Integer> TIMEOUT_STATUSES = Set.of(408, 502, 504);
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
        HoldResponse response = requestHold(new ReserveRequest(payout.getPublicId(), payout.getMerchantId(),
                org, payout.getPayoutAccountId(), total, payout.getCurrency()));
        if (response == null || !"ACTIVE".equals(response.status()))
        {
            log.warn("[Finance][ReserveRefused] Finance answered without an ACTIVE hold, so the payout is not "
                    + "sent. Check the merchant funds and the hold in Finance. payoutId={}, holdStatus={}",
                    payoutId, response == null ? null : response.status());
            throw new IllegalStateException("Finance did not confirm an active payout hold");
        }
        log.info("[Finance][Reserved] Finance is holding the funds. payoutId={}, holdId={}",
                payoutId, response.holdId());
    }
    /**
     * A refused connection, an unknown host or an error reply is definite. A lost or timed-out reply, including a
     * gateway timeout, leaves open that Finance still creates the hold.
     */
    private HoldResponse requestHold(ReserveRequest request) {
        try {
            return client.post().uri("/api/v1/holds")
                    .header("X-Finance-Token", token).contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve().body(HoldResponse.class);
        } catch (ResourceAccessException failure) {
            Throwable cause = failure.getMostSpecificCause();
            if (cause instanceof ConnectException || cause instanceof UnknownHostException) throw failure;
            throw new FinanceHoldUncertainException(failure);
        } catch (RestClientResponseException failure) {
            if (TIMEOUT_STATUSES.contains(failure.getStatusCode().value())) {
                throw new FinanceHoldUncertainException(failure);
            }
            throw failure;
        }
    }

    private record ReserveRequest(UUID payoutId, Long merchantId, Long organisationId,
                                  Long payoutAccountId, BigDecimal amount, String currency) {}
    private record HoldResponse(long holdId, String status) {}
}
