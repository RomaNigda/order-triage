package org.example.ordertriage.mcp.repository;

import java.time.Instant;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class DemoOrderRepositoryTests {

    private final DemoOrderRepository repository = new DemoOrderRepository(JsonMapper.builder().build());

    @Test
    void linksDemoOrderToItsShipment() {
        var order = repository.findOrder("1042").orElseThrow();
        var shipment = repository.findShipment(order.shipmentId()).orElseThrow();

        assertThat(shipment.shipmentId()).isEqualTo("S-1042");
        assertThat(shipment.status()).isEqualTo("IN_TRANSIT");
        assertThat(shipment.promisedDeliveryDate()).isEqualTo(LocalDate.parse("2026-11-29"));
        assertThat(shipment.lastEvent().type()).isEqualTo("ARRIVED_AT_HUB");
        assertThat(shipment.lastEvent().occurredAt()).isEqualTo(Instant.parse("2026-11-29T07:00:00Z"));
    }

    @Test
    void distinguishesMissingOrderAndOrderWithoutShipment() {
        assertThat(repository.findOrder("9999")).isEmpty();
        assertThat(repository.findOrder("1044").orElseThrow().shipmentId()).isNull();
        assertThat(repository.findShipment("S-9999")).isEmpty();
    }
}
