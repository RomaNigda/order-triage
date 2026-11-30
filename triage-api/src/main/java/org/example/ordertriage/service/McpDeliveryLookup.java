package org.example.ordertriage.service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import io.modelcontextprotocol.modern.McpSchema.Tool;
import io.modelcontextprotocol.modern.client.McpSyncClient;
import org.example.ordertriage.exception.DependencyUnavailableException;
import org.example.ordertriage.model.DeliveryEvidence;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
class McpDeliveryLookup implements DeliveryLookup {

    static final String GET_ORDER = "get_order";
    static final String GET_SHIPMENT = "get_shipment";

    private final McpSyncClient client;
    private final JsonMapper mapper;

    McpDeliveryLookup(McpSyncClient client, JsonMapper mapper) {
        this.client = client;
        this.mapper = mapper;
    }

    @Override
    public DeliveryEvidence lookup(String orderId) {
        OrderResult order = getOrder(orderId);
        return order.shipmentId() == null ? order.evidence() : getShipment(order.shipmentId()).evidence();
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

    OrderResult getOrder(String orderId) {
        JsonNode order = call(GET_ORDER, "orderId", orderId);
        if (!isFound(order, "orderId", orderId)) {
            return new OrderResult(order, null, DeliveryEvidence.Order.NOT_FOUND);
        }
        if (!order.hasNonNull("shipmentId")) {
            return new OrderResult(order, null, DeliveryEvidence.Order.WITHOUT_SHIPMENT);
        }
        return new OrderResult(order, requireText(order, "shipmentId"), DeliveryEvidence.Order.UNVERIFIED);
    }

    ShipmentResult getShipment(String shipmentId) {
        JsonNode shipment = call(GET_SHIPMENT, "shipmentId", shipmentId);
        if (!isFound(shipment, "shipmentId", shipmentId)) {
            return new ShipmentResult(shipment, DeliveryEvidence.Order.UNVERIFIED);
        }

        try {
            var evidence = new DeliveryEvidence.Shipment(requireText(shipment, "status"),
                    LocalDate.parse(requireText(shipment, "promisedDeliveryDate")));
            return new ShipmentResult(shipment, evidence);
        }
        catch (DateTimeParseException error) {
            throw new DependencyUnavailableException(error);
        }
    }

    private JsonNode call(String tool, String argument, String value) {
        try {
            var result = client.tool(tool).arguments(Map.of(argument, value)).call();
            if (Boolean.TRUE.equals(result.isError()) || result.structuredContent() == null) {
                throw new IllegalStateException("MCP tool " + tool + " did not return a successful structured result.");
            }
            return mapper.valueToTree(result.structuredContent());
        }
        catch (RuntimeException error) {
            throw new DependencyUnavailableException(error);
        }
    }

    private boolean isFound(JsonNode result, String idField, String expectedId) {
        if (!expectedId.equals(requireText(result, idField))) {
            throw invalidResponse("Unexpected " + idField + " in MCP result.");
        }
        return switch (requireText(result, "lookupStatus")) {
            case "FOUND" -> true;
            case "NOT_FOUND" -> false;
            default -> throw invalidResponse("Unexpected lookupStatus in MCP result.");
        };
    }

    private String requireText(JsonNode result, String field) {
        JsonNode value = result.path(field);
        if (!value.isString() || value.stringValue().isBlank()) {
            throw invalidResponse("Missing or invalid " + field + " in MCP result.");
        }
        return value.stringValue();
    }

    private DependencyUnavailableException invalidResponse(String message) {
        return new DependencyUnavailableException(new IllegalStateException(message));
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
