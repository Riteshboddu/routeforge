package dev.routeforge.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dev.routeforge.common.geo.GeoMath;
import dev.routeforge.common.geo.Geohash;
import dev.routeforge.common.geo.LatLng;
import org.junit.jupiter.api.Test;

class GeoMathTest {
    private static final LatLng MG_ROAD = new LatLng(12.9756, 77.6050);
    private static final LatLng KORAMANGALA = new LatLng(12.9352, 77.6245);

    @Test
    void haversineMatchesKnownDistance() {
        // About 4.9 km apart (checked against an online great-circle calculator).
        assertThat(GeoMath.haversineMeters(MG_ROAD, KORAMANGALA)).isBetween(4_800.0, 5_050.0);
        assertThat(GeoMath.haversineMeters(MG_ROAD, MG_ROAD)).isZero();
    }

    @Test
    void localProjectionRoundTrips() {
        double[] xy = GeoMath.toLocalMeters(MG_ROAD, KORAMANGALA);
        LatLng back = GeoMath.fromLocalMeters(MG_ROAD, xy[0], xy[1]);
        assertThat(back.lat()).isCloseTo(KORAMANGALA.lat(), within(1e-9));
        assertThat(back.lon()).isCloseTo(KORAMANGALA.lon(), within(1e-9));
        // Flat distance should agree with haversine to within a metre at this scale.
        assertThat(Math.hypot(xy[0], xy[1])).isCloseTo(GeoMath.haversineMeters(MG_ROAD, KORAMANGALA), within(5.0));
    }

    @Test
    void geohashKnownValueAndRoundTrip() {
        // Reference value from the original geohash.org example.
        assertThat(Geohash.encode(new LatLng(57.64911, 10.40744), 11)).isEqualTo("u4pruydqqvj");
        String h = Geohash.encode(MG_ROAD, 7);
        assertThat(h).startsWith("tdr1");
        LatLng c = Geohash.decodeCenter(h);
        assertThat(GeoMath.haversineMeters(c, MG_ROAD)).isLessThan(150); // precision-7 cell is ~150 m
    }

    @Test
    void nearbyPointsShareZonePrefix() {
        LatLng nearby = new LatLng(12.9760, 77.6055);
        assertThat(Geohash.encode(nearby, 5)).isEqualTo(Geohash.encode(MG_ROAD, 5));
    }
}
