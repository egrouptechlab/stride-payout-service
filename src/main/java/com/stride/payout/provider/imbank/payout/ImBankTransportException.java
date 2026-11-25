package com.stride.payout.provider.imbank.payout;

/** MakePayment was attempted but no readable reply arrived, so funds may have moved. */
class ImBankTransportException extends RuntimeException {
    ImBankTransportException(Throwable cause) {
        super("I&M payment outcome unknown", cause);
    }
}
