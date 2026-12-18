package dev.routeforge.routing.vrp;

import java.util.ArrayList;
import java.util.List;

/**
 * Scores any solution the same way, so greedy and OR-Tools are compared fairly.
 * It "drives" each route: leave the depot at t=0, travel, wait if early, serve, and
 * finally return to the depot.
 */
public final class SolutionEvaluator {

    /**
     * @param totalDistanceM  all routes including the drive back to the depot
     * @param onTimeStops     stops reached at or before their window end
     * @param totalStops      every stop in the problem (dropped stops count as not on time)
     * @param arrivalS        arrivalS.get(r).get(k) = arrival time at the k-th stop of route r
     */
    public record Metrics(long totalDistanceM, int onTimeStops, int lateStops, int droppedStops,
                          int totalStops, int vehiclesUsed, List<List<Long>> arrivalS, List<Long> routeDistanceM) {
        public double onTimeRate() { return totalStops == 0 ? 1.0 : (double) onTimeStops / totalStops; }
    }

    private SolutionEvaluator() {}

    public static Metrics evaluate(RoutingProblem p, RoutingSolution s) {
        long[][] d = p.matrix().distanceM();
        long[][] t = p.matrix().durationS();
        long total = 0;
        int onTime = 0, late = 0, used = 0;
        List<List<Long>> arrivals = new ArrayList<>();
        List<Long> routeDist = new ArrayList<>();
        for (List<Integer> route : s.routes()) {
            List<Long> arr = new ArrayList<>();
            if (route.isEmpty()) { arrivals.add(arr); routeDist.add(0L); continue; }
            used++;
            int prev = 0; // depot
            long clock = 0, dist = 0;
            for (int stopIdx : route) {
                int node = stopIdx + 1;
                clock += t[prev][node];
                dist += d[prev][node];
                RoutingProblem.StopSpec spec = p.stops().get(stopIdx);
                clock = Math.max(clock, spec.windowStartS()); // wait if early
                arr.add(clock);
                if (clock <= spec.windowEndS()) onTime++; else late++;
                clock += p.serviceTimeS();
                prev = node;
            }
            dist += d[prev][0]; // back to the depot
            total += dist;
            arrivals.add(arr);
            routeDist.add(dist);
        }
        return new Metrics(total, onTime, late, s.dropped().size(), p.stops().size(), used, arrivals, routeDist);
    }
}
