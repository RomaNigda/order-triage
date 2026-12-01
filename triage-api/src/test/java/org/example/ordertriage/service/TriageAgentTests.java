package org.example.ordertriage.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeoutException;

import org.example.ordertriage.exception.DependencyUnavailableException;
import org.example.ordertriage.model.DeliveryEvidence;
import org.example.ordertriage.model.TriageCategory;
import org.example.ordertriage.trace.TriageTrace;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TriageAgentTests {

    private final JsonMapper mapper = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
            .build();
    private final TriageTrace trace = new TriageTrace();
    private final OllamaTriageModel model = mock(OllamaTriageModel.class);
    private final McpDeliveryLookup tools = mock(McpDeliveryLookup.class);
    private final DeliveryRules rules = new DeliveryRules(Clock.fixed(
            Instant.parse("2026-11-30T10:00:00Z"), ZoneId.of("Europe/Kyiv")));
    private final ModelDecisionSchema schema = new ModelDecisionSchema(mapper);
    private final TriageAgent agent = new TriageAgent(model, tools, rules, schema, mapper, Duration.ofSeconds(5));

    @AfterEach
    void shutdown() {
        agent.shutdown();
    }

    @Test
    void executesModelProposalsInOrderAndUsesTheConfirmedFacts() {
        arrangeDelayedShipment();
        when(model.decide(anyList(), anyMap())).thenReturn(reply(
                "{\"category\":\"DELIVERY_DELAYED\",\"nextAction\":\"CONTACT_CARRIER\"}"));

        var decision = agent.triage("1042", trace);

        assertThat(decision.category()).isEqualTo(TriageCategory.DELIVERY_DELAYED);
        assertThat(decision.reason()).contains("29.11.2026");
        var calls = inOrder(tools);
        calls.verify(tools).describeTools();
        calls.verify(tools).getOrder("1042", trace);
        calls.verify(tools).getShipment("S-2000", trace);
        calls.verifyNoMoreInteractions();
        verify(model).chooseTool(argThat(messages -> messages.getLast() instanceof ToolResponseMessage response
                && response.getResponses().getFirst().responseData().contains("S-2000")), anyList());
        verify(model).decide(argThat(messages -> mapper.readTree(messages.getLast().getText())
                .path("promisedDatePassed").booleanValue()), anyMap());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"orderId\":\"9999\"}", "{\"orderId\":1042}", "{\"orderId\":\"1042\",\"other\":true}",
            "{\"orderId\":\"1042\",\"orderId\":\"9999\"}", "{\"orderId\":\"1042\"} {}", "{malformed"
    })
    void refusesInvalidOrderArguments(String arguments) {
        when(model.chooseTool(anyList(), anyList())).thenReturn(proposal("get_order", arguments));

        assertThat(agent.triage("1042", trace).category()).isEqualTo(TriageCategory.REVIEW_REQUIRED);
        verify(tools, never()).getOrder(anyString(), eq(trace));
        verify(tools, never()).getShipment(anyString(), eq(trace));
        verify(model, never()).decide(anyList(), anyMap());
    }

    @Test
    void refusesBatchOfToolsBeforeAnyLookup() {
        when(model.chooseTool(anyList(), anyList())).thenReturn(AssistantMessage.builder().toolCalls(List.of(
                toolCall("get_order", "{\"orderId\":\"1042\"}"),
                toolCall("get_shipment", "{\"shipmentId\":\"S-2000\"}"))).build());

        assertThat(agent.triage("1042", trace).category()).isEqualTo(TriageCategory.REVIEW_REQUIRED);
        verify(tools, never()).getOrder(anyString(), eq(trace));
        verify(tools, never()).getShipment(anyString(), eq(trace));
    }

    @Test
    void sendsToReviewWhenModelSkipsOrderLookup() {
        when(model.chooseTool(anyList(), anyList())).thenReturn(reply(
                "{\"category\":\"DELIVERY_DELAYED\",\"nextAction\":\"CONTACT_CARRIER\"}"));

        assertThat(agent.triage("1042", trace).category()).isEqualTo(TriageCategory.REVIEW_REQUIRED);
        verify(tools, never()).getOrder(anyString(), eq(trace));
        verify(model, never()).decide(anyList(), anyMap());
    }

    @Test
    void refusesShipmentNotReturnedByTheOrderTool() {
        arrangeOrder();
        when(model.chooseTool(anyList(), anyList())).thenReturn(
                proposal("get_order", "{\"orderId\":\"1042\"}"),
                proposal("get_shipment", "{\"shipmentId\":\"S-1042\"}"));

        assertThat(agent.triage("1042", trace).category()).isEqualTo(TriageCategory.REVIEW_REQUIRED);
        verify(tools, never()).getShipment(anyString(), eq(trace));
    }

    @Test
    void looksUpTheExactOrderIdIncludingLeadingZeros() {
        String identifier = "{\"orderId\":\"01042\"}";
        when(model.chooseTool(anyList(), anyList())).thenReturn(proposal("get_order", identifier));
        when(tools.getOrder("01042", trace)).thenReturn(new McpDeliveryLookup.OrderResult(
                mapper.readTree("{\"lookupStatus\":\"NOT_FOUND\",\"orderId\":\"01042\"}"), null,
                DeliveryEvidence.Order.NOT_FOUND));
        when(model.decide(anyList(), anyMap())).thenReturn(reply(
                "{\"category\":\"ORDER_NOT_FOUND\",\"nextAction\":\"VERIFY_ORDER_ID\"}"));

        assertThat(agent.triage("01042", trace).category()).isEqualTo(TriageCategory.ORDER_NOT_FOUND);
        verify(model).chooseTool(argThat(messages -> messages.getLast().getText().equals(identifier)), anyList());
        verify(tools).getOrder("01042", trace);
        verify(tools, never()).getShipment(anyString(), eq(trace));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"category\":\"IN_TRANSIT\",\"nextAction\":\"SHARE_EXPECTED_DATE\"}",
            "{\"category\":\"DELIVERY_DELAYED\",\"nextAction\":\"VERIFY_ORDER_ID\"}",
            "not JSON"
    })
    void sendsToReviewWhenModelDecisionConflictsWithFactsOrSchema(String response) {
        arrangeDelayedShipment();
        when(model.decide(anyList(), anyMap())).thenReturn(reply(response));

        assertThat(agent.triage("1042", trace).category()).isEqualTo(TriageCategory.REVIEW_REQUIRED);
    }

    @Test
    void mapsExhaustedTimeBudgetToDependencyFailure() {
        when(model.chooseTool(anyList(), anyList())).thenAnswer(invocation -> {
            new CountDownLatch(1).await();
            return proposal("get_order", "{\"orderId\":\"1042\"}");
        });
        var shortLivedAgent = new TriageAgent(model, tools, rules, schema, mapper, Duration.ofMillis(200));
        try {
            assertThatThrownBy(() -> shortLivedAgent.triage("1042", trace))
                    .isInstanceOf(DependencyUnavailableException.class)
                    .hasCauseInstanceOf(TimeoutException.class);
            verify(tools, never()).getOrder(anyString(), eq(trace));
        }
        finally {
            shortLivedAgent.shutdown();
        }
    }

    private void arrangeOrder() {
        when(tools.getOrder("1042", trace)).thenReturn(new McpDeliveryLookup.OrderResult(
                mapper.readTree("{\"lookupStatus\":\"FOUND\",\"orderId\":\"1042\",\"shipmentId\":\"S-2000\"}"),
                "S-2000", DeliveryEvidence.Order.UNVERIFIED));
    }

    private void arrangeDelayedShipment() {
        arrangeOrder();
        when(model.chooseTool(anyList(), anyList())).thenReturn(
                proposal("get_order", "{\"orderId\":\"1042\"}"),
                proposal("get_shipment", "{\"shipmentId\":\"S-2000\"}"));
        when(tools.getShipment("S-2000", trace)).thenReturn(new McpDeliveryLookup.ShipmentResult(
                mapper.readTree("""
                        {"lookupStatus":"FOUND","shipmentId":"S-2000","status":"IN_TRANSIT",
                         "promisedDeliveryDate":"2026-11-29"}
                        """),
                new DeliveryEvidence.Shipment("IN_TRANSIT", LocalDate.parse("2026-11-29"))));
    }

    private AssistantMessage proposal(String tool, String args) {
        return AssistantMessage.builder().toolCalls(List.of(toolCall(tool, args))).build();
    }

    private AssistantMessage.ToolCall toolCall(String tool, String args) {
        return new AssistantMessage.ToolCall(tool + "-call", "function", tool, args);
    }

    private AssistantMessage reply(String content) {
        return AssistantMessage.builder().content(content).build();
    }
}
