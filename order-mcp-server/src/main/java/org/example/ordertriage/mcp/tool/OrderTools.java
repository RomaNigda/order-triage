package org.example.ordertriage.mcp.tool;

import java.util.regex.Pattern;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.example.ordertriage.mcp.repository.DemoOrderRepository;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

@Component
public class OrderTools {

    private static final Pattern ORDER_ID = Pattern.compile("[0-9]{1,12}");
    private static final Pattern SHIPMENT_ID = Pattern.compile("S-[0-9]{1,12}");

    private final DemoOrderRepository repository;

    public OrderTools(DemoOrderRepository repository) {
        this.repository = repository;
    }

    @McpTool(name = "get_order",
            description = "Find a demo order by its exact order identifier. Returns a shipment ID if a shipment exists.",
            generateOutputSchema = true,
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public OrderResult getOrder(
            @McpToolParam(description = "Order ID as a string. Preserve every digit, including any leading zeros.")
            String orderId) {
        if (orderId == null || !ORDER_ID.matcher(orderId).matches()) {
            throw new IllegalArgumentException("orderId must contain 1 to 12 ASCII digits.");
        }

        return repository.findOrder(orderId)
                .map(order -> new OrderResult(LookupStatus.FOUND, order.orderId(), order.shipmentId()))
                .orElseGet(() -> new OrderResult(LookupStatus.NOT_FOUND, orderId, null));
    }

    @McpTool(name = "get_shipment",
            description = "Read the status, promised delivery date and latest carrier event for a shipment.",
            generateOutputSchema = true,
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false,
                    idempotentHint = true, openWorldHint = false))
    public ShipmentResult getShipment(
            @McpToolParam(description = "Shipment ID from get_order, for example S-1042.") String shipmentId) {
        if (shipmentId == null || !SHIPMENT_ID.matcher(shipmentId).matches()) {
            throw new IllegalArgumentException("shipmentId must begin with S- followed by 1 to 12 ASCII digits.");
        }

        return repository.findShipment(shipmentId)
                .map(shipment -> new ShipmentResult(LookupStatus.FOUND, shipment.shipmentId(), shipment.status(),
                        shipment.promisedDeliveryDate().toString(),
                        new CarrierEvent(shipment.lastEvent().type(), shipment.lastEvent().occurredAt().toString())))
                .orElseGet(() -> new ShipmentResult(LookupStatus.NOT_FOUND, shipmentId, null, null, null));
    }

    public enum LookupStatus {
        FOUND, NOT_FOUND
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record OrderResult(LookupStatus lookupStatus, String orderId,
                              @JsonProperty(required = false) String shipmentId) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ShipmentResult(LookupStatus lookupStatus, String shipmentId,
                                 @JsonProperty(required = false) String status,
                                 @JsonProperty(required = false) String promisedDeliveryDate,
                                 @JsonProperty(required = false) CarrierEvent lastEvent) {
    }

    public record CarrierEvent(String type, String occurredAt) {
    }
}
