package org.example.ordertriage.model;

public enum TriageCategory {
    DELIVERY_DELAYED(NextAction.CONTACT_CARRIER),
    MISSING_ORDER_ID(NextAction.REQUEST_ORDER_ID),
    ORDER_NOT_FOUND(NextAction.VERIFY_ORDER_ID),
    IN_TRANSIT(NextAction.SHARE_EXPECTED_DATE),
    NO_SHIPMENT(NextAction.CHECK_FULFILLMENT),
    AMBIGUOUS_ORDER_ID(NextAction.CLARIFY_ORDER_ID),
    REVIEW_REQUIRED(NextAction.REVIEW_MANUALLY);

    private final NextAction nextAction;

    TriageCategory(NextAction nextAction) {
        this.nextAction = nextAction;
    }

    public NextAction nextAction() {
        return nextAction;
    }
}
