package dev.routeforge.routing.vrp;

import dev.routeforge.routing.matrix.TravelMatrix;
import java.util.List;

/**
 * A Capacitated Vehicle Routing Problem with Time Windows (CVRPTW).
 *
 * <p>Node 0 in {@code matrix} is the depot; node i (1..n) is {@code stops.get(i-1)}.
 * Times are seconds after the plan starts (t = 0 when vehicles leave the depot).
 *
 * @param vehicles      how many vehicles (drivers) may be used
 * @param capacity      max total demand one vehicle can carry
 * @param serviceTimeS  seconds spent at each stop (parking, handing over)
 */
public record RoutingProblem(TravelMatrix matrix, List<StopSpec> stops, int vehicles, int capacity, long serviceTimeS) {

    /** @param windowStartS earliest arrival; @param windowEndS latest on-time arrival */
    public record StopSpec(int demand, long windowStartS, long windowEndS) {}

    public RoutingProblem {
        if (matrix.size() != stops.size() + 1) {
            throw new IllegalArgumentException("matrix must be (stops + 1) square, depot first");
        }
    }
}
