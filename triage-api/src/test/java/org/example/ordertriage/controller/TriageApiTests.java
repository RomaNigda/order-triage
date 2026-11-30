package org.example.ordertriage.controller;

import java.net.SocketTimeoutException;

import org.example.ordertriage.exception.DependencyUnavailableException;
import org.example.ordertriage.model.DeliveryEvidence;
import org.example.ordertriage.service.DeliveryLookup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class TriageApiTests {

    private static final String TRACE_ID = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}";

    @Autowired
    private MockMvc mvc;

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
    }

    @Test
    void asksWhichOrderWhenMessageHasTwoDifferentNumbers() throws Exception {
        sendTicket("Маю #1042 і замовлення 1043.")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(nullValue()))
                .andExpect(jsonPath("$.category").value("AMBIGUOUS_ORDER_ID"))
                .andExpect(jsonPath("$.nextAction").value("CLARIFY_ORDER_ID"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Де #0042?", "ЗАМОВЛЕННЯ 0042 (#0042).", "Де замовлення #0042?"})
    void preservesLeadingZerosAndDeduplicatesRecognizedNumbers(String message) throws Exception {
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
        sendTicket("Замовлення #9000")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("DEPENDENCY_UNAVAILABLE"))
                .andExpect(jsonPath("$.traceId").value(matchesPattern(TRACE_ID)));
    }

    private ResultActions sendTicket(String message) throws Exception {
        return sendJson("{\"ticketId\":\"T-001\",\"message\":\"%s\"}".formatted(message));
    }

    private ResultActions sendJson(String body) throws Exception {
        return mvc.perform(post("/triage").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class LookupConfiguration {

        @Bean
        @Primary
        DeliveryLookup deliveryLookup() {
            return orderId -> switch (orderId) {
                case "0042" -> DeliveryEvidence.Order.UNVERIFIED;
                case "9000" -> throw new DependencyUnavailableException(new SocketTimeoutException());
                default -> throw new AssertionError("Unexpected lookup for " + orderId);
            };
        }
    }
}
