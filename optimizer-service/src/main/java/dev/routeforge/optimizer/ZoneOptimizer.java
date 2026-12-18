package dev.routeforge.optimizer;

import dev.routeforge.common.events.OrderCreated;
import dev.routeforge.common.events.RoutePlan;
import dev.routeforge.common.geo.GeoMath;
import dev.routeforge.common.geo.Geohash;
import dev.routeforge.common.geo.LatLng;
import dev.routeforge.routing.matrix.MatrixProvider;
import dev.routeforge.routing.matrix.TravelMatrix;
import dev.routeforge.routing.scenario.ScenarioGenerator;
import dev.routeforge.routing.vrp.GreedyRouter;
import dev.routeforge.routing.vrp.OrToolsRouter;
import dev.routeforge.routing.vrp.RoutingProblem;
import dev.routeforge.routing.vrp.RoutingSolution;
import dev.routeforge.routing.vrp.SolutionEvaluator;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Turns one zone's batch of orders into a {@link RoutePlan}.
 *
 * <p>Steps: pick the hub nearest the zone, build the travel matrix (OSRM or fallback), solve
 * with OR-Tools under a time limit, fall back to greedy if OR-Tools finds nothing, and
 * convert the solution back into orders with planned arrival times.
 */
@Component
public class ZoneOptimizer {
    private static final Logger log = LoggerFactory.getLogger(ZoneOptimizer.class);

    /** What one solve produced: the plan, plus orders no vehicle could take (to retry later). */
    public record Result(RoutePlan plan, List<OrderCreated> dropped) {}

    private final MatrixProvider matrices;
    private final OrToolsRouter orTools;
    private final GreedyRouter greedy = new GreedyRouter();
    private final int capacity;
    private final long serviceTimeS;
    private final Timer solveTimer;
    private final Counter fallbacks;

    public ZoneOptimizer(MatrixProvider matrices, MeterRegistry metrics,
                         @Value("${routeforge.optimizer.time-limit-ms}") long timeLimitMs,
                         @Value("${routeforge.optimizer.guided-local-search}") boolean gls,
                         @Value("${routeforge.optimizer.late-penalty-per-second}") long latePenalty,
                         @Value("${routeforge.optimizer.vehicle-capacity}") int capacity,
                         @Value("${routeforge.optimizer.service-time-s}") long serviceTimeS) {
        this.matrices = matrices;
        this.orTools = new OrToolsRouter(timeLimitMs, gls, latePenalty);
        this.capacity = capacity;
        this.serviceTimeS = serviceTimeS;
        // p50/p95/p99 of solve time, visible at /actuator/prometheus as optimizer_solve_seconds.
        this.solveTimer = Timer.builder("optimizer.solve").publishPercentiles(0.5, 0.95, 0.99).register(metrics);
        this.fallbacks = metrics.counter("optimizer.fallback.greedy");
    }

    public Result optimize(String zone, List<OrderCreated> orders, Instant now) {
        LatLng depot = nearestHub(Geohash.decodeCenter(zone));
        List<LatLng> points = new ArrayList<>();
        points.add(depot);
        List<RoutingProblem.StopSpec> specs = new ArrayList<>();
        int totalDemand = 0;
        for (OrderCreated o : orders) {
            points.add(new LatLng(o.lat(), o.lon()));
            // Convert absolute windows to "seconds from now". A window already past becomes 0..0,
            // which the solver treats as "as soon as possible, already late".
            long ws = Math.max(0, o.windowStart().getEpochSecond() - now.getEpochSecond());
            long we = Math.max(0, o.windowEnd().getEpochSecond() - now.getEpochSecond());
            specs.add(new RoutingProblem.StopSpec(o.demand(), ws, Math.max(ws, we)));
            totalDemand += o.demand();
        }
        int vehicles = (int) Math.ceil(totalDemand / (double) capacity) + 1;
        TravelMatrix matrix = matrices.build(points);
        RoutingProblem problem = new RoutingProblem(matrix, specs, vehicles, capacity, serviceTimeS);

        long t0 = System.nanoTime();
        RoutingSolution solution = null;
        try {
            solution = orTools.solve(problem);
        } catch (RuntimeException e) {
            log.error("OR-Tools failed for zone {}, using greedy", zone, e);
        }
        if (solution == null) {
            fallbacks.increment();
            solution = greedy.solve(problem);
        }
        long solveMs = (System.nanoTime() - t0) / 1_000_000;
        solveTimer.record(solveMs, TimeUnit.MILLISECONDS);

        var metrics = SolutionEvaluator.evaluate(problem, solution);
        List<RoutePlan.PlannedRoute> routes = new ArrayList<>();
        for (int r = 0; r < solution.routes().size(); r++) {
            List<Integer> route = solution.routes().get(r);
            if (route.isEmpty()) continue;
            List<RoutePlan.Stop> stops = new ArrayList<>();
            int load = 0;
            for (int k = 0; k < route.size(); k++) {
                OrderCreated o = orders.get(route.get(k));
                load += o.demand();
                stops.add(new RoutePlan.Stop(o.orderId(), o.lat(), o.lon(), o.demand(), o.windowStart(),
                        o.windowEnd(), o.createdAt(), metrics.arrivalS().get(r).get(k)));
            }
            routes.add(new RoutePlan.PlannedRoute(UUID.randomUUID(), stops, metrics.routeDistanceM().get(r), load));
        }
        List<OrderCreated> dropped = solution.dropped().stream().map(orders::get).toList();
        log.info("zone={} orders={} routes={} dropped={} km={} onTime={} solver={} {}ms",
                zone, orders.size(), routes.size(), dropped.size(), metrics.totalDistanceM() / 1000.0,
                String.format("%.2f", metrics.onTimeRate()), solution.solver(), solveMs);
        var plan = new RoutePlan(UUID.randomUUID(), zone, depot.lat(), depot.lon(), routes, solution.solver(), solveMs, now);
        return new Result(plan, dropped);
    }

    static LatLng nearestHub(LatLng p) {
        return ScenarioGenerator.HUBS.stream()
                .min(Comparator.comparingDouble(h -> GeoMath.haversineMeters(h, p)))
                .orElseThrow();
    }
}
