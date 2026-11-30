package org.example.ordertriage.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

import io.modelcontextprotocol.modern.McpSchema.Tool;
import io.modelcontextprotocol.modern.client.McpSyncClient;
import org.example.ordertriage.exception.DependencyUnavailableException;
import org.example.ordertriage.model.DeliveryEvidence;
import org.example.ordertriage.trace.TriageTrace;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
class McpDeliveryLookup {

    private static final Logger LOG = LoggerFactory.getLogger(McpDeliveryLookup.class);

    static final String GET_ORDER = "get_order";
    static final String GET_SHIPMENT = "get_shipment";

    private final McpSyncClient client;
    private final JsonMapper mapper;

    McpDeliveryLookup(McpSyncClient client, JsonMapper mapper) {
        this.client = client;
        this.mapper = mapper;
    }

    List<ToolCallback> describeTools() {
        try {
            var tools = client.tools().list().tools().stream()
                    .filter(tool -> GET_ORDER.equals(tool.name()) || GET_SHIPMENT.equals(tool.name()))
                    .collect(Collectors.toMap(Tool::name, tool -> tool));
            if (tools.size() != 2) {
                throw new IllegalStateException("The MCP server must expose both order tools.");
            }
            return List.of(describe(tools.get(GET_ORDER)), describe(tools.get(GET_SHIPMENT)));
        }
        catch (RuntimeException error) {
            throw new DependencyUnavailableException(error);
        }
    }

    private ToolCallback describe(Tool tool) {
        var definition = ToolDefinition.builder()
                .name(tool.name())
                .description(tool.description())
                .inputSchema(mapper.writeValueAsString(tool.inputSchema()))
                .build();
        return new ToolDescription(definition);
    }

    OrderResult getOrder(String orderId, TriageTrace trace) {
        return call(GET_ORDER, "orderId", orderId, trace, order -> {
            if (!isFound(order, "orderId", orderId)) {
                return new OrderResult(order, null, DeliveryEvidence.Order.NOT_FOUND);
            }
            if (!order.hasNonNull("shipmentId")) {
                return new OrderResult(order, null, DeliveryEvidence.Order.WITHOUT_SHIPMENT);
            }
            return new OrderResult(order, requireText(order, "shipmentId"), DeliveryEvidence.Order.UNVERIFIED);
        });
    }

    ShipmentResult getShipment(String shipmentId, TriageTrace trace) {
        return call(GET_SHIPMENT, "shipmentId", shipmentId, trace, shipment -> {
            if (!isFound(shipment, "shipmentId", shipmentId)) {
                return new ShipmentResult(shipment, DeliveryEvidence.Order.UNVERIFIED);
            }
            var evidence = new DeliveryEvidence.Shipment(requireText(shipment, "status"),
                    LocalDate.parse(requireText(shipment, "promisedDeliveryDate")));
            return new ShipmentResult(shipment, evidence);
        });
    }

    private <T> T call(String tool, String argument, String value, TriageTrace trace, Function<JsonNode, T> readResult) {
        long startedAt = System.nanoTime();
        trace.recordToolCall();
        String outcome = "ERROR";
        try {
            var result = client.tool(tool).arguments(Map.of(argument, value)).call();
            if (Boolean.TRUE.equals(result.isError()) || result.structuredContent() == null) {
                throw new IllegalStateException("MCP tool " + tool + " did not return a successful structured result.");
            }
            JsonNode payload = mapper.valueToTree(result.structuredContent());
            T parsed = readResult.apply(payload);
            outcome = "NOT_FOUND".equals(payload.path("lookupStatus").stringValue()) ? "NOT_FOUND" : "SUCCESS";
            return parsed;
        }
        catch (RuntimeException error) {
            throw new DependencyUnavailableException(error);
        }
        finally {
            LOG.atInfo()
                    .addKeyValue("event", "mcp_tool_call")
                    .addKeyValue("traceId", trace.id())
                    .addKeyValue("ticketId", trace.ticketId())
                    .addKeyValue("tool", tool)
                    .addKeyValue("result", outcome)
                    .addKeyValue("durationMs", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt))
                    .log("MCP tool call completed");
        }
    }

    private boolean isFound(JsonNode result, String idField, String expectedId) {
        if (!expectedId.equals(requireText(result, idField))) {
            throw new IllegalStateException("Unexpected " + idField + " in MCP result.");
        }
        return switch (requireText(result, "lookupStatus")) {
            case "FOUND" -> true;
            case "NOT_FOUND" -> false;
            default -> throw new IllegalStateException("Unexpected lookupStatus in MCP result.");
        };
    }

    private String requireText(JsonNode result, String field) {
        JsonNode value = result.path(field);
        if (!value.isString() || value.stringValue().isBlank()) {
            throw new IllegalStateException("Missing or invalid " + field + " in MCP result.");
        }
        return value.stringValue();
    }

    record OrderResult(JsonNode content, String shipmentId, DeliveryEvidence.Order evidence) {
    }

    record ShipmentResult(JsonNode content, DeliveryEvidence evidence) {
    }

    private record ToolDescription(ToolDefinition definition) implements ToolCallback {

        @Override
        public ToolDefinition getToolDefinition() {
            return definition;
        }

        @Override
        public String call(String arguments) {
            throw new UnsupportedOperationException("Execute order tools through the triage agent.");
        }
    }
}
