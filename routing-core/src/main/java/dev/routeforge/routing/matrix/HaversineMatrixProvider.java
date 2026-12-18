package dev.routeforge.routing.matrix;

import dev.routeforge.common.geo.GeoMath;
import dev.routeforge.common.geo.LatLng;
import java.util.List;

/**
 * Straight-line distance times a detour factor, at a fixed average speed.
 * Used in tests, in the benchmark when OSRM is not running, and as the fallback when
 * OSRM is down (graceful degradation: worse routes beat no routes).
 * Building the matrix is O(n^2).
 */
public final class HaversineMatrixProvider implements MatrixProvider {
    private final double detourFactor;
    private final double speedMps;

    /** @param detourFactor road length / straight length, e.g. 1.35; @param speedMps average speed */
    public HaversineMatrixProvider(double detourFactor, double speedMps) {
        this.detourFactor = detourFactor;
        this.speedMps = speedMps;
    }

    @Override
    public TravelMatrix build(List<LatLng> points) {
        int n = points.size();
        long[][] d = new long[n][n];
        long[][] t = new long[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                if (i == j) continue;
                double m = GeoMath.haversineMeters(points.get(i), points.get(j)) * detourFactor;
                d[i][j] = Math.round(m);
                t[i][j] = Math.round(m / speedMps);
            }
        }
        return new TravelMatrix(d, t);
    }
}
