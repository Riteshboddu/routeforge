package dev.routeforge.dispatch;

import dev.routeforge.common.events.Assignment;
import dev.routeforge.common.events.DriverLocation;
import dev.routeforge.common.events.OrderCreated;
import dev.routeforge.common.events.RoutePlan;
import dev.routeforge.common.events.Topics;
import dev.routeforge.common.geo.Geohash;
import dev.routeforge.common.geo.LatLng;
import dev.routeforge.outbox.OutboxRepository;
import dev.routeforge.routing.assign.AssignmentProblem;
import dev.routeforge.routing.assign.AssignmentSolver;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dispatch business logic. Every public method is one database transaction, and every
 * event it emits goes through the outbox in that same transaction.
 */
@Service
public class DispatchService {
    private static final Logger log = LoggerFactory.getLogger(DispatchService.class);

    private final DispatchRepository repo;
    private final OutboxRepository outbox;
    private final DriverPositions positions;
    private final AssignmentSolver solver;
    private final double maxPickupM;
    private final double speedMps;
    private final long staleSeconds;
    private final Timer orderToAssignment;
    private final Timer assignmentSolve;

    public DispatchService(DispatchRepository repo, OutboxRepository outbox, DriverPositions positions,
                           MeterRegistry metrics,
                           @Value("${routeforge.dispatch.detour-factor}") double detour,
                           @Value("${routeforge.dispatch.max-pickup-m}") double maxPickupM,
                           @Value("${routeforge.dispatch.speed-mps}") double speedMps,
                           @Value("${routeforge.dispatch.driver-stale-seconds}") long staleSeconds) {
        this.repo = repo;
        this.outbox = outbox;
        this.positions = positions;
        this.solver = new AssignmentSolver(detour);
        this.maxPickupM = maxPickupM;
        this.speedMps = speedMps;
        this.staleSeconds = staleSeconds;
        // The headline latency metric: order created -> driver assigned, per order.
        this.orderToAssignment = Timer.builder("dispatch.order.to.assignment")
                .publishPercentiles(0.5, 0.95, 0.99).register(metrics);
        this.assignmentSolve = Timer.builder("dispatch.assignment.solve")
                .publishPercentiles(0.5, 0.99).register(metrics);
    }

    /**
     * Stores the routes of a plan. Each order is "claimed" through the route_orders primary
     * key; orders another route already owns are removed from this route. So a duplicate or
     * replayed plan can never cause double assignment, even if it groups orders differently.
     *
     * @return the routes actually stored
     */
    @Transactional
    public List<RoutePlan.PlannedRoute> acceptPlan(RoutePlan plan) {
        List<RoutePlan.PlannedRoute> stored = new ArrayList<>();
        for (RoutePlan.PlannedRoute route : plan.routes()) {
            // Insert the route row first (route_orders references it), then claim its orders.
            long duration = estimateDurationS(route);
            boolean isNew = repo.insertRoute(route.routeId(), plan.planId(), plan.zone(), plan.depotLat(),
                    plan.depotLon(), route.load(), duration, route.distanceM(), route.stops());
            if (!isNew) continue; // the exact same plan arrived twice (Kafka redelivery): nothing to do
            List<RoutePlan.Stop> claimed = route.stops().stream()
                    .filter(s -> repo.claimOrder(s.orderId(), route.routeId())).toList();
            if (claimed.isEmpty()) {
                repo.markRouteCancelled(route.routeId()); // pure duplicate
                continue;
            }
            if (claimed.size() < route.stops().size()) {
                log.info("route {}: {} of {} orders already planned elsewhere, trimmed", route.routeId(),
                        route.stops().size() - claimed.size(), route.stops().size());
                repo.markRouteCancelled(route.routeId());
                var trimmed = new RoutePlan.PlannedRoute(UUID.randomUUID(), claimed, route.distanceM(),
                        claimed.stream().mapToInt(RoutePlan.Stop::demand).sum());
                repo.insertRoute(trimmed.routeId(), plan.planId(), plan.zone(), plan.depotLat(), plan.depotLon(),
                        trimmed.load(), estimateDurationS(trimmed), trimmed.distanceM(), claimed);
                repo.releaseUndelivered(route.routeId());
                claimed.forEach(s -> repo.claimOrder(s.orderId(), trimmed.routeId()));
                stored.add(trimmed);
            } else {
                stored.add(route);
            }
        }
        return stored;
    }

    /** One round of the driver-to-route integer program. */
    @Transactional
    public List<Assignment> assignPendingRoutes() {
        List<DispatchRepository.PendingRoute> routes = repo.lockPendingRoutes(200);
        if (routes.isEmpty()) return List.of();
        Instant now = Instant.now();
        List<AssignmentProblem.DriverSpec> drivers = new ArrayList<>();
        for (var d : repo.lockAvailableDrivers()) {
            Optional<DriverLocation> pos = positions.get(d.driverId());
            if (pos.isEmpty() || now.toEpochMilli() - pos.get().timestamp() > staleSeconds * 1000) continue;
            drivers.add(new AssignmentProblem.DriverSpec(d.driverId(), new LatLng(pos.get().lat(), pos.get().lon()),
                    d.capacity(), Duration.between(now, d.shiftEnd()).toSeconds()));
        }
        if (drivers.isEmpty()) return List.of();

        var specs = routes.stream().map(r -> new AssignmentProblem.RouteSpec(r.routeId().toString(),
                new LatLng(r.depotLat(), r.depotLon()), r.load(), r.durationS())).toList();
        long t0 = System.nanoTime();
        Map<String, String> result = solver.solve(new AssignmentProblem(drivers, specs, maxPickupM));
        assignmentSolve.record(Duration.ofNanos(System.nanoTime() - t0));

        List<Assignment> out = new ArrayList<>();
        for (var e : result.entrySet()) {
            UUID routeId = UUID.fromString(e.getKey());
            String driverId = e.getValue();
            // Both guards must pass; otherwise this pair is skipped and retried next round.
            if (!repo.markDriverBusy(driverId, routeId)) continue;
            if (!repo.markRouteAssigned(routeId, driverId, now)) throw new IllegalStateException("route vanished");
            var route = repo.findRoute(routeId).orElseThrow();
            var a = new Assignment(UUID.randomUUID(), routeId, driverId, route.zone(),
                    route.depotLat(), route.depotLon(), route.stops(), now);
            outbox.addEvent(Topics.ASSIGNMENTS, driverId, a);
            route.stops().forEach(s -> orderToAssignment.record(Duration.between(s.orderCreatedAt(), now)));
            out.add(a);
        }
        log.info("assignment round: routes={} drivers={} assigned={}", routes.size(), drivers.size(), out.size());
        return out;
    }

    @Transactional
    public void orderDelivered(UUID orderId, Instant at) {
        repo.markOrderDelivered(orderId, at);
    }

    @Transactional
    public void routeCompleted(String driverId, UUID routeId) {
        repo.markRouteCompleted(routeId);
        repo.markDriverAvailable(driverId, routeId);
    }

    /**
     * Re-routing: a driver broke down or went offline mid-route. Cancel the route, free its
     * undelivered orders, and send them back to the optimizer as URGENT so they are planned
     * immediately instead of waiting for the next batch window.
     *
     * @return ids of the orders sent for re-planning
     */
    @Transactional
    public List<UUID> driverUnavailable(String driverId) {
        Optional<UUID> current = repo.markDriverOffline(driverId);
        if (current.isEmpty()) return List.of();
        UUID routeId = current.get();
        var route = repo.findRoute(routeId);
        if (route.isEmpty() || !repo.markRouteCancelled(routeId)) return List.of();
        Set<UUID> released = new HashSet<>(repo.releaseUndelivered(routeId));
        Instant now = Instant.now();
        for (RoutePlan.Stop s : route.get().stops()) {
            if (!released.contains(s.orderId())) continue;
            String zone = Geohash.encode(new LatLng(s.lat(), s.lon()), Topics.ZONE_PRECISION);
            var replan = new OrderCreated(s.orderId(), zone, s.lat(), s.lon(), s.demand(), s.windowStart(),
                    s.windowEnd(), true, s.orderCreatedAt());
            outbox.addEvent(Topics.ORDERS_REPLAN, zone, replan);
        }
        log.info("driver {} unavailable: route {} cancelled, {} orders re-planned", driverId, routeId, released.size());
        return released.stream().collect(Collectors.toList());
    }

    /** Route time: planned arrival at the last stop plus a service stop, or distance/speed, whichever is larger. */
    private long estimateDurationS(RoutePlan.PlannedRoute r) {
        long lastEta = r.stops().isEmpty() ? 0 : r.stops().get(r.stops().size() - 1).etaOffsetS();
        return Math.max(lastEta + 120, Math.round(r.distanceM() / speedMps));
    }
}
