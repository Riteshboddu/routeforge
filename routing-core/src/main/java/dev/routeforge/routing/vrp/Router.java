package dev.routeforge.routing.vrp;

/** Anything that can solve a {@link RoutingProblem}. Two implementations: greedy and OR-Tools. */
public interface Router {
    RoutingSolution solve(RoutingProblem problem);
}
