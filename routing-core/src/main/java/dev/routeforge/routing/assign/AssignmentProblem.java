package dev.routeforge.routing.assign;

import dev.routeforge.common.geo.LatLng;
import java.util.List;

/**
 * Which driver should take which route?
 *
 * @param maxPickupM  never send a driver further than this to start a route
 */
public record AssignmentProblem(List<DriverSpec> drivers, List<RouteSpec> routes, double maxPickupM) {

    /** @param shiftRemainingS seconds left in this driver's shift */
    public record DriverSpec(String driverId, LatLng position, int capacity, long shiftRemainingS) {}

    /** @param start where the route begins (the hub); @param durationS estimated route time */
    public record RouteSpec(String routeId, LatLng start, int load, long durationS) {}
}
