package com.stride.payout.provider.safke.reversal;

import com.stride.payout.provider.safke.b2c.DarajaB2cAccount;
import com.stride.payout.provider.safke.b2c.DarajaB2cAck;
import com.stride.payout.provider.safke.b2c.DarajaTransportException;

/**
 * Sends one TransactionReversal request using the resolved shortcode credentials. Implementations
 * distinguish failures before provider contact from a transport failure after submission may have
 * started, because the latter must not trigger an automatic second reversal.
 */
public interface DarajaReversalGateway {
    DarajaB2cAck submit(DarajaReversalRequest request, DarajaB2cAccount account)
            throws DarajaTransportException;
}
