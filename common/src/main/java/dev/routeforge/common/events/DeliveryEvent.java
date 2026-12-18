package dev.routeforge.common.events;

import java.time.Instant;
import java.util.UUID;

/**
 * Something that happened on the road.
 * DELIVERED: one order handed over. ROUTE_COMPLETED: driver is free again.
 * DRIVER_UNAVAILABLE: breakdown or shift end; their remaining orders must be re-planned.
 */
public record DeliveryEvent(Type type, String driverId, UUID routeId, UUID orderId, Instant at) {
    public enum Type { DELIVERED, ROUTE_COMPLETED, DRIVER_UNAVAILABLE }
}
