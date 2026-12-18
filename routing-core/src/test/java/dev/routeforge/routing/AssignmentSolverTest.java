package dev.routeforge.routing;

import static org.assertj.core.api.Assertions.assertThat;

import dev.routeforge.common.geo.LatLng;
import dev.routeforge.routing.assign.AssignmentProblem;
import dev.routeforge.routing.assign.AssignmentProblem.DriverSpec;
import dev.routeforge.routing.assign.AssignmentProblem.RouteSpec;
import dev.routeforge.routing.assign.AssignmentSolver;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AssignmentSolverTest {
    private static final LatLng HUB_A = new LatLng(12.9352, 77.6245);
    private static final LatLng HUB_B = new LatLng(12.9784, 77.6408);

    @Test
    void picksClosestDriverForEachRoute() {
        var drivers = List.of(
                new DriverSpec("near-a", new LatLng(12.9360, 77.6250), 20, 8 * 3600),
                new DriverSpec("near-b", new LatLng(12.9790, 77.6400), 20, 8 * 3600));
        var routes = List.of(
                new RouteSpec("route-a", HUB_A, 10, 3600),
                new RouteSpec("route-b", HUB_B, 10, 3600));
        Map<String, String> res = new AssignmentSolver(1.35).solve(new AssignmentProblem(drivers, routes, 20_000));
        assertThat(res).containsEntry("route-a", "near-a").containsEntry("route-b", "near-b");
    }

    @Test
    void respectsCapacityAndShiftLimits() {
        var drivers = List.of(
                new DriverSpec("small-bike", new LatLng(12.9353, 77.6246), 5, 8 * 3600), // closest, too small
                new DriverSpec("tired", new LatLng(12.9354, 77.6246), 20, 600),          // shift almost over
                new DriverSpec("van", new LatLng(12.9500, 77.6300), 30, 8 * 3600));
        var routes = List.of(new RouteSpec("big-route", HUB_A, 15, 3600));
        Map<String, String> res = new AssignmentSolver(1.35).solve(new AssignmentProblem(drivers, routes, 20_000));
        assertThat(res).containsExactly(Map.entry("big-route", "van"));
    }

    @Test
    void moreRoutesThanDriversLeavesSomeUnassigned() {
        var drivers = List.of(new DriverSpec("only", HUB_A, 20, 8 * 3600));
        var routes = List.of(new RouteSpec("r1", HUB_A, 5, 3600), new RouteSpec("r2", HUB_B, 5, 3600));
        Map<String, String> res = new AssignmentSolver(1.35).solve(new AssignmentProblem(drivers, routes, 20_000));
        assertThat(res).hasSize(1).containsEntry("r1", "only");
    }
}
