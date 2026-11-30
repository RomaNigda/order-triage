package org.example.ordertriage.mcp.model;

import java.time.Instant;
import java.time.LocalDate;

public record Shipment(String shipmentId, String status, LocalDate promisedDeliveryDate, CarrierEvent lastEvent) {

    public record CarrierEvent(String type, Instant occurredAt) {
    }
}
