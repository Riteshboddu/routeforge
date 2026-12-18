package dev.routeforge.common.events;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A route handed to a specific driver: go to the depot (hub) to pick up parcels, then visit
 * the stops in order. Consumers must be idempotent: it may be delivered twice. */
public record Assignment(
        UUID assignmentId,
        UUID routeId,
        String driverId,
        String zone,
        double depotLat,
        double depotLon,
        List<RoutePlan.Stop> stops,
        Instant assignedAt) {}
