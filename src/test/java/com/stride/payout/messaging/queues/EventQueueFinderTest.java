package com.stride.payout.messaging.queues;

import static org.assertj.core.api.Assertions.assertThat;

import com.stride.payout.messaging.config.RabbitQueueConfig;
import com.stride.payout.messaging.config.RabbitExchangeSettings;
import com.stride.payout.messaging.config.RabbitQueueSettings;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("EventQueueFinder")
class EventQueueFinderTest {

    private RabbitQueueConfig propertiesWith(Map<String, RabbitExchangeSettings> exchanges) {
        RabbitQueueConfig properties = new RabbitQueueConfig();
        properties.setExchanges(exchanges);
        return properties;
    }

    private RabbitExchangeSettings exchange(String name, Map<String, RabbitQueueSettings> queues) {
        RabbitExchangeSettings exchangeConfig = new RabbitExchangeSettings();
        exchangeConfig.setName(name);
        exchangeConfig.setQueues(queues);
        return exchangeConfig;
    }

    private RabbitQueueSettings queue(String name, String routingKey, List<String> eventTypes) {
        RabbitQueueSettings queueConfig = new RabbitQueueSettings();
        queueConfig.setName(name);
        queueConfig.setRoutingKey(routingKey);
        queueConfig.setEventTypes(eventTypes);
        return queueConfig;
    }

    @Test
    @DisplayName("finds the source exchange and routing key for payout.requested")
    void findQueueFor_knownEventType_returnsItsDestination() {
        RabbitExchangeSettings collection = exchange("collection", Map.of(
                "payouts", queue("local.collection.payouts.v1", "payout.requested", List.of("payout.requested"))
        ));
        RabbitQueueConfig properties = propertiesWith(Map.of("collection", collection));
        EventQueueFinder finder = new EventQueueFinder(properties);

        assertThat(finder.findQueueFor("payout.requested")).contains(RabbitDestination.builder()
                .exchange("collection")
                .routingKey("payout.requested")
                .build());
    }

    @Test
    @DisplayName("an event type no queue lists comes back empty")
    void findQueueFor_unknownEventType_returnsEmpty() {
        RabbitExchangeSettings collection = exchange("collection", Map.of(
                "payouts", queue("local.collection.payouts.v1", "payout.requested", List.of("payout.requested"))
        ));
        RabbitQueueConfig properties = propertiesWith(Map.of("collection", collection));
        EventQueueFinder finder = new EventQueueFinder(properties);

        assertThat(finder.findQueueFor("unmapped.event")).isEmpty();
    }

    @Test
    @DisplayName("finds a match across multiple owning-service exchanges, not just the first configured")
    void findQueueFor_matchesAcrossMultipleExchanges() {
        RabbitExchangeSettings identity = exchange("identity", Map.of(
                "merchant-features", queue("identity.merchant-features.v1", "merchant.feature.changed",
                        List.of("merchant.feature.changed"))
        ));
        RabbitExchangeSettings collection = exchange("collection", Map.of(
                "payouts", queue("local.collection.payouts.v1", "payout.requested", List.of("payout.requested"))
        ));
        RabbitQueueConfig properties = propertiesWith(Map.of("identity", identity, "collection", collection));
        EventQueueFinder finder = new EventQueueFinder(properties);

        assertThat(finder.findQueueFor("payout.requested"))
                .contains(RabbitDestination.builder()
                        .exchange("collection")
                        .routingKey("payout.requested")
                        .build());
    }
}
