package com.stride.platform.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stride.payout.enums.ChargeCategory;
import com.stride.payout.model.ChargeType;
import com.stride.payout.model.FeePlan;
import com.stride.payout.model.PaymentProvider;
import com.stride.payout.model.ProviderTariff;
import com.stride.payout.repository.ChargeTypeRepository;
import com.stride.payout.repository.FeePlanRepository;
import com.stride.payout.repository.PaymentProviderRepository;
import com.stride.payout.repository.ProviderTariffRepository;
import com.stride.platform.mapper.ProviderTariffMapper;
import com.stride.platform.service.ProviderTariffConfigService;
import com.stride.shared.advice.GlobalExceptionHandler;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** The dashboard's {@code /config/provider-tariffs} routes, over the real service and an in-memory store. */
class ProviderTariffConfigControllerTest {
    private final ProviderTariffRepository tariffs = mock(ProviderTariffRepository.class);
    private final PaymentProviderRepository providers = mock(PaymentProviderRepository.class);
    private final ChargeTypeRepository chargeTypes = mock(ChargeTypeRepository.class);
    private final FeePlanRepository feePlans = mock(FeePlanRepository.class);
    private final List<ProviderTariff> stored = new ArrayList<>();

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ProviderTariffConfigController(
                    new ProviderTariffConfigService(tariffs, providers, chargeTypes, feePlans,
                            new ProviderTariffMapper())))
            .setControllerAdvice(new GlobalExceptionHandler()).build();

    @BeforeEach
    void inMemoryStoreWithKnownReferences() {
        when(tariffs.save(any())).thenAnswer(call -> {
            ProviderTariff tariff = call.getArgument(0);
            if (tariff.getId() == null) {
                tariff.setId(stored.size() + 1L);
                stored.add(tariff);
            }
            return tariff;
        });
        when(tariffs.findAll()).thenReturn(stored);
        when(tariffs.findByPaymentProviderIdAndPayoutTypeAndStatus(any(), any(), any())).thenAnswer(call ->
                stored.stream().filter(tariff -> tariff.getPaymentProviderId().equals(call.getArgument(0))
                        && tariff.getPayoutType() == call.getArgument(1)
                        && tariff.getStatus().equals(call.getArgument(2))).toList());
        when(tariffs.findById(any())).thenAnswer(call -> stored.stream()
                .filter(tariff -> tariff.getId().equals(call.getArgument(0))).findFirst());
        PaymentProvider provider = new PaymentProvider();
        provider.setId(1L);
        when(providers.findById(1L)).thenReturn(Optional.of(provider));
        ChargeType providerFee = new ChargeType();
        providerFee.setId(30L);
        providerFee.setCategory(ChargeCategory.PROVIDER);
        when(chargeTypes.findById(30L)).thenReturn(Optional.of(providerFee));
        ChargeType revenue = new ChargeType();
        revenue.setId(31L);
        revenue.setCategory(ChargeCategory.REVENUE);
        when(chargeTypes.findById(31L)).thenReturn(Optional.of(revenue));
        when(feePlans.findById(40L)).thenReturn(Optional.of(new FeePlan()));
    }

    private static String body(long chargeTypeId, String from, String to) {
        return """
                {"paymentProviderId":1,"payoutType":"REFUND","chargeTypeId":%d,"feePlanId":40,
                 "effectiveFrom":"%s","effectiveTo":%s}
                """.formatted(chargeTypeId, from, to == null ? "null" : "\"" + to + "\"");
    }

    @Nested
    @DisplayName("A tariff is created ACTIVE and listed; an invalid window or a non-PROVIDER charge type is refused")
    class CreateAndList {
        @Test
        void createAndListRoundTrip() throws Exception {
            mvc.perform(post("/config/provider-tariffs").contentType(MediaType.APPLICATION_JSON)
                            .content(body(30L, "2026-12-01T00:00:00", null)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.payload.id").value(1))
                    .andExpect(jsonPath("$.payload.status").value("ACTIVE"));

            mvc.perform(get("/config/provider-tariffs"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.payload[0].payoutType").value("REFUND"))
                    .andExpect(jsonPath("$.payload[0].chargeTypeId").value(30))
                    .andExpect(jsonPath("$.payload[0].feePlanId").value(40));
        }

        @Test
        void effectiveToBeforeEffectiveFromIsBadRequest() throws Exception {
            mvc.perform(post("/config/provider-tariffs").contentType(MediaType.APPLICATION_JSON)
                            .content(body(30L, "2026-12-01T00:00:00", "2026-11-01T00:00:00")))
                    .andExpect(status().isBadRequest());
        }

        @Test
        void aChargeTypeThatIsNotCategoryProviderIsBadRequest() throws Exception {
            mvc.perform(post("/config/provider-tariffs").contentType(MediaType.APPLICATION_JSON)
                            .content(body(31L, "2026-12-01T00:00:00", null)))
                    .andExpect(status().isBadRequest());
        }
    }

    @Nested
    @DisplayName("A tariff's plan and window can be changed, and a tariff can be deactivated")
    class UpdateAndDeactivate {
        @Test
        void updateChangesTheWindowAndDeactivateTurnsItOff() throws Exception {
            mvc.perform(post("/config/provider-tariffs").contentType(MediaType.APPLICATION_JSON)
                    .content(body(30L, "2026-12-01T00:00:00", null)));

            mvc.perform(patch("/config/provider-tariffs/1").contentType(MediaType.APPLICATION_JSON)
                            .content(body(30L, "2026-12-01T00:00:00", "2027-01-01T00:00:00")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.payload.effectiveTo[0]").value(2027));

            mvc.perform(post("/config/provider-tariffs/1/deactivate"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.payload.status").value("INACTIVE"));
        }

        @Test
        void unknownTariffIsNotFound() throws Exception {
            mvc.perform(post("/config/provider-tariffs/9/deactivate")).andExpect(status().isNotFound());
        }
    }

    @Nested
    @DisplayName("Two ACTIVE tariffs of one provider and send type may not overlap; touching periods and INACTIVE rows are fine")
    class Overlap {
        private void create(String from, String to) throws Exception {
            mvc.perform(post("/config/provider-tariffs").contentType(MediaType.APPLICATION_JSON)
                    .content(body(30L, from, to))).andExpect(status().isOk());
        }

        @Test
        void overlappingCreateIsConflict() throws Exception {
            create("2026-12-01T00:00:00", "2027-01-01T00:00:00");

            mvc.perform(post("/config/provider-tariffs").contentType(MediaType.APPLICATION_JSON)
                            .content(body(30L, "2026-12-15T00:00:00", null)))
                    .andExpect(status().isConflict());
        }

        @Test
        void anOpenEndedRowOverlapsEveryLaterPeriod() throws Exception {
            create("2026-12-01T00:00:00", null);

            mvc.perform(post("/config/provider-tariffs").contentType(MediaType.APPLICATION_JSON)
                            .content(body(30L, "2030-01-01T00:00:00", "2031-01-01T00:00:00")))
                    .andExpect(status().isConflict());
        }

        @Test
        void adjacentPeriodsAreAllowed() throws Exception {
            create("2026-12-01T00:00:00", "2027-01-01T00:00:00");

            mvc.perform(post("/config/provider-tariffs").contentType(MediaType.APPLICATION_JSON)
                            .content(body(30L, "2027-01-01T00:00:00", null)))
                    .andExpect(status().isOk());
        }

        @Test
        void anInactiveRowDoesNotCount() throws Exception {
            create("2026-12-01T00:00:00", null);
            mvc.perform(post("/config/provider-tariffs/1/deactivate")).andExpect(status().isOk());

            mvc.perform(post("/config/provider-tariffs").contentType(MediaType.APPLICATION_JSON)
                            .content(body(30L, "2026-12-15T00:00:00", null)))
                    .andExpect(status().isOk());
        }

        @Test
        void updatingARowIntoAnotherRowsPeriodIsConflictButIgnoresItself() throws Exception {
            create("2026-12-01T00:00:00", "2027-01-01T00:00:00");
            create("2027-01-01T00:00:00", null);

            mvc.perform(patch("/config/provider-tariffs/1").contentType(MediaType.APPLICATION_JSON)
                            .content(body(30L, "2026-12-01T00:00:00", "2027-02-01T00:00:00")))
                    .andExpect(status().isConflict());
            mvc.perform(patch("/config/provider-tariffs/1").contentType(MediaType.APPLICATION_JSON)
                            .content(body(30L, "2026-11-01T00:00:00", "2027-01-01T00:00:00")))
                    .andExpect(status().isOk());
        }
    }
}
