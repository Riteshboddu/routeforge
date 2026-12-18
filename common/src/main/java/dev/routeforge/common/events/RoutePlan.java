package dev.routeforge.common.events;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The optimizer's answer for one zone batch: a list of routes, each an ordered list of stops.
 * Routes are not yet tied to drivers; the dispatch service does that.
 *
 * @param solver   "ortools" or "greedy" (the fallback when OR-Tools finds nothing in time)
 * @param solveMs  wall-clock time spent solving, for metrics
 */
public record RoutePlan(
        UUID planId,
        String zone,
        double depotLat,
        double depotLon,
        List<PlannedRoute> routes,
        String solver,
        long solveMs,
        Instant plannedAt) {

    /** One vehicle's route. {@code routeId} is stable so assignments can refer to it. */
    public record PlannedRoute(UUID routeId, List<Stop> stops, double distanceM, int load) {}

    /**
     * One delivery stop.
     *
     * @param etaOffsetS  planned arrival, in seconds after the route starts
     */
    public record Stop(UUID orderId, double lat, double lon, int demand,
                       Instant windowStart, Instant windowEnd, Instant orderCreatedAt, long etaOffsetS) {}
}
