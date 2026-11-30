package org.example.ordertriage.mcp.repository;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.example.ordertriage.mcp.model.Order;
import org.example.ordertriage.mcp.model.Shipment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class DemoOrderRepository {

    private final Map<String, Order> orders;
    private final Map<String, Shipment> shipments;

    public DemoOrderRepository(JsonMapper mapper) {
        var resource = new ClassPathResource("order-fixtures.json");
        try (var input = resource.getInputStream()) {
            var fixtures = mapper.readValue(input, Fixtures.class);
            orders = fixtures.orders().stream()
                    .collect(Collectors.toUnmodifiableMap(Order::orderId, Function.identity()));
            shipments = fixtures.shipments().stream()
                    .collect(Collectors.toUnmodifiableMap(Shipment::shipmentId, Function.identity()));
        }
        catch (IOException error) {
            throw new UncheckedIOException("Cannot read order-fixtures.json", error);
        }
    }

    public Optional<Order> findOrder(String orderId) {
        return Optional.ofNullable(orders.get(orderId));
    }

    public Optional<Shipment> findShipment(String shipmentId) {
        return Optional.ofNullable(shipments.get(shipmentId));
    }

    private record Fixtures(List<Order> orders, List<Shipment> shipments) {
    }
}
