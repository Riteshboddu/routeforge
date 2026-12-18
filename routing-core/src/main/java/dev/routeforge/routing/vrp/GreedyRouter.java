package dev.routeforge.routing.vrp;

import java.util.ArrayList;
import java.util.List;

/**
 * The baseline: nearest-neighbour routing.
 *
 * <p>For each vehicle in turn: start at the depot, repeatedly drive to the closest
 * unvisited stop that still fits in the vehicle, and stop when nothing fits. Then the next
 * vehicle starts. It ignores time windows entirely, like a dispatcher who just says
 * "go to whatever is closest next".
 *
 * <p>Complexity: each step scans all remaining stops, so O(n^2) for n stops. It is fast
 * and simple but short-sighted: a cheap move now can force a long detour later. That gap is
 * what the OR-Tools solver is measured against.
 */
public final class GreedyRouter implements Router {

    @Override
    public RoutingSolution solve(RoutingProblem p) {
        long start = System.nanoTime();
        int n = p.stops().size();
        long[][] d = p.matrix().distanceM();
        boolean[] visited = new boolean[n];
        int remaining = n;
        List<List<Integer>> routes = new ArrayList<>();

        for (int v = 0; v < p.vehicles() && remaining > 0; v++) {
            List<Integer> route = new ArrayList<>();
            int load = 0, current = 0; // matrix index; 0 = depot
            while (true) {
                int best = -1;
                long bestDist = Long.MAX_VALUE;
                for (int i = 0; i < n; i++) {
                    if (visited[i] || load + p.stops().get(i).demand() > p.capacity()) continue;
                    long dist = d[current][i + 1];
                    if (dist < bestDist) { bestDist = dist; best = i; }
                }
                if (best < 0) break;
                visited[best] = true;
                remaining--;
                load += p.stops().get(best).demand();
                route.add(best);
                current = best + 1;
            }
            routes.add(route);
        }
        List<Integer> dropped = new ArrayList<>();
        for (int i = 0; i < n; i++) if (!visited[i]) dropped.add(i);
        return new RoutingSolution(routes, dropped, "greedy", (System.nanoTime() - start) / 1_000_000);
    }
}
