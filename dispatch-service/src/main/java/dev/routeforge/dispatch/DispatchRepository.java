package dev.routeforge.dispatch;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.routeforge.common.events.RoutePlan;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** All SQL for drivers, routes and route_orders. */
@Repository
public class DispatchRepository {
    public record PendingRoute(UUID routeId, double depotLat, double depotLon, int load, long durationS) {}
    public record AvailableDriver(String driverId, int capacity, Instant shiftEnd) {}
    public record RouteRow(UUID routeId, String zone, String status, String driverId, double depotLat, double depotLon,
                           List<RoutePlan.Stop> stops) {}

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public DispatchRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    // ---------- drivers ----------

    /** Registers a driver or, if it exists, puts it back on shift. */
    public void upsertDriver(String driverId, int capacity, Instant shiftEnd) {
        jdbc.sql("""
                        INSERT INTO drivers (driver_id, capacity, shift_end) VALUES (:id, :cap, :end)
                        ON CONFLICT (driver_id) DO UPDATE SET capacity = :cap, shift_end = :end,
                            status = CASE WHEN drivers.status = 'OFFLINE' THEN 'AVAILABLE' ELSE drivers.status END,
                            updated_at = now()
                        """)
                .param("id", driverId).param("cap", capacity).param("end", Timestamp.from(shiftEnd)).update();
    }

    public List<AvailableDriver> lockAvailableDrivers() {
        return jdbc.sql("""
                        SELECT driver_id, capacity, shift_end FROM drivers
                        WHERE status = 'AVAILABLE' AND shift_end > now()
                        FOR UPDATE SKIP LOCKED
                        """)
                .query((rs, i) -> new AvailableDriver(rs.getString(1), rs.getInt(2), rs.getTimestamp(3).toInstant()))
                .list();
    }

    /** Conditional update = optimistic guard: only succeeds if the driver is still AVAILABLE. */
    public boolean markDriverBusy(String driverId, UUID routeId) {
        return jdbc.sql("""
                        UPDATE drivers SET status = 'BUSY', current_route = :r, updated_at = now()
                        WHERE driver_id = :d AND status = 'AVAILABLE'
                        """)
                .param("d", driverId).param("r", routeId).update() == 1;
    }

    public void markDriverAvailable(String driverId, UUID finishedRoute) {
        jdbc.sql("""
                        UPDATE drivers SET status = 'AVAILABLE', current_route = NULL, updated_at = now()
                        WHERE driver_id = :d AND status = 'BUSY' AND current_route = :r
                        """)
                .param("d", driverId).param("r", finishedRoute).update();
    }

    /** @return the route the driver was on, if any */
    public Optional<UUID> markDriverOffline(String driverId) {
        Optional<UUID> current = jdbc.sql("SELECT current_route FROM drivers WHERE driver_id = :d FOR UPDATE")
                .param("d", driverId).query(UUID.class).optional();
        jdbc.sql("UPDATE drivers SET status = 'OFFLINE', current_route = NULL, updated_at = now() WHERE driver_id = :d")
                .param("d", driverId).update();
        return current;
    }

    public List<java.util.Map<String, Object>> listDrivers() {
        return jdbc.sql("SELECT driver_id, capacity, status, current_route, shift_end FROM drivers ORDER BY driver_id")
                .query().listOfRows();
    }

    // ---------- routes ----------

    /** @return false if a route with this id already exists (the plan was delivered twice) */
    public boolean insertRoute(UUID routeId, UUID planId, String zone, double depotLat, double depotLon, int load,
                            long durationS, double distanceM, List<RoutePlan.Stop> stops) {
        return jdbc.sql("""
                        INSERT INTO routes (route_id, plan_id, zone, depot, load, duration_s, distance_m, stops)
                        VALUES (:id, :plan, :zone, ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography,
                                :load, :dur, :dist, :stops::jsonb)
                        ON CONFLICT (route_id) DO NOTHING
                        """)
                .param("id", routeId).param("plan", planId).param("zone", zone).param("lon", depotLon)
                .param("lat", depotLat).param("load", load).param("dur", durationS).param("dist", distanceM)
                .param("stops", write(stops)).update() == 1;
    }

    /**
     * Tries to claim an order for a route. Returns false if another live route already owns it
     * (a duplicate or replayed plan). The PRIMARY KEY makes this race-free.
     */
    public boolean claimOrder(UUID orderId, UUID routeId) {
        return jdbc.sql("INSERT INTO route_orders (order_id, route_id) VALUES (:o, :r) ON CONFLICT (order_id) DO NOTHING")
                .param("o", orderId).param("r", routeId).update() == 1;
    }

    public List<PendingRoute> lockPendingRoutes(int limit) {
        return jdbc.sql("""
                        SELECT route_id, ST_Y(depot::geometry), ST_X(depot::geometry), load, duration_s FROM routes
                        WHERE status = 'PENDING' ORDER BY created_at LIMIT :n
                        FOR UPDATE SKIP LOCKED
                        """)
                .param("n", limit)
                .query((rs, i) -> new PendingRoute(rs.getObject(1, UUID.class), rs.getDouble(2), rs.getDouble(3),
                        rs.getInt(4), rs.getLong(5)))
                .list();
    }

    public boolean markRouteAssigned(UUID routeId, String driverId, Instant at) {
        return jdbc.sql("""
                        UPDATE routes SET status = 'ASSIGNED', driver_id = :d, assigned_at = :at
                        WHERE route_id = :r AND status = 'PENDING'
                        """)
                .param("r", routeId).param("d", driverId).param("at", Timestamp.from(at)).update() == 1;
    }

    public boolean markRouteCompleted(UUID routeId) {
        return jdbc.sql("UPDATE routes SET status = 'COMPLETED' WHERE route_id = :r AND status = 'ASSIGNED'")
                .param("r", routeId).update() == 1;
    }

    public boolean markRouteCancelled(UUID routeId) {
        return jdbc.sql("UPDATE routes SET status = 'CANCELLED' WHERE route_id = :r AND status IN ('PENDING','ASSIGNED')")
                .param("r", routeId).update() == 1;
    }

    /** Frees the undelivered orders of a cancelled route so they can be planned again. */
    public List<UUID> releaseUndelivered(UUID routeId) {
        return jdbc.sql("DELETE FROM route_orders WHERE route_id = :r AND delivered_at IS NULL RETURNING order_id")
                .param("r", routeId).query(UUID.class).list();
    }

    public void markOrderDelivered(UUID orderId, Instant at) {
        jdbc.sql("UPDATE route_orders SET delivered_at = :at WHERE order_id = :o AND delivered_at IS NULL")
                .param("o", orderId).param("at", Timestamp.from(at)).update();
    }

    public Optional<RouteRow> findRoute(UUID routeId) {
        return jdbc.sql(ROUTE_SELECT + " WHERE route_id = :r").param("r", routeId)
                .query((rs, i) -> mapRoute(rs)).optional();
    }

    public List<RouteRow> activeRoutes() {
        return jdbc.sql(ROUTE_SELECT + " WHERE status IN ('PENDING','ASSIGNED') ORDER BY created_at")
                .query((rs, i) -> mapRoute(rs)).list();
    }

    private static final String ROUTE_SELECT = """
            SELECT route_id, zone, status, driver_id, ST_Y(depot::geometry) lat, ST_X(depot::geometry) lon,
                   stops::text stops FROM routes""";

    private RouteRow mapRoute(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new RouteRow(rs.getObject("route_id", UUID.class), rs.getString("zone"), rs.getString("status"),
                rs.getString("driver_id"), rs.getDouble("lat"), rs.getDouble("lon"), read(rs.getString("stops")));
    }

    private String write(Object o) {
        try {
            return json.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private List<RoutePlan.Stop> read(String s) {
        try {
            return json.readValue(s, new TypeReference<>() {});
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
