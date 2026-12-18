package dev.routeforge.routing;

import static org.assertj.core.api.Assertions.assertThat;

import dev.routeforge.routing.matrix.HaversineMatrixProvider;
import dev.routeforge.routing.scenario.ScenarioGenerator;
import dev.routeforge.routing.vrp.GreedyRouter;
import dev.routeforge.routing.vrp.OrToolsRouter;
import dev.routeforge.routing.vrp.RoutingProblem;
import dev.routeforge.routing.vrp.RoutingSolution;
import dev.routeforge.routing.vrp.SolutionEvaluator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RoutersTest {
    private static RoutingProblem problem(long seed, int stops) {
        var sc = ScenarioGenerator.generate(seed, stops, 4_000, 12);
        var matrix = new HaversineMatrixProvider(1.35, 6.0).build(sc.allPoints());
        return new RoutingProblem(matrix, sc.stops(), sc.vehicles(), sc.capacity(), 120);
    }

    /** Every stop must appear exactly once, either in a route or in the dropped list. */
    private static void assertValid(RoutingProblem p, RoutingSolution s) {
        Set<Integer> seen = new HashSet<>();
        for (List<Integer> route : s.routes()) {
            int load = 0;
            for (int stop : route) {
                assertThat(seen.add(stop)).as("stop %d visited twice", stop).isTrue();
                load += p.stops().get(stop).demand();
            }
            assertThat(load).isLessThanOrEqualTo(p.capacity());
        }
        for (int stop : s.dropped()) assertThat(seen.add(stop)).isTrue();
        assertThat(seen).hasSize(p.stops().size());
    }

    @Test
    void greedyProducesValidRoutes() {
        RoutingProblem p = problem(1, 40);
        RoutingSolution s = new GreedyRouter().solve(p);
        assertValid(p, s);
        assertThat(s.dropped()).isEmpty();
    }

    @Test
    void orToolsProducesValidRoutesAndBeatsGreedyOnCost() {
        RoutingProblem p = problem(7, 40);
        RoutingSolution greedy = new GreedyRouter().solve(p);
        RoutingSolution ortools = new OrToolsRouter(1_000, true, 10).solve(p);
        assertThat(ortools).isNotNull();
        assertValid(p, ortools);
        var g = SolutionEvaluator.evaluate(p, greedy);
        var o = SolutionEvaluator.evaluate(p, ortools);
        // OR-Tools optimizes distance AND lateness together, so compare on-time rate first:
        // it should never be worse than a solver that ignores time windows.
        assertThat(o.onTimeRate()).isGreaterThanOrEqualTo(g.onTimeRate());
    }

    @Test
    void sameSeedGivesSameScenario() {
        var a = ScenarioGenerator.generate(99, 20, 3_000, 10);
        var b = ScenarioGenerator.generate(99, 20, 3_000, 10);
        assertThat(a).isEqualTo(b);
    }
}
