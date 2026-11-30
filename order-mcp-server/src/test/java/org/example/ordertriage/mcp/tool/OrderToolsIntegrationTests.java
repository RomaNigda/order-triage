package org.example.ordertriage.mcp.tool;

import java.time.Duration;
import java.util.Map;

import io.modelcontextprotocol.modern.McpSchema;
import io.modelcontextprotocol.modern.client.McpClient;
import io.modelcontextprotocol.modern.client.McpSyncClient;
import io.modelcontextprotocol.modern.client.transport.HttpClientMcpTransport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OrderToolsIntegrationTests {

    @LocalServerPort
    private int port;

    @Autowired
    private JsonMapper mapper;

    private McpSyncClient client;

    @BeforeEach
    void connect() {
        var transport = HttpClientMcpTransport.builder("http://127.0.0.1:" + port + "/mcp").build();
        client = McpClient.sync(transport).roundTimeout(Duration.ofSeconds(5)).build();
    }

    @Test
    void listsReadOnlyToolsAndReadsDemoShipment() {
        var tools = client.tools().list().tools();
        assertThat(tools).extracting(McpSchema.Tool::name)
                .containsExactlyInAnyOrder("get_order", "get_shipment");
        assertThat(tools).allSatisfy(tool -> assertThat(tool.annotations().readOnlyHint()).isTrue());

        JsonNode order = call("get_order", "orderId", "1042");
        assertThat(order.path("lookupStatus").asString()).isEqualTo("FOUND");
        assertThat(order.path("orderId").asString()).isEqualTo("1042");
        String shipmentId = order.path("shipmentId").asString();
        assertThat(shipmentId).isEqualTo("S-1042");

        JsonNode shipment = call("get_shipment", "shipmentId", shipmentId);
        assertThat(shipment.path("lookupStatus").asString()).isEqualTo("FOUND");
        assertThat(shipment.path("shipmentId").asString()).isEqualTo(shipmentId);
        assertThat(shipment.path("status").asString()).isEqualTo("IN_TRANSIT");
        assertThat(shipment.path("promisedDeliveryDate").asString()).isEqualTo("2026-11-29");
        assertThat(shipment.path("lastEvent").path("type").asString()).isEqualTo("ARRIVED_AT_HUB");
        assertThat(shipment.path("lastEvent").path("occurredAt").asString()).isEqualTo("2026-11-29T07:00:00Z");
    }

    @Test
    void distinguishesMissingRecordsFromInvalidArguments() {
        assertThat(call("get_order", "orderId", "9999").path("lookupStatus").asString()).isEqualTo("NOT_FOUND");
        JsonNode orderWithoutShipment = call("get_order", "orderId", "1044");
        assertThat(orderWithoutShipment.path("lookupStatus").asString()).isEqualTo("FOUND");
        assertThat(orderWithoutShipment.has("shipmentId")).isFalse();
        assertThat(call("get_shipment", "shipmentId", "S-9999").path("lookupStatus").asString())
                .isEqualTo("NOT_FOUND");

        var invalidCall = client.tool("get_shipment").arguments(Map.of("shipmentId", "1042")).call();
        assertThat(invalidCall.isError()).isTrue();
    }

    private JsonNode call(String tool, String argument, String value) {
        var result = client.tool(tool).arguments(Map.of(argument, value)).call();
        assertThat(result.isError()).isNotEqualTo(Boolean.TRUE);
        return mapper.valueToTree(result.structuredContent());
    }
}
