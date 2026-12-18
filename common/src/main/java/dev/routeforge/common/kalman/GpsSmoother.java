package dev.routeforge.common.kalman;

import dev.routeforge.common.geo.GeoMath;
import dev.routeforge.common.geo.LatLng;

/**
 * Wraps {@link KalmanFilter2D} so callers can work in lat/lon.
 * The first reading becomes the local origin for the flat-metres projection.
 */
public final class GpsSmoother {
    private final KalmanFilter2D filter;
    private LatLng origin;

    public GpsSmoother(double accelSigma) {
        this.filter = new KalmanFilter2D(accelSigma);
    }

    /** @param epochMillis time of the reading; @param accuracyM the phone's reported accuracy */
    public LatLng smooth(long epochMillis, LatLng raw, double accuracyM) {
        if (origin == null) origin = raw;
        double[] m = GeoMath.toLocalMeters(origin, raw);
        double[] f = filter.update(epochMillis / 1000.0, m[0], m[1], Math.max(accuracyM, 1.0));
        return GeoMath.fromLocalMeters(origin, f[0], f[1]);
    }

    /** Estimated speed in metres per second. */
    public double speedMps() {
        double[] v = filter.velocity();
        return Math.hypot(v[0], v[1]);
    }
}
