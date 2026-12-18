package dev.routeforge.bench;

import dev.routeforge.routing.matrix.HaversineMatrixProvider;
import dev.routeforge.routing.matrix.MatrixProvider;
import dev.routeforge.routing.matrix.OsrmMatrixProvider;
import dev.routeforge.routing.matrix.TravelMatrix;
import dev.routeforge.routing.scenario.ScenarioGenerator;
import dev.routeforge.routing.vrp.GreedyRouter;
import dev.routeforge.routing.vrp.OrToolsRouter;
import dev.routeforge.routing.vrp.RoutingProblem;
import dev.routeforge.routing.vrp.RoutingSolution;
import dev.routeforge.routing.vrp.SolutionEvaluator;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Greedy nearest-neighbour vs OR-Tools on the same seeded scenarios.
 *
 * <pre>
 * ./gradlew :bench:optimizer                                  # 50 scenarios x 100 stops, 1 s limit
 * ./gradlew :bench:optimizer -Pargs="--time-limit-ms 2000"
 * ./gradlew :bench:optimizer -Pargs="--osrm http://localhost:5000"   # real road distances
 * </pre>
 *
 * For every scenario both routers get the identical travel matrix, and both solutions are
 * scored by the same {@link SolutionEvaluator}. Raw per-scenario rows go to a CSV so anyone
 * can check the summary. Distances include the return trip to the hub.
 *
 * <p>Important when quoting: "solve time" for OR-Tools with Guided Local Search is close to
 * the time limit BY DESIGN (it keeps improving until time runs out). Quote it together with
 * the limit, e.g. "X% shorter routes with a 1 s solve budget for 100-stop zones".
 */
public final class OptimizerBenchmark {

    public static void main(String[] argv) throws IOException {
        Args a = new Args(argv);
        int scenarios = a.i("scenarios", 50);
        int stops = a.i("stops", 100);
        long timeLimit = a.l("time-limit-ms", 1000);
        int capacity = a.i("capacity", 12);
        double radius = a.d("radius-m", 4000);
        long seed0 = a.l("seed", 1000);
        String osrm = a.s("osrm", "");
        boolean gls = !"false".equals(a.s("gls", "true"));

        MatrixProvider haversine = new HaversineMatrixProvider(1.35, 6.0);
        MatrixProvider matrices = osrm.isEmpty() ? haversine : new OsrmMatrixProvider(osrm, haversine);
        var greedy = new GreedyRouter();
        var orTools = new OrToolsRouter(timeLimit, gls, 10);

        System.out.printf("Optimizer benchmark: %d scenarios x %d stops, capacity %d, radius %.0f m, "
                        + "time limit %d ms, GLS %s, distances from %s%n",
                scenarios, stops, capacity, radius, timeLimit, gls, osrm.isEmpty() ? "haversine x 1.35" : "OSRM");

        Path out = Path.of("bench/results/optimizer-" + KalmanBenchmark.stamp() + ".csv");
        Files.createDirectories(out.getParent());
        List<Double> savedPct = new ArrayList<>(), gOnTime = new ArrayList<>(), oOnTime = new ArrayList<>(),
                gSolve = new ArrayList<>(), oSolve = new ArrayList<>(), gKm = new ArrayList<>(), oKm = new ArrayList<>();
        int fallbacks = 0;

        try (PrintWriter csv = new PrintWriter(Files.newBufferedWriter(out))) {
            csv.println("seed,stops,vehicles,greedy_km,ortools_km,saved_pct,greedy_on_time,ortools_on_time,"
                    + "greedy_dropped,ortools_dropped,greedy_vehicles,ortools_vehicles,greedy_ms,ortools_ms");
            for (int i = 0; i < scenarios; i++) {
                long seed = seed0 + i;
                var sc = ScenarioGenerator.generate(seed, stops, radius, capacity);
                TravelMatrix m = matrices.build(sc.allPoints());
                var problem = new RoutingProblem(m, sc.stops(), sc.vehicles(), capacity, 120);

                RoutingSolution g = greedy.solve(problem);
                RoutingSolution o = orTools.solve(problem);
                if (o == null) { fallbacks++; continue; }
                var gm = SolutionEvaluator.evaluate(problem, g);
                var om = SolutionEvaluator.evaluate(problem, o);
                double saved = 100.0 * (gm.totalDistanceM() - om.totalDistanceM()) / gm.totalDistanceM();

                savedPct.add(saved);
                gOnTime.add(gm.onTimeRate() * 100);
                oOnTime.add(om.onTimeRate() * 100);
                gSolve.add((double) g.solveMs());
                oSolve.add((double) o.solveMs());
                gKm.add(gm.totalDistanceM() / 1000.0);
                oKm.add(om.totalDistanceM() / 1000.0);
                csv.printf("%d,%d,%d,%.3f,%.3f,%.2f,%.4f,%.4f,%d,%d,%d,%d,%d,%d%n", seed, stops, sc.vehicles(),
                        gm.totalDistanceM() / 1000.0, om.totalDistanceM() / 1000.0, saved, gm.onTimeRate(),
                        om.onTimeRate(), gm.droppedStops(), om.droppedStops(), gm.vehiclesUsed(), om.vehiclesUsed(),
                        g.solveMs(), o.solveMs());
                System.out.printf("  seed %d: greedy %.1f km (%.0f%% on time), OR-Tools %.1f km (%.0f%% on time)%n",
                        seed, gm.totalDistanceM() / 1000.0, gm.onTimeRate() * 100, om.totalDistanceM() / 1000.0,
                        om.onTimeRate() * 100);
            }
        }

        System.out.println();
        System.out.println("=== Summary (copy these into the README, with the command you ran) ===");
        System.out.printf("Total distance   greedy %.1f km/scenario, OR-Tools %.1f km/scenario%n", Stats.mean(gKm), Stats.mean(oKm));
        System.out.printf("Distance saved   mean %.1f%%, median %.1f%%, worst %.1f%%%n",
                Stats.mean(savedPct), Stats.percentile(savedPct, 50), Stats.percentile(savedPct, 0));
        System.out.printf("On-time rate     greedy %.1f%%, OR-Tools %.1f%%%n", Stats.mean(gOnTime), Stats.mean(oOnTime));
        System.out.printf("Solve time       greedy p95 %.0f ms, OR-Tools p50 %.0f ms / p95 %.0f ms (limit %d ms)%n",
                Stats.percentile(gSolve, 95), Stats.percentile(oSolve, 50), Stats.percentile(oSolve, 95), timeLimit);
        if (fallbacks > 0) System.out.printf("OR-Tools found no solution in %d scenarios (excluded)%n", fallbacks);
        System.out.println("Raw rows: " + out);
    }
}
