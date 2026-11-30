package org.example.ordertriage.service;

import org.example.ordertriage.model.DeliveryEvidence;

@FunctionalInterface
public interface DeliveryLookup {

    DeliveryEvidence lookup(String orderId);
}
