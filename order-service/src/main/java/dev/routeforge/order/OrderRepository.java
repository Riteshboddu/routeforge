package dev.routeforge.order;

import dev.routeforge.order.api.OrderView;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * All SQL for orders lives here. We use plain SQL (JdbcClient) rather than an ORM so every
 * query is visible and explainable, including the PostGIS ones.
 */
@Repository
public class OrderRepository {
    private static final String SELECT = """
            SELECT id, customer_id, ST_Y(location::geometry) AS lat, ST_X(location::geometry) AS lon,
                   zone, demand, window_start, window_end, urgent, status, driver_id,
                   assigned_at, delivered_at, created_at
            FROM orders
            """;

    private final JdbcClient jdbc;

    public OrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Inserts the order unless one with this idempotency key exists.
     * {@code ON CONFLICT DO NOTHING} makes the check-and-insert a single atomic statement,
     * so two concurrent retries cannot both create an order (no race between SELECT and INSERT).
     *
     * @return true if a new row was inserted
     */
    public boolean insertIfAbsent(UUID id, String idempotencyKey, String customerId, double lat, double lon,
                                  String zone, int demand, Instant windowStart, Instant windowEnd, boolean urgent,
                                  Instant createdAt) {
        int rows = jdbc.sql("""
                        INSERT INTO orders (id, idempotency_key, customer_id, location, zone, demand,
                                            window_start, window_end, urgent, created_at)
                        VALUES (:id, :key, :customer, ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography,
                                :zone, :demand, :ws, :we, :urgent, :created)
                        ON CONFLICT (idempotency_key) DO NOTHING
                        """)
                .param("id", id).param("key", idempotencyKey).param("customer", customerId)
                .param("lon", lon).param("lat", lat).param("zone", zone).param("demand", demand)
                .param("ws", Timestamp.from(windowStart)).param("we", Timestamp.from(windowEnd))
                .param("urgent", urgent).param("created", Timestamp.from(createdAt))
                .update();
        return rows == 1;
    }

    public Optional<OrderView> findById(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = :id").param("id", id).query(OrderRepository::map).optional();
    }

    public Optional<OrderView> findByIdempotencyKey(String key) {
        return jdbc.sql(SELECT + " WHERE idempotency_key = :k").param("k", key).query(OrderRepository::map).optional();
    }

    /**
     * Orders within {@code radiusM} metres, nearest first. ST_DWithin on geography uses the
     * GiST index; ordering by the {@code <->} operator is an index-assisted nearest-neighbour search.
     */
    public List<OrderView> findNear(double lat, double lon, double radiusM, String status, int limit) {
        return jdbc.sql(SELECT + """
                         WHERE ST_DWithin(location, ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography, :r)
                           AND (:status::text IS NULL OR status = :status)
                         ORDER BY location <-> ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography
                         LIMIT :limit
                        """)
                .param("lat", lat).param("lon", lon).param("r", radiusM)
                .param("status", status).param("limit", limit)
                .query(OrderRepository::map).list();
    }

    /**
     * Marks orders as assigned. The {@code assigned_at < :at} guard makes this idempotent AND
     * order-safe: replaying an old assignment message can never overwrite a newer one.
     */
    public int markAssigned(List<UUID> ids, String driverId, Instant assignedAt) {
        return jdbc.sql("""
                        UPDATE orders SET status = 'ASSIGNED', driver_id = :driver, assigned_at = :at
                        WHERE id = ANY(:ids) AND status <> 'DELIVERED'
                          AND (assigned_at IS NULL OR assigned_at < :at)
                        """)
                .param("driver", driverId).param("at", Timestamp.from(assignedAt))
                .param("ids", ids.toArray(UUID[]::new))
                .update();
    }

    public int markDelivered(UUID id, Instant at) {
        return jdbc.sql("UPDATE orders SET status = 'DELIVERED', delivered_at = :at WHERE id = :id AND status <> 'DELIVERED'")
                .param("id", id).param("at", Timestamp.from(at)).update();
    }

    /**
     * Headline numbers for the README, computed by the database itself.
     * percentile_cont is an exact percentile over the rows (not an estimate).
     */
    public Map<String, Object> stats(Instant since) {
        return jdbc.sql("""
                        SELECT count(*)                                              AS total,
                               count(*) FILTER (WHERE status = 'PENDING')           AS pending,
                               count(*) FILTER (WHERE status = 'ASSIGNED')          AS assigned,
                               count(*) FILTER (WHERE status = 'DELIVERED')         AS delivered,
                               count(*) FILTER (WHERE delivered_at <= window_end)   AS delivered_on_time,
                               percentile_cont(0.50) WITHIN GROUP (ORDER BY EXTRACT(EPOCH FROM assigned_at - created_at) * 1000)
                                   FILTER (WHERE assigned_at IS NOT NULL)           AS assign_latency_p50_ms,
                               percentile_cont(0.99) WITHIN GROUP (ORDER BY EXTRACT(EPOCH FROM assigned_at - created_at) * 1000)
                                   FILTER (WHERE assigned_at IS NOT NULL)           AS assign_latency_p99_ms
                        FROM orders WHERE created_at >= :since
                        """)
                .param("since", Timestamp.from(since))
                .query().singleRow();
    }

    private static OrderView map(ResultSet rs, int rowNum) throws SQLException {
        return new OrderView(
                rs.getObject("id", UUID.class), rs.getString("customer_id"), rs.getDouble("lat"), rs.getDouble("lon"),
                rs.getString("zone"), rs.getInt("demand"), ts(rs, "window_start"), ts(rs, "window_end"),
                rs.getBoolean("urgent"), rs.getString("status"), rs.getString("driver_id"),
                ts(rs, "assigned_at"), ts(rs, "delivered_at"), ts(rs, "created_at"));
    }

    private static Instant ts(ResultSet rs, String col) throws SQLException {
        Timestamp t = rs.getTimestamp(col);
        return t == null ? null : t.toInstant();
    }
}
