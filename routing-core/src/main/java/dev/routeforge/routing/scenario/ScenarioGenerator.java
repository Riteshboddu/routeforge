package dev.routeforge.routing.scenario;

import dev.routeforge.common.geo.GeoMath;
import dev.routeforge.common.geo.HubLocations;
import dev.routeforge.common.geo.LatLng;
import dev.routeforge.routing.vrp.RoutingProblem;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Deterministic test scenarios around Bengaluru delivery hubs.
 * The same seed always gives the same scenario, so anyone can re-run the benchmark and get
 * the same inputs. That is what makes the resume numbers reproducible.
 */
public final class ScenarioGenerator {

    /** Delivery hubs; see {@link HubLocations}. */
    public static final List<LatLng> HUBS = HubLocations.HUBS;

    /**
     * @param depot      the hub
     * @param points     customer locations (same order as problem stops)
     */
    public record Scenario(long seed, LatLng depot, List<LatLng> points, List<RoutingProblem.StopSpec> stops,
                           int vehicles, int capacity) {
        /** Depot first, then customers: the order a {@code MatrixProvider} expects. */
        public List<LatLng> allPoints() {
            List<LatLng> all = new ArrayList<>(points.size() + 1);
            all.add(depot);
            all.addAll(points);
            return all;
        }
    }

    private ScenarioGenerator() {}

    /**
     * @param stops     number of customer stops
     * @param radiusM   customers are spread uniformly within this distance of the hub
     * @param capacity  parcels per vehicle
     */
    public static Scenario generate(long seed, int stops, double radiusM, int capacity) {
        Random rnd = new Random(seed);
        LatLng depot = HUBS.get(rnd.nextInt(HUBS.size()));
        List<LatLng> pts = new ArrayList<>();
        List<RoutingProblem.StopSpec> specs = new ArrayList<>();
        int totalDemand = 0;
        for (int i = 0; i < stops; i++) {
            // sqrt makes points uniform over the disc's area instead of bunched at the centre
            double r = radiusM * Math.sqrt(rnd.nextDouble());
            double theta = rnd.nextDouble() * 2 * Math.PI;
            pts.add(GeoMath.fromLocalMeters(depot, r * Math.cos(theta), r * Math.sin(theta)));
            int demand = 1 + rnd.nextInt(3);
            totalDemand += demand;
            // Windows open sometime in the first 2 hours and last 45 to 120 minutes.
            long open = rnd.nextInt(2 * 3600);
            long length = 45 * 60 + rnd.nextInt(75 * 60);
            specs.add(new RoutingProblem.StopSpec(demand, open, open + length));
        }
        // Enough vehicles for the load plus one spare, so routing quality (not fleet size) decides.
        int vehicles = (int) Math.ceil(totalDemand / (double) capacity) + 1;
        return new Scenario(seed, depot, pts, specs, vehicles, capacity);
    }
}
