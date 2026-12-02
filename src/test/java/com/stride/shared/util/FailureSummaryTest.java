package com.stride.shared.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpServerErrorException;

class FailureSummaryTest {

    @Test
    void keepsTheMessageAndLocationOfOurOwnFailures() {
        var failure = new IllegalStateException("Finance reserve token is not configured");

        assertThat(FailureSummary.of(failure))
                .contains("IllegalStateException", "Finance reserve token is not configured",
                        "FailureSummaryTest.keepsTheMessageAndLocationOfOurOwnFailures:");
    }

    @Test
    void hidesMessagesWrittenByLibrariesBecauseTheyCanEchoCustomerData() {
        Throwable failure = catchThrowable(() -> Integer.parseInt("254712345678x"));

        assertThat(FailureSummary.of(failure))
                .contains("NumberFormatException")
                .doesNotContain("254712345678");
    }

    @Test
    void reportsTheHttpStatusAndRootCauseOfAWrappedFailure() {
        var http = HttpServerErrorException.create(HttpStatus.BAD_GATEWAY, "upstream said 254712345678",
                null, null, null);

        assertThat(FailureSummary.of(new RuntimeException("wrapper", http)))
                .contains("RuntimeException", "BadGateway", "httpStatus=502")
                .doesNotContain("254712345678");
    }

    @Test
    void saysSoWhenThereIsNoFailure() {
        assertThat(FailureSummary.of(null)).isEqualTo("none");
    }
}
