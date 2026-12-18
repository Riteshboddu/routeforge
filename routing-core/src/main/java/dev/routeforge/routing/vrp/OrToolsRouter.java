package dev.routeforge.routing.vrp;

import com.google.ortools.Loader;
import com.google.ortools.constraintsolver.Assignment;
import com.google.ortools.constraintsolver.FirstSolutionStrategy;
import com.google.ortools.constraintsolver.LocalSearchMetaheuristic;
import com.google.ortools.constraintsolver.RoutingDimension;
import com.google.ortools.constraintsolver.RoutingIndexManager;
import com.google.ortools.constraintsolver.RoutingModel;
import com.google.ortools.constraintsolver.RoutingSearchParameters;
import com.google.ortools.constraintsolver.main;
import com.google.protobuf.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Solves CVRPTW with Google OR-Tools' routing library.
 *
 * <h2>How the model is built</h2>
 * <ol>
 *   <li><b>Arc cost</b>: the cost of driving i to j is the road distance in metres. The
 *       solver minimizes the sum over all arcs used.</li>
 *   <li><b>Capacity dimension</b>: a running total of demand along each route, capped at the
 *       vehicle capacity. A "dimension" in OR-Tools is any quantity that accumulates along
 *       a route (load, time, distance).</li>
 *   <li><b>Time dimension</b>: travel time plus service time accumulates along the route.
 *       Arriving before a window opens is allowed (the "slack" lets the driver wait).
 *       Arriving after a window closes is allowed but penalised per second late: a SOFT
 *       upper bound. With hard windows, one impossible order would make the whole batch
 *       infeasible; soft windows always give an answer and let us measure lateness.</li>
 *   <li><b>Disjunctions</b>: every stop may be dropped for a big penalty. That keeps the
 *       model feasible when there are too few vehicles; dropped stops go back for re-planning.</li>
 * </ol>
 *
 * <h2>How it searches</h2>
 * VRP is NP-hard (it contains the travelling salesman problem), so exact solutions do not
 * scale past a few dozen stops. OR-Tools builds a first solution with a cheap heuristic
 * (PATH_CHEAPEST_ARC: extend each route with the cheapest next arc), then improves it with
 * local search (moving, swapping and reversing stops). Guided Local Search penalises
 * features of local optima to escape them. Because GLS keeps improving until the clock
 * runs out, we always set a hard time limit; the solve time is then roughly that limit.
 */
public final class OrToolsRouter implements Router {
    static {
        Loader.loadNativeLibraries(); // loads the C++ library bundled inside the jar
    }

    private final long timeLimitMs;
    private final boolean guidedLocalSearch;
    private final long latePenaltyPerSecond;
    private final long dropPenalty;

    /**
     * @param timeLimitMs           hard cap on solve time
     * @param guidedLocalSearch     true = GLS (better routes, uses the full time limit);
     *                              false = stop at the first local optimum (faster, worse)
     * @param latePenaltyPerSecond  cost added per second of lateness, in "metres" (cost units)
     */
    public OrToolsRouter(long timeLimitMs, boolean guidedLocalSearch, long latePenaltyPerSecond) {
        this.timeLimitMs = timeLimitMs;
        this.guidedLocalSearch = guidedLocalSearch;
        this.latePenaltyPerSecond = latePenaltyPerSecond;
        this.dropPenalty = 10_000_000; // ~10,000 km: only drop a stop if there is truly no room
    }

    public OrToolsRouter() {
        this(1_000, true, 10);
    }

    @Override
    public RoutingSolution solve(RoutingProblem p) {
        long start = System.nanoTime();
        int nodes = p.stops().size() + 1;
        long[][] dist = p.matrix().distanceM();
        long[][] time = p.matrix().durationS();
        long[] demand = new long[nodes];
        for (int i = 1; i < nodes; i++) demand[i] = p.stops().get(i - 1).demand();

        RoutingIndexManager manager = new RoutingIndexManager(nodes, p.vehicles(), 0);
        RoutingModel routing = new RoutingModel(manager);

        // 1. Arc cost = distance. OR-Tools works with internal "indices", so translate to nodes.
        int distCb = routing.registerTransitCallback((long fromIdx, long toIdx) ->
                dist[manager.indexToNode(fromIdx)][manager.indexToNode(toIdx)]);
        routing.setArcCostEvaluatorOfAllVehicles(distCb);

        // 2. Capacity.
        int demandCb = routing.registerUnaryTransitCallback((long fromIdx) -> demand[manager.indexToNode(fromIdx)]);
        long[] capacities = new long[p.vehicles()];
        java.util.Arrays.fill(capacities, p.capacity());
        routing.addDimensionWithVehicleCapacity(demandCb, 0, capacities, true, "Capacity");

        // 3. Time: service at the 'from' stop, then travel. Depot has no service time.
        long service = p.serviceTimeS();
        int timeCb = routing.registerTransitCallback((long fromIdx, long toIdx) -> {
            int from = manager.indexToNode(fromIdx);
            int to = manager.indexToNode(toIdx);
            return (from == 0 ? 0 : service) + time[from][to];
        });
        long horizon = 24 * 3600;
        routing.addDimension(timeCb, horizon /* max waiting slack */, horizon, true /* start at t=0 */, "Time");
        RoutingDimension timeDim = routing.getMutableDimension("Time");
        for (int node = 1; node < nodes; node++) {
            RoutingProblem.StopSpec s = p.stops().get(node - 1);
            long index = manager.nodeToIndex(node);
            timeDim.cumulVar(index).setMin(s.windowStartS());                      // hard: cannot deliver early
            timeDim.setCumulVarSoftUpperBound(index, s.windowEndS(), latePenaltyPerSecond); // soft: late costs extra
            // 4. Allow dropping this stop for a large penalty.
            routing.addDisjunction(new long[] {index}, dropPenalty);
        }

        RoutingSearchParameters params = main.defaultRoutingSearchParameters().toBuilder()
                .setFirstSolutionStrategy(FirstSolutionStrategy.Value.PATH_CHEAPEST_ARC)
                .setLocalSearchMetaheuristic(guidedLocalSearch
                        ? LocalSearchMetaheuristic.Value.GUIDED_LOCAL_SEARCH
                        : LocalSearchMetaheuristic.Value.GREEDY_DESCENT)
                .setTimeLimit(Duration.newBuilder()
                        .setSeconds(timeLimitMs / 1000)
                        .setNanos((int) ((timeLimitMs % 1000) * 1_000_000)))
                .build();

        Assignment solution = routing.solveWithParameters(params);
        long elapsed = (System.nanoTime() - start) / 1_000_000;
        if (solution == null) {
            // No solution in time. The caller (ZoneOptimizer) falls back to the greedy router.
            return null;
        }

        List<List<Integer>> routes = new ArrayList<>();
        for (int v = 0; v < p.vehicles(); v++) {
            List<Integer> route = new ArrayList<>();
            long index = routing.start(v);
            while (!routing.isEnd(index)) {
                int node = manager.indexToNode(index);
                if (node != 0) route.add(node - 1);
                index = solution.value(routing.nextVar(index));
            }
            routes.add(route);
        }
        List<Integer> dropped = new ArrayList<>();
        for (int node = 1; node < nodes; node++) {
            long index = manager.nodeToIndex(node);
            if (solution.value(routing.nextVar(index)) == index) dropped.add(node - 1); // points to itself = unvisited
        }
        return new RoutingSolution(routes, dropped, "ortools", elapsed);
    }
}
