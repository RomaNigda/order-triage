package org.example.ordertriage.model;

import java.time.LocalDate;

public sealed interface DeliveryEvidence {

    enum Order implements DeliveryEvidence {
        UNVERIFIED,
        NOT_FOUND,
        WITHOUT_SHIPMENT
    }

    record Shipment(String status, LocalDate promisedDeliveryDate) implements DeliveryEvidence {
    }
}
