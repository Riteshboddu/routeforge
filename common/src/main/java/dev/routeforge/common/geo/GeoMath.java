package dev.routeforge.common.geo;

/**
 * Small geographic helpers.
 *
 * <p>Interview note: the haversine formula gives the "as the crow flies" distance on a
 * sphere. Roads are longer than straight lines, so when no road router (OSRM) is
 * available we multiply by a detour factor. In Indian cities a factor around 1.3 to 1.4
 * is a reasonable rough guess; RouteForge uses OSRM when it can for real road distances.
 */
public final class GeoMath {
    /** Mean Earth radius in metres. */
    public static final double EARTH_RADIUS_M = 6_371_008.8;

    private GeoMath() {}

    /** Great-circle distance between two points, in metres. O(1). */
    public static double haversineMeters(LatLng a, LatLng b) {
        double phi1 = Math.toRadians(a.lat());
        double phi2 = Math.toRadians(b.lat());
        double dPhi = phi2 - phi1;
        double dLambda = Math.toRadians(b.lon() - a.lon());
        double h = Math.sin(dPhi / 2) * Math.sin(dPhi / 2)
                + Math.cos(phi1) * Math.cos(phi2) * Math.sin(dLambda / 2) * Math.sin(dLambda / 2);
        return 2 * EARTH_RADIUS_M * Math.asin(Math.min(1.0, Math.sqrt(h)));
    }

    /**
     * Converts a point to flat x/y metres around a reference point (an "equirectangular"
     * projection). Over a few kilometres the error is tiny, and flat metres are what the
     * Kalman filter needs: its maths assumes a straight-line (Euclidean) space.
     *
     * @return {x metres east, y metres north} of the reference
     */
    public static double[] toLocalMeters(LatLng ref, LatLng p) {
        double x = Math.toRadians(p.lon() - ref.lon()) * Math.cos(Math.toRadians(ref.lat())) * EARTH_RADIUS_M;
        double y = Math.toRadians(p.lat() - ref.lat()) * EARTH_RADIUS_M;
        return new double[] {x, y};
    }

    /** Inverse of {@link #toLocalMeters}. */
    public static LatLng fromLocalMeters(LatLng ref, double x, double y) {
        double lat = ref.lat() + Math.toDegrees(y / EARTH_RADIUS_M);
        double lon = ref.lon() + Math.toDegrees(x / (EARTH_RADIUS_M * Math.cos(Math.toRadians(ref.lat()))));
        return new LatLng(lat, lon);
    }

    /** Moves from {@code from} toward {@code to} by {@code meters} (clamped at {@code to}). */
    public static LatLng moveToward(LatLng from, LatLng to, double meters) {
        double total = haversineMeters(from, to);
        if (total <= meters || total == 0) return to;
        double f = meters / total;
        return new LatLng(from.lat() + (to.lat() - from.lat()) * f, from.lon() + (to.lon() - from.lon()) * f);
    }
}
