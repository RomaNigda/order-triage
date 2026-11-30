package org.example.ordertriage.service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;

import io.modelcontextprotocol.modern.client.McpSyncClient;
import org.example.ordertriage.exception.DependencyUnavailableException;
import org.example.ordertriage.model.DeliveryEvidence;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
class McpDeliveryLookup implements DeliveryLookup {

    private final McpSyncClient client;
    private final JsonMapper mapper;

    McpDeliveryLookup(McpSyncClient client, JsonMapper mapper) {
        this.client = client;
        this.mapper = mapper;
    }

    @Override
    public DeliveryEvidence lookup(String orderId) {
        JsonNode order = call("get_order", "orderId", orderId);
        if (!isFound(order, "orderId", orderId)) {
            return DeliveryEvidence.Order.NOT_FOUND;
        }
        if (!order.hasNonNull("shipmentId")) {
            return DeliveryEvidence.Order.WITHOUT_SHIPMENT;
        }

        String shipmentId = requireText(order, "shipmentId");
        JsonNode shipment = call("get_shipment", "shipmentId", shipmentId);
        if (!isFound(shipment, "shipmentId", shipmentId)) {
            return DeliveryEvidence.Order.UNVERIFIED;
        }

        try {
            return new DeliveryEvidence.Shipment(requireText(shipment, "status"),
                    LocalDate.parse(requireText(shipment, "promisedDeliveryDate")));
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
}
