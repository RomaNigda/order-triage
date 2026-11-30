package org.example.ordertriage.service;

import org.example.ordertriage.model.NextAction;
import org.example.ordertriage.model.TriageCategory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class ModelDecisionSchemaTests {

    private final ModelDecisionSchema schema = new ModelDecisionSchema(JsonMapper.builder().build());

    @Test
    void acceptsAValidCategoryAndActionPair() {
        assertThat(schema.parse("""
                {"category":"DELIVERY_DELAYED","nextAction":"CONTACT_CARRIER"}
                """)).contains(new ModelDecisionSchema.Decision(TriageCategory.DELIVERY_DELAYED, NextAction.CONTACT_CARRIER));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "{\"category\":\"DELIVERY_DELAYED\"}",
            "{\"category\":\"DELIVERY_DELAYED\",\"nextAction\":\"VERIFY_ORDER_ID\"}",
            "{\"category\":\"UNKNOWN\",\"nextAction\":\"CONTACT_CARRIER\"}",
            "{\"category\":\"DELIVERY_DELAYED\",\"nextAction\":\"CONTACT_CARRIER\",\"reason\":\"invented\"}",
            "{\"category\":\"IN_TRANSIT\",\"category\":\"DELIVERY_DELAYED\",\"nextAction\":\"CONTACT_CARRIER\"}",
            "{\"category\":\"DELIVERY_DELAYED\",\"nextAction\":\"CONTACT_CARRIER\"} {}",
            "This shipment is delayed."
    })
    void rejectsInvalidModelOutput(String text) {
        assertThat(schema.parse(text)).isEmpty();
    }
}
