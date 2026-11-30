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
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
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
    @ValueSource(strings = {"Де #0042?", "ЗАМОВЛЕННЯ 0042 (#0042).", "Де замовлення #0042?"})
    void preservesLeadingZerosAndDeduplicatesRecognizedNumbers(String message) throws Exception {
        McpSyncClient.ListSpec<McpSchema.ListToolsResult> listing = mock();
        when(mcp.tools()).thenReturn(listing);
        when(listing.list()).thenReturn(McpSchema.ListToolsResult.builder(List.of(
                toolDefinition("get_order"), toolDefinition("get_shipment"))).build());
        when(model.getOptions()).thenReturn(OllamaChatOptions.builder().build());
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
