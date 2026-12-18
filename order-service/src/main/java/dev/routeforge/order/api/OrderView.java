package dev.routeforge.order.api;

import java.time.Instant;
import java.util.UUID;

/** What the API returns for an order. */
public record OrderView(UUID id, String customerId, double lat, double lon, String zone, int demand,
                        Instant windowStart, Instant windowEnd, boolean urgent, String status,
                        String driverId, Instant assignedAt, Instant deliveredAt, Instant createdAt) {}
