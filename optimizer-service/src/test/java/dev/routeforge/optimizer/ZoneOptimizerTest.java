package dev.routeforge.optimizer;

import static org.assertj.core.api.Assertions.assertThat;

import dev.routeforge.common.events.OrderCreated;
import dev.routeforge.common.events.RoutePlan;
import dev.routeforge.common.geo.Geohash;
import dev.routeforge.common.geo.LatLng;
import dev.routeforge.routing.matrix.HaversineMatrixProvider;
import dev.routeforge.routing.scenario.ScenarioGenerator;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ZoneOptimizerTest {
    @Test
    void everyOrderEndsUpInExactlyOneRouteOrDropped() {
        var optimizer = new ZoneOptimizer(new HaversineMatrixProvider(1.35, 6), new SimpleMeterRegistry(),
                500, true, 10, 12, 120);
        Instant now = Instant.parse("2026-01-01T10:00:00Z");
        var sc = ScenarioGenerator.generate(3, 30, 3_000, 12);
        String zone = Geohash.encode(sc.depot(), 5);
        List<OrderCreated> orders = new ArrayList<>();
        for (int i = 0; i < sc.points().size(); i++) {
            LatLng p = sc.points().get(i);
            var spec = sc.stops().get(i);
            orders.add(new OrderCreated(UUID.randomUUID(), zone, p.lat(), p.lon(), spec.demand(),
                    now.plusSeconds(spec.windowStartS()), now.plusSeconds(spec.windowEndS()), false, now));
        }
        var result = optimizer.optimize(zone, orders, now);

        long planned = result.plan().routes().stream().mapToLong(r -> r.stops().size()).sum();
        assertThat(planned + result.dropped().size()).isEqualTo(orders.size());
        assertThat(result.plan().routes()).allSatisfy(r -> {
            assertThat(r.load()).isLessThanOrEqualTo(12);
            // planned arrival times must never go backwards along a route
            List<Long> etas = r.stops().stream().map(RoutePlan.Stop::etaOffsetS).toList();
            assertThat(etas).isSorted();
        });
        assertThat(result.plan().solver()).isEqualTo("ortools");
    }
}
