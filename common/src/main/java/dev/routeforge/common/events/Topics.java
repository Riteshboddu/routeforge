package dev.routeforge.common.events;

/**
 * Every Kafka topic in the system, in one place.
 *
 * <pre>
 * topic               key         producer        consumers
 * orders.created      zone        order-service   optimizer-service
 * orders.replan       zone        dispatch        optimizer-service   (orders whose driver dropped out)
 * driver.pings        driverId    simulator/app   telemetry-service
 * driver.locations    driverId    telemetry       dispatch-service    (Kalman-smoothed positions)
 * routes.planned      zone        optimizer       dispatch-service
 * assignments         driverId    dispatch        order-service, simulator
 * delivery.events     driverId    simulator/app   order-service, dispatch-service
 * </pre>
 *
 * Interview note: the KEY decides the partition. Messages with the same key always go to
 * the same partition, and Kafka only guarantees order inside one partition. Keying pings
 * by driver id keeps each driver's pings in order, which the Kalman filter needs.
 */
public final class Topics {
    public static final String ORDERS_CREATED = "orders.created";
    public static final String ORDERS_REPLAN = "orders.replan";
    public static final String DRIVER_PINGS = "driver.pings";
    public static final String DRIVER_LOCATIONS = "driver.locations";
    public static final String ROUTES_PLANNED = "routes.planned";
    public static final String ASSIGNMENTS = "assignments";
    public static final String DELIVERY_EVENTS = "delivery.events";

    /** Geohash length used as the zone id (about 4.9 km cells). */
    public static final int ZONE_PRECISION = 5;

    private Topics() {}
}
