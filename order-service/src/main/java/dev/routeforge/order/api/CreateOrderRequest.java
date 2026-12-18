package dev.routeforge.order.api;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

/** JSON body of POST /orders. Bean Validation rejects bad input with HTTP 400 before our code runs. */
public record CreateOrderRequest(
        @NotBlank String customerId,
        @DecimalMin("-90") @DecimalMax("90") double lat,
        @DecimalMin("-180") @DecimalMax("180") double lon,
        @Min(1) @Max(50) int demand,
        @NotNull Instant windowStart,
        @NotNull Instant windowEnd,
        boolean urgent) {}
