package dev.routeforge.common.events;

import java.time.Instant;
import java.util.UUID;

/**
 * Published by the order service through the transactional outbox.
 *
 * @param demand        units of vehicle capacity this order uses (for example parcels)
 * @param windowStart   earliest delivery time the customer accepts
 * @param windowEnd     latest delivery time; arriving after this counts as late
 * @param urgent        urgent orders skip the batch window and are planned at once
 */
public record OrderCreated(
        UUID orderId,
        String zone,
        double lat,
        double lon,
        int demand,
        Instant windowStart,
        Instant windowEnd,
        boolean urgent,
        Instant createdAt) {}
