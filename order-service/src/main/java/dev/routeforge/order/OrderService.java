package dev.routeforge.order;

import dev.routeforge.common.events.OrderCreated;
import dev.routeforge.common.events.Topics;
import dev.routeforge.common.geo.Geohash;
import dev.routeforge.common.geo.LatLng;
import dev.routeforge.order.api.CreateOrderRequest;
import dev.routeforge.order.api.OrderView;
import dev.routeforge.outbox.OutboxRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Business logic for creating orders. */
@Service
public class OrderService {
    /** Result of a create call: the order, and whether this call created it. */
    public record CreateResult(OrderView order, boolean created) {}

    private final OrderRepository orders;
    private final OutboxRepository outbox;
    private final Clock clock;

    public OrderService(OrderRepository orders, OutboxRepository outbox) {
        this.orders = orders;
        this.outbox = outbox;
        this.clock = Clock.systemUTC();
    }

    /**
     * Creates an order and its outbox event in ONE database transaction.
     * {@code @Transactional} means: if anything below throws, both inserts are rolled back.
     *
     * <p>Idempotency: a retry with the same key returns the original order (and
     * {@code created=false}) instead of creating a duplicate. Payment and order APIs at
     * large companies work this way because clients retry on timeouts.
     */
    @Transactional
    public CreateResult create(String idempotencyKey, CreateOrderRequest req) {
        if (!req.windowEnd().isAfter(req.windowStart())) {
            throw new IllegalArgumentException("windowEnd must be after windowStart");
        }
        UUID id = UUID.randomUUID();
        String zone = Geohash.encode(new LatLng(req.lat(), req.lon()), Topics.ZONE_PRECISION);
        Instant now = clock.instant();

        boolean inserted = orders.insertIfAbsent(id, idempotencyKey, req.customerId(), req.lat(), req.lon(), zone,
                req.demand(), req.windowStart(), req.windowEnd(), req.urgent(), now);
        if (!inserted) {
            return new CreateResult(orders.findByIdempotencyKey(idempotencyKey).orElseThrow(), false);
        }

        var event = new OrderCreated(id, zone, req.lat(), req.lon(), req.demand(), req.windowStart(),
                req.windowEnd(), req.urgent(), now);
        // Kafka key = zone, so all orders of one zone go to the same partition (and optimizer).
        outbox.addEvent(Topics.ORDERS_CREATED, zone, event);
        return new CreateResult(orders.findById(id).orElseThrow(), true);
    }
}
