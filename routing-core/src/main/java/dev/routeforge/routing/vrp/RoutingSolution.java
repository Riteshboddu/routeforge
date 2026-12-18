package dev.routeforge.routing.vrp;

import java.util.List;

/**
 * Routes as lists of stop indices (0-based into {@link RoutingProblem#stops()}, NOT matrix
 * indices). Stops no vehicle could take are listed in {@code dropped}.
 */
public record RoutingSolution(List<List<Integer>> routes, List<Integer> dropped, String solver, long solveMs) {}
