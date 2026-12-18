package dev.routeforge.order.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.routeforge.common.events.Assignment;
import dev.routeforge.common.events.DeliveryEvent;
import dev.routeforge.common.events.RoutePlan;
import dev.routeforge.common.events.Topics;
import dev.routeforge.order.OrderRepository;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Keeps order status in sync with what dispatch and drivers report.
 * Both handlers are idempotent: processing the same message twice changes nothing the
 * second time (see the WHERE clauses in {@link OrderRepository}).
 */
@Component
public class OrderStatusListener {
    private final OrderRepository orders;
    private final ObjectMapper json;

    public OrderStatusListener(OrderRepository orders, ObjectMapper json) {
        this.orders = orders;
        this.json = json;
    }

    @KafkaListener(topics = Topics.ASSIGNMENTS)
    public void onAssignment(String message) throws Exception {
        Assignment a = json.readValue(message, Assignment.class);
        orders.markAssigned(a.stops().stream().map(RoutePlan.Stop::orderId).toList(), a.driverId(), a.assignedAt());
    }

    @KafkaListener(topics = Topics.DELIVERY_EVENTS)
    public void onDelivery(String message) throws Exception {
        DeliveryEvent e = json.readValue(message, DeliveryEvent.class);
        if (e.type() == DeliveryEvent.Type.DELIVERED && e.orderId() != null) {
            orders.markDelivered(e.orderId(), e.at());
        }
    }
}
