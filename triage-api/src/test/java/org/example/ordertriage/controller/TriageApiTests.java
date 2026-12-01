package org.example.ordertriage.controller;

import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Map;

import io.modelcontextprotocol.modern.McpSchema;
import io.modelcontextprotocol.modern.client.McpSyncClient;
import org.example.ordertriage.trace.TriageTrace;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("demo")
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class TriageApiTests {

    private static final String TRACE_ID = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private OllamaChatModel model;

    @MockitoBean
    private McpSyncClient mcp;

    @ParameterizedTest
    @ValueSource(strings = {
            "Посилка не приїхала. Мій будинок 12.",
            "Код #1234567890123, #1042A і мітка REF#1042."
    })
    void asksForOrderIdWhenMessageHasNoRecognizedNumber(String message) throws Exception {
        sendTicket(message)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketId").value("T-001"))
                .andExpect(jsonPath("$.orderId").value(nullValue()))
                .andExpect(jsonPath("$.category").value("MISSING_ORDER_ID"))
                .andExpect(jsonPath("$.nextAction").value("REQUEST_ORDER_ID"))
                .andExpect(jsonPath("$.traceId").value(matchesPattern(TRACE_ID)));
        verifyNoInteractions(model, mcp);
    }

    @Test
    void asksWhichOrderWhenMessageHasTwoDifferentNumbers() throws Exception {
        sendTicket("Маю #1042 і замовлення 1043.")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(nullValue()))
                .andExpect(jsonPath("$.category").value("AMBIGUOUS_ORDER_ID"))
                .andExpect(jsonPath("$.nextAction").value("CLARIFY_ORDER_ID"));
        verifyNoInteractions(model, mcp);
    }

    @ParameterizedTest
    @CsvSource({
            "2026-11-29, DELIVERY_DELAYED, CONTACT_CARRIER, Обіцяна дата доставки 29.11.2026 минула",
            "2026-11-30, IN_TRANSIT, SHARE_EXPECTED_DATE, Очікувана дата доставки 30.11.2026"
    })
    void returnsDecisionAndReasonBasedOnVerifiedDeliveryDate(
            String promisedDate, String category, String action, String reason) throws Exception {
        stubLinkedShipment(promisedDate, "{\"category\":\"%s\",\"nextAction\":\"%s\"}".formatted(category, action));

        sendTicket("Де замовлення #1042?")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value("1042"))
                .andExpect(jsonPath("$.category").value(category))
                .andExpect(jsonPath("$.nextAction").value(action))
                .andExpect(jsonPath("$.reason").value(containsString(reason)));

        var lookups = inOrder(mcp);
        lookups.verify(mcp).tool("get_order");
        lookups.verify(mcp).tool("get_shipment");
        lookups.verifyNoMoreInteractions();
    }

    @Test
    void returnsNotFoundAndStopsAfterLookingUpTheOrder() throws Exception {
        stubModelAndToolListing();
        stubTool("get_order", "orderId", "9999", Map.of("lookupStatus", "NOT_FOUND", "orderId", "9999"));
        when(model.call(any(Prompt.class))).thenReturn(
                toolProposal("get_order", "{\"orderId\":\"9999\"}"),
                modelResponse(AssistantMessage.builder()
                        .content("{\"category\":\"ORDER_NOT_FOUND\",\"nextAction\":\"VERIFY_ORDER_ID\"}").build()));

        sendTicket("Де замовлення #9999?")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value("9999"))
                .andExpect(jsonPath("$.category").value("ORDER_NOT_FOUND"))
                .andExpect(jsonPath("$.nextAction").value("VERIFY_ORDER_ID"));

        verify(mcp).tool("get_order");
        verify(mcp, never()).tool("get_shipment");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "not JSON",
            "{\"category\":\"IN_TRANSIT\",\"nextAction\":\"SHARE_EXPECTED_DATE\"}"
    })
    void returnsManualReviewWhenTheModelDecisionCannotBeConfirmed(String modelDecision) throws Exception {
        stubLinkedShipment("2026-11-29", modelDecision);

        sendTicket("Де замовлення #1042?")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value("1042"))
                .andExpect(jsonPath("$.category").value("REVIEW_REQUIRED"))
                .andExpect(jsonPath("$.nextAction").value("REVIEW_MANUALLY"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Де #0042?", "ЗАМОВЛЕННЯ 0042 (#0042).", "Де замовлення #0042?"})
    void preservesLeadingZerosAndDeduplicatesRecognizedNumbers(String message) throws Exception {
        stubModelAndToolListing();
        sendTicket(message)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value("0042"))
                .andExpect(jsonPath("$.category").value("REVIEW_REQUIRED"))
                .andExpect(jsonPath("$.nextAction").value("REVIEW_MANUALLY"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"ticketId\":\"T-001\",\"message\":\"   \"}",
            "{\"ticketId\":\"T-001\",\"message\":\"\\u00A0\\uFEFF\"}",
            "{\"ticketId\":\"T-001\"}",
            "{\"ticketId\":12,\"message\":\"Посилка\"}",
            "{\"ticketId\":\"T-001\",\"message\":10}",
            "{\"ticketId\":\"T-001\",\"message\":\"Посилка\",\"orderId\":\"1042\"}",
            "{\"ticketId\":\"T-001\",\"message\":\"Посилка\",\"message\":\"Дублікат\"}",
            "{\"ticketId\":\"T-001\",\"message\":\"Посилка\"} {}",
            "{\"ticketId\":\"T-001\",\"message\":",
            "null"
    })
    void rejectsInvalidJsonAndFields(String body) throws Exception {
        sendJson(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.traceId").value(matchesPattern(TRACE_ID)));
    }

    @Test
    void countsUnicodeCodePointsForMessageLength() throws Exception {
        sendTicket("🚚".repeat(2000)).andExpect(status().isOk());
        sendTicket("🚚".repeat(2001)).andExpect(status().isBadRequest());
    }

    @Test
    void mapsDependencyTimeoutToTypedError() throws Exception {
        when(mcp.tools()).thenThrow(new IllegalStateException(new SocketTimeoutException()));
        sendTicket("Замовлення #9000")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("DEPENDENCY_UNAVAILABLE"))
                .andExpect(jsonPath("$.traceId").value(matchesPattern(TRACE_ID)));
    }

    @Test
    void assignsDifferentTraceIdsToSeparateRequests() throws Exception {
        var first = sendTicket("Посилка не приїхала").andReturn().getResponse();
        var second = sendTicket("Посилка не приїхала").andReturn().getResponse();

        assertThat(first.getHeader(TriageTrace.RESPONSE_HEADER))
                .isNotEqualTo(second.getHeader(TriageTrace.RESPONSE_HEADER));
    }

    @Test
    void logsZeroToolCallsWithTheResponseTraceIdAndWithoutTicketText(CapturedOutput output) throws Exception {
        String privateText = "Текст тікета для перевірки журналу";
        var response = sendTicket(privateText).andExpect(status().isOk()).andReturn().getResponse();
        String traceId = response.getHeader(TriageTrace.RESPONSE_HEADER);

        assertThat(output.getOut().lines()
                .filter(line -> line.contains("\"traceId\":\"" + traceId + "\""))
                .toList()).singleElement().satisfies(line -> assertThat(line)
                .contains("\"event\":\"triage_completed\"", "\"ticketId\":\"T-001\"",
                        "\"category\":\"MISSING_ORDER_ID\"", "\"status\":200", "\"toolCalls\":0", "\"durationMs\":")
                .doesNotContain(privateText));
    }

    private void stubLinkedShipment(String promisedDate, String decision) {
        stubModelAndToolListing();
        stubTool("get_order", "orderId", "1042",
                Map.of("lookupStatus", "FOUND", "orderId", "1042", "shipmentId", "S-1042"));
        stubTool("get_shipment", "shipmentId", "S-1042", Map.of("lookupStatus", "FOUND",
                "shipmentId", "S-1042", "status", "IN_TRANSIT", "promisedDeliveryDate", promisedDate));
        when(model.call(any(Prompt.class))).thenReturn(
                toolProposal("get_order", "{\"orderId\":\"1042\"}"),
                toolProposal("get_shipment", "{\"shipmentId\":\"S-1042\"}"),
                modelResponse(AssistantMessage.builder().content(decision).build()));
    }

    private void stubModelAndToolListing() {
        McpSyncClient.ListSpec<McpSchema.ListToolsResult> listing = mock();
        when(mcp.tools()).thenReturn(listing);
        when(listing.list()).thenReturn(McpSchema.ListToolsResult.builder(List.of(
                toolDefinition("get_order"), toolDefinition("get_shipment"))).build());
        when(model.getOptions()).thenReturn(OllamaChatOptions.builder().build());
    }

    private void stubTool(String name, String parameter, String value, Map<String, Object> result) {
        var tool = mock(McpSyncClient.ToolSpec.class);
        when(mcp.tool(name)).thenReturn(tool);
        when(tool.arguments(Map.of(parameter, value))).thenReturn(tool);
        when(tool.call()).thenReturn(McpSchema.CallToolResult.builder().structuredContent(result).build());
    }

    private ChatResponse toolProposal(String name, String arguments) {
        return modelResponse(AssistantMessage.builder()
                .toolCalls(List.of(new AssistantMessage.ToolCall(name + "-call", "function", name, arguments)))
                .build());
    }

    private ChatResponse modelResponse(AssistantMessage message) {
        return new ChatResponse(List.of(new Generation(message)));
    }

    private ResultActions sendTicket(String message) throws Exception {
        return sendJson("{\"ticketId\":\"T-001\",\"message\":\"%s\"}".formatted(message));
    }

    private ResultActions sendJson(String body) throws Exception {
        return mvc.perform(post("/triage").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(header().string(TriageTrace.RESPONSE_HEADER, matchesPattern(TRACE_ID)))
                .andExpect(result -> jsonPath("$.traceId")
                        .value(result.getResponse().getHeader(TriageTrace.RESPONSE_HEADER)).match(result));
    }

    private McpSchema.Tool toolDefinition(String name) {
        return McpSchema.Tool.builder(name, Map.of("type", "object")).description(name).build();
    }
}
