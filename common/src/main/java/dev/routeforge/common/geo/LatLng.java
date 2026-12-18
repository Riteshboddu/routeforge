package dev.routeforge.common.geo;

/**
 * A point on Earth in WGS84 degrees (the same system GPS and OpenStreetMap use).
 * A Java record is an immutable data class: the compiler writes the constructor,
 * getters, equals, hashCode and toString for us.
 */
public record LatLng(double lat, double lon) {
    public LatLng {
        if (lat < -90 || lat > 90) throw new IllegalArgumentException("lat out of range: " + lat);
        if (lon < -180 || lon > 180) throw new IllegalArgumentException("lon out of range: " + lon);
    }
}
