package com.stride.payout.finance;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stride.payout.model.Merchant;
import com.stride.payout.model.Payout;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.PayoutRepository;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

class HttpFinanceReservationClientTest {
    @Test
    void aGatewayTimeoutLeavesTheHoldUncertainButAnErrorReplyDoesNot() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int[] status = {504};
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(status[0], -1);
            exchange.close();
        });
        server.start();
        try {
            var client = client("http://127.0.0.1:" + server.getAddress().getPort());
            assertThatThrownBy(() -> client.reserve(5L)).isInstanceOf(FinanceHoldUncertainException.class);
            status[0] = 422;
            assertThatThrownBy(() -> client.reserve(5L)).isNotInstanceOf(FinanceHoldUncertainException.class);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void aRefusedConnectionIsDefinite() {
        assertThatThrownBy(() -> client("http://127.0.0.1:1").reserve(5L))
                .isNotInstanceOf(FinanceHoldUncertainException.class);
    }

    @Test
    void anUnknownHostIsDefinite() {
        assertThatThrownBy(() -> client("http://finance.invalid").reserve(5L))
                .isNotInstanceOf(FinanceHoldUncertainException.class);
    }

    private HttpFinanceReservationClient client(String baseUrl) {
        var payouts = mock(PayoutRepository.class);
        var merchants = mock(MerchantRepository.class);
        var payout = new Payout();
        payout.setMerchantId(1L);
        payout.setAmount(BigDecimal.TEN);
        payout.setMerchantCharges(BigDecimal.ZERO);
        var merchant = new Merchant();
        merchant.setOrganisationId(1001L);
        when(payouts.findById(5L)).thenReturn(Optional.of(payout));
        when(merchants.findById(1L)).thenReturn(Optional.of(merchant));
        return new HttpFinanceReservationClient(payouts, merchants, RestClient.builder(), baseUrl, "token");
    }
}
