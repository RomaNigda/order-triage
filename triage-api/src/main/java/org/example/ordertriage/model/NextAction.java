package org.example.ordertriage.model;

public enum NextAction {
    CONTACT_CARRIER,
    REQUEST_ORDER_ID,
    VERIFY_ORDER_ID,
    SHARE_EXPECTED_DATE,
    CHECK_FULFILLMENT,
    CLARIFY_ORDER_ID,
    REVIEW_MANUALLY
}
