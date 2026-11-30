package org.example.ordertriage.service;

import java.time.LocalDate;
import java.util.Map;

import io.modelcontextprotocol.modern.McpSchema.CallToolResult;
import io.modelcontextprotocol.modern.client.McpSyncClient;
import org.example.ordertriage.exception.DependencyUnavailableException;
import org.example.ordertriage.model.DeliveryEvidence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class McpDeliveryLookupTests {

    private final McpSyncClient client = mock(McpSyncClient.class);
    private final McpDeliveryLookup lookup = new McpDeliveryLookup(client, JsonMapper.builder().build());

    @Test
    void followsShipmentIdReturnedByOrderTool() {
        stub("get_order", "orderId", "1042", Map.of(
                "lookupStatus", "FOUND", "orderId", "1042", "shipmentId", "S-2000"));
        stub("get_shipment", "shipmentId", "S-2000", Map.of(
                "lookupStatus", "FOUND", "shipmentId", "S-2000",
                "status", "IN_TRANSIT", "promisedDeliveryDate", "2026-11-29"));

        assertThat(lookup.lookup("1042"))
                .isEqualTo(new DeliveryEvidence.Shipment("IN_TRANSIT", LocalDate.parse("2026-11-29")));
    }

    @ParameterizedTest
    @CsvSource({"9999, NOT_FOUND, NOT_FOUND", "1044, FOUND, WITHOUT_SHIPMENT"})
    void handlesMissingOrderAndUnassignedShipmentWithOneCall(
            String orderId, String lookupStatus, DeliveryEvidence.Order expected) {
        stub("get_order", "orderId", orderId, Map.of("lookupStatus", lookupStatus, "orderId", orderId));

        assertThat(lookup.lookup(orderId)).isEqualTo(expected);
        verify(client).tool("get_order");
        verifyNoMoreInteractions(client);
    }

    @Test
    void reportsUnverifiedWhenLinkedShipmentIsMissing() {
        stub("get_order", "orderId", "1042", Map.of(
                "lookupStatus", "FOUND", "orderId", "1042", "shipmentId", "S-2000"));
        stub("get_shipment", "shipmentId", "S-2000", Map.of("lookupStatus", "NOT_FOUND", "shipmentId", "S-2000"));

        assertThat(lookup.lookup("1042")).isEqualTo(DeliveryEvidence.Order.UNVERIFIED);
    }

    @Test
    void reportsDependencyFailureForToolError() {
        var tool = stub("get_order", "orderId", "1042", Map.of("lookupStatus", "NOT_FOUND", "orderId", "1042"));
        when(tool.call()).thenReturn(CallToolResult.builder().isError(true).build());

        assertThatThrownBy(() -> lookup.lookup("1042")).isInstanceOf(DependencyUnavailableException.class);
    }

    @Test
    void reportsDependencyFailureForMismatchedOrderId() {
        stub("get_order", "orderId", "1042", Map.of("lookupStatus", "NOT_FOUND", "orderId", "9999"));

        assertThatThrownBy(() -> lookup.lookup("1042")).isInstanceOf(DependencyUnavailableException.class);
    }

    private McpSyncClient.ToolSpec stub(String toolName, String parameter, String value, Map<String, Object> result) {
        var tool = mock(McpSyncClient.ToolSpec.class);
        when(client.tool(toolName)).thenReturn(tool);
        when(tool.arguments(Map.of(parameter, value))).thenReturn(tool);
        when(tool.call()).thenReturn(CallToolResult.builder().structuredContent(result).build());
        return tool;
    }
}
