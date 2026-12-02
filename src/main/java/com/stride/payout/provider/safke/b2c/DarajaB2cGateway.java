package com.stride.payout.provider.safke.b2c;

/**
 * Sends one B2C request using the resolved shortcode credentials. Implementations distinguish
 * failures before provider contact from a transport failure after submission may have started,
 * because the latter must not trigger an automatic second payout.
 */
public interface DarajaB2cGateway {
    DarajaB2cAck submit(DarajaB2cRequest request, DarajaB2cAccount account)
            throws DarajaTransportException;
}
