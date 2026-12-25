package com.stride.payout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.stride.payout.enums.MerchantServiceStatus;
import com.stride.payout.model.Merchant;
import com.stride.payout.model.MerchantService;
import com.stride.payout.repository.MerchantRepository;
import com.stride.payout.repository.MerchantServiceRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * The startup check reports, at ERROR, a platform merchant that is missing or lacks an ACTIVE
 * REVERSAL, REFUND or PLATFORM_PAYMENT service, and stays quiet while platform merchant creation is off.
 */
class PlatformMerchantCheckTest {
    private final MerchantRepository merchants = mock(MerchantRepository.class);
    private final MerchantServiceRepository services = mock(MerchantServiceRepository.class);
    private final PlatformMerchantCheck check = new PlatformMerchantCheck(merchants, services);
    private Logger logger;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void captureLogs() {
        logger = (Logger) LoggerFactory.getLogger(PlatformMerchantCheck.class);
        logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        ReflectionTestUtils.setField(check, "platformMerchantCreationEnabled", true);
    }

    @AfterEach
    void detachLogs() {
        logger.detachAppender(logs);
    }

    private void platformMerchantWith(String... activeCodes) {
        Merchant platformMerchant = new Merchant();
        platformMerchant.setId(1L);
        platformMerchant.setSystem(true);
        when(merchants.findBySystemTrue()).thenReturn(Optional.of(platformMerchant));
        for (String code : PlatformMerchantCheck.REQUIRED_SERVICE_CODES) {
            when(services.findByMerchantIdAndServiceCode(1L, code)).thenReturn(Optional.empty());
        }
        for (String code : activeCodes) {
            when(services.findByMerchantIdAndServiceCode(1L, code)).thenReturn(Optional.of(service(MerchantServiceStatus.ACTIVE)));
        }
    }

    private MerchantService service(MerchantServiceStatus status) {
        MerchantService service = new MerchantService();
        service.setStatus(status);
        return service;
    }

    private List<String> errors() {
        return logs.list.stream().filter(e -> e.getLevel() == Level.ERROR).map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Test
    void allThreeActiveServicesLogNothing() {
        platformMerchantWith("REVERSAL", "REFUND", "PLATFORM_PAYMENT");

        check.checkPlatformMerchant();

        assertThat(errors()).isEmpty();
    }

    @Test
    void aMissingReversalServiceIsReportedByCode() {
        platformMerchantWith("REFUND", "PLATFORM_PAYMENT");

        check.checkPlatformMerchant();

        assertThat(errors()).singleElement().asString().contains("[REVERSAL]").contains("merchantId=1");
    }

    @Test
    void aSuspendedServiceCountsAsUnusable() {
        platformMerchantWith("REVERSAL", "PLATFORM_PAYMENT");
        when(services.findByMerchantIdAndServiceCode(1L, "REFUND"))
                .thenReturn(Optional.of(service(MerchantServiceStatus.SUSPENDED)));

        check.checkPlatformMerchant();

        assertThat(errors()).singleElement().asString().contains("[REFUND]");
    }

    @Test
    void noPlatformMerchantIsReported() {
        when(merchants.findBySystemTrue()).thenReturn(Optional.empty());

        check.checkPlatformMerchant();

        assertThat(errors()).singleElement().asString().contains("No merchant is flagged is_system");
        verifyNoInteractions(services);
    }

    @Test
    void nothingIsCheckedWhilePlatformMerchantCreationIsOff() {
        ReflectionTestUtils.setField(check, "platformMerchantCreationEnabled", false);

        check.checkPlatformMerchant();

        assertThat(errors()).isEmpty();
        verifyNoInteractions(merchants, services);
    }
}
