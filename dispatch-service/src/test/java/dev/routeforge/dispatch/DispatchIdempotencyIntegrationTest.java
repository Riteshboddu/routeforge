package dev.routeforge.dispatch;

import static org.assertj.core.api.Assertions.assertThat;

import dev.routeforge.common.events.RoutePlan;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Proves the "an order is never assigned to two drivers" guarantee against a real database:
 * a plan delivered twice, and a re-solved plan that groups the same orders differently,
 * must both leave every order on exactly one live route.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = "routeforge.dispatch.assign-every-ms=3600000") // keep the scheduler out of the way
class DispatchIdempotencyIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"));

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:3.9.1");

    @Autowired DispatchService service;
    @Autowired JdbcClient jdbc;

    private static RoutePlan.Stop stop(UUID orderId, int i) {
        Instant now = Instant.now();
        return new RoutePlan.Stop(orderId, 12.93 + i * 0.001, 77.62, 1, now, now.plusSeconds(3600), now, i * 60L);
    }

    private static RoutePlan plan(List<List<UUID>> groups) {
        List<RoutePlan.PlannedRoute> routes = new ArrayList<>();
        int i = 0;
        for (List<UUID> g : groups) {
            List<RoutePlan.Stop> stops = new ArrayList<>();
            for (UUID id : g) stops.add(stop(id, i++));
            routes.add(new RoutePlan.PlannedRoute(UUID.randomUUID(), stops, 5_000, stops.size()));
        }
        return new RoutePlan(UUID.randomUUID(), "tdr1w", 12.9352, 77.6245, routes, "ortools", 10, Instant.now());
    }

    private long liveRoutesContaining(UUID orderId) {
        return jdbc.sql("""
                        SELECT count(*) FROM routes r
                        WHERE r.status IN ('PENDING','ASSIGNED')
                          AND r.stops @> jsonb_build_array(jsonb_build_object('orderId', :id::text))
                        """).param("id", orderId.toString()).query(Long.class).single();
    }

    @Test
    void duplicateAndReshuffledPlansNeverDoubleBookAnOrder() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID(), d = UUID.randomUUID();
        RoutePlan first = plan(List.of(List.of(a, b), List.of(c, d)));

        service.acceptPlan(first);
        service.acceptPlan(first);                                        // exact duplicate (Kafka redelivery)
        service.acceptPlan(plan(List.of(List.of(a, c), List.of(b, d)))); // optimizer replay, different grouping

        for (UUID id : List.of(a, b, c, d)) {
            assertThat(liveRoutesContaining(id)).as("live routes containing %s", id).isEqualTo(1);
        }
        assertThat(jdbc.sql("SELECT count(*) FROM route_orders WHERE order_id = ANY(:ids)")
                .param("ids", new UUID[] {a, b, c, d}).query(Long.class).single()).isEqualTo(4);
    }

    @Test
    void newOrdersInAReplayedPlanAreKept() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), fresh = UUID.randomUUID();
        service.acceptPlan(plan(List.of(List.of(a, b))));
        var stored = service.acceptPlan(plan(List.of(List.of(a, fresh)))); // 'a' is taken, 'fresh' is new
        assertThat(stored).hasSize(1);
        assertThat(stored.get(0).stops()).extracting(RoutePlan.Stop::orderId).containsExactly(fresh);
        assertThat(liveRoutesContaining(a)).isEqualTo(1);
    }
}
