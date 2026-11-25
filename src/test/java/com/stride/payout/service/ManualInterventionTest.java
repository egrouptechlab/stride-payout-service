package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;

class ManualInterventionTest {

    @org.junit.jupiter.api.Test
    void anUndeliveredEventSaysThePayoutIsUnaffectedAndHowToResend() {
        Logger logger = (Logger) LoggerFactory.getLogger(ManualIntervention.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            ManualIntervention.reportUndelivered("finance.payout.result.v1", "event-7", "payout-7:SUCCESS");
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list.getFirst().getFormattedMessage())
                .startsWith("[Payout][ManualIntervention]")
                .contains("payout status is unaffected", "Next step:", "eventType=finance.payout.result.v1",
                        "eventId=event-7", "businessKey=payout-7:SUCCESS", "reason=EVENT_UNDELIVERED");
    }

    @ParameterizedTest
    @CsvSource({
            "NOT_SENT, nothing reached the provider",
            "FINANCE_TIMEOUT, hold may or may not exist",
            "OUTCOME_UNKNOWN, money may have moved",
            "STALE_CALL, money may have moved",
            "AMOUNT_MISMATCH, different amount",
            "PROVIDER_DISABLED, switched off",
            "LEGACY_UNSENT, never be sent automatically",
            "SOMETHING_NEW, check the payout"
    })
    void explainsEachReasonAndKeepsTheSearchableFields(String reason, String explanation) {
        Logger logger = (Logger) LoggerFactory.getLogger(ManualIntervention.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            ManualIntervention.report(5L, "IM_KE", "900000000005", reason);
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.getFirst().getFormattedMessage())
                .startsWith("[Payout][ManualIntervention]")
                .contains(explanation, "Next step:", "payoutId=5", "providerCode=IM_KE",
                        "reference=900000000005", "reason=" + reason);
    }
}
