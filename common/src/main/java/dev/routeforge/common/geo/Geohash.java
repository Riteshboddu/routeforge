package dev.routeforge.common.geo;

/**
 * Geohash encoding: turns a lat/lon into a short string such as "tdr1w".
 *
 * <p>How it works: repeatedly halve the longitude range, then the latitude range, writing
 * 1 if the point is in the upper half and 0 otherwise. Interleave those bits and write
 * them 5 at a time in base 32. Each extra character shrinks the cell about 32 times.
 *
 * <p>Why RouteForge uses it: points that share a prefix are near each other, so the
 * prefix is a cheap "zone id". At precision 5 a cell is roughly 4.9 km x 4.9 km, which is
 * a sensible area for one batch of deliveries. Orders are keyed by zone in Kafka, so all
 * orders of a zone land in the same partition and the same optimizer instance.
 *
 * <p>Known weakness (good interview point): two points a few metres apart can fall on
 * either side of a cell border and get different hashes. We accept that, because a zone
 * is only a unit of batching, not a hard rule about who can deliver where.
 */
public final class Geohash {
    private static final char[] BASE32 = "0123456789bcdefghjkmnpqrstuvwxyz".toCharArray();

    private Geohash() {}

    public static String encode(LatLng p, int precision) {
        if (precision < 1 || precision > 12) throw new IllegalArgumentException("precision 1..12");
        double latLo = -90, latHi = 90, lonLo = -180, lonHi = 180;
        StringBuilder out = new StringBuilder(precision);
        boolean evenBit = true; // geohash starts with a longitude bit
        int bit = 0, ch = 0;
        while (out.length() < precision) {
            if (evenBit) {
                double mid = (lonLo + lonHi) / 2;
                if (p.lon() >= mid) { ch = (ch << 1) | 1; lonLo = mid; } else { ch <<= 1; lonHi = mid; }
            } else {
                double mid = (latLo + latHi) / 2;
                if (p.lat() >= mid) { ch = (ch << 1) | 1; latLo = mid; } else { ch <<= 1; latHi = mid; }
            }
            evenBit = !evenBit;
            if (++bit == 5) { out.append(BASE32[ch]); bit = 0; ch = 0; }
        }
        return out.toString();
    }

    /** Centre of the cell a geohash names. */
    public static LatLng decodeCenter(String hash) {
        double latLo = -90, latHi = 90, lonLo = -180, lonHi = 180;
        boolean evenBit = true;
        for (char c : hash.toCharArray()) {
            int idx = new String(BASE32).indexOf(c);
            if (idx < 0) throw new IllegalArgumentException("bad geohash char: " + c);
            for (int mask = 16; mask > 0; mask >>= 1) {
                boolean on = (idx & mask) != 0;
                if (evenBit) { double mid = (lonLo + lonHi) / 2; if (on) lonLo = mid; else lonHi = mid; }
                else { double mid = (latLo + latHi) / 2; if (on) latLo = mid; else latHi = mid; }
                evenBit = !evenBit;
            }
        }
        return new LatLng((latLo + latHi) / 2, (lonLo + lonHi) / 2);
    }
}
