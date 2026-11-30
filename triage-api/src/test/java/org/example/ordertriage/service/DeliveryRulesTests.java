package org.example.ordertriage.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import org.example.ordertriage.model.DeliveryEvidence;
import org.example.ordertriage.model.TriageCategory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class DeliveryRulesTests {

    private static final ZoneId DELIVERY_ZONE = ZoneId.of("Europe/Kyiv");
    private final DeliveryRules rules = new DeliveryRules(
            Clock.fixed(Instant.parse("2026-11-30T10:00:00Z"), DELIVERY_ZONE));

    @ParameterizedTest
    @CsvSource({
            "2026-11-29, DELIVERY_DELAYED",
            "2026-11-30, IN_TRANSIT",
            "2026-12-01, IN_TRANSIT"
    })
    void comparesPromisedDateWithToday(LocalDate promisedDate, TriageCategory category) {
        var result = rules.evaluate(new DeliveryEvidence.Shipment("IN_TRANSIT", promisedDate));
        assertThat(result.category()).isEqualTo(category);
    }

    @Test
    void marksShipmentDelayedAtMidnightInKyiv() {
        LocalDate promisedDate = LocalDate.parse("2026-11-30");
        Instant midnight = promisedDate.plusDays(1).atStartOfDay(DELIVERY_ZONE).toInstant();
        var shipment = new DeliveryEvidence.Shipment("IN_TRANSIT", promisedDate);
        var beforeMidnight = new DeliveryRules(Clock.fixed(midnight.minusNanos(1), DELIVERY_ZONE));
        var atMidnight = new DeliveryRules(Clock.fixed(midnight, DELIVERY_ZONE));

        assertThat(beforeMidnight.evaluate(shipment).category()).isEqualTo(TriageCategory.IN_TRANSIT);
        assertThat(atMidnight.evaluate(shipment).category()).isEqualTo(TriageCategory.DELIVERY_DELAYED);
    }

    @ParameterizedTest
    @CsvSource({
            "NOT_FOUND, ORDER_NOT_FOUND",
            "WITHOUT_SHIPMENT, NO_SHIPMENT",
            "UNVERIFIED, REVIEW_REQUIRED"
    })
    void distinguishesOrderLookupResults(DeliveryEvidence.Order evidence, TriageCategory category) {
        assertThat(rules.evaluate(evidence).category()).isEqualTo(category);
    }

    @Test
    void requiresKnownShipmentStatusAndPromisedDate() {
        var unknownStatus = new DeliveryEvidence.Shipment("DELIVERED", LocalDate.parse("2026-11-29"));
        var unknownDate = new DeliveryEvidence.Shipment("IN_TRANSIT", null);

        assertThat(rules.evaluate(unknownStatus).category()).isEqualTo(TriageCategory.REVIEW_REQUIRED);
        assertThat(rules.evaluate(unknownDate).category()).isEqualTo(TriageCategory.REVIEW_REQUIRED);
    }
}
