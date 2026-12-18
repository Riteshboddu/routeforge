package dev.routeforge.dispatch;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.routeforge.common.events.DeliveryEvent;
import dev.routeforge.common.events.DriverLocation;
import dev.routeforge.common.events.RoutePlan;
import dev.routeforge.common.events.Topics;
import dev.routeforge.dispatch.live.LiveMapSocket;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Kafka entry points. They only parse and delegate; the logic lives in {@link DispatchService}. */
@Component
public class DispatchListeners {
    private final DispatchService service;
    private final DriverPositions positions;
    private final LiveMapSocket live;
    private final ObjectMapper json;

    public DispatchListeners(DispatchService service, DriverPositions positions, LiveMapSocket live, ObjectMapper json) {
        this.service = service;
        this.positions = positions;
        this.live = live;
        this.json = json;
    }

    @KafkaListener(topics = Topics.ROUTES_PLANNED)
    public void onPlan(String message) throws Exception {
        RoutePlan plan = json.readValue(message, RoutePlan.class);
        service.acceptPlan(plan);
        live.routesChanged();
    }

    /**
     * Broadcast consumer: the random group id gives each dispatch instance its own group,
     * so every instance receives every location (see {@link DriverPositions}).
     */
    @KafkaListener(topics = Topics.DRIVER_LOCATIONS, groupId = "dispatch-locations-${random.uuid}",
                   properties = "auto.offset.reset=latest")
    public void onLocation(String message) throws Exception {
        DriverLocation l = json.readValue(message, DriverLocation.class);
        positions.update(l);
        live.driverMoved(l);
    }

    @KafkaListener(topics = Topics.DELIVERY_EVENTS)
    public void onDeliveryEvent(String message) throws Exception {
        DeliveryEvent e = json.readValue(message, DeliveryEvent.class);
        switch (e.type()) {
            case DELIVERED -> service.orderDelivered(e.orderId(), e.at());
            case ROUTE_COMPLETED -> service.routeCompleted(e.driverId(), e.routeId());
            case DRIVER_UNAVAILABLE -> service.driverUnavailable(e.driverId());
        }
        live.routesChanged();
    }
}
