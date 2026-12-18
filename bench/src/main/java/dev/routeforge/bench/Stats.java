package dev.routeforge.bench;

import java.util.Arrays;
import java.util.List;

/** Tiny statistics helpers. Percentiles use the nearest-rank method. */
final class Stats {
    private Stats() {}

    static double mean(List<Double> xs) {
        return xs.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
    }

    static double percentile(List<Double> xs, double p) {
        double[] a = xs.stream().mapToDouble(Double::doubleValue).toArray();
        Arrays.sort(a);
        if (a.length == 0) return Double.NaN;
        int rank = (int) Math.ceil(p / 100.0 * a.length);
        return a[Math.max(0, Math.min(a.length - 1, rank - 1))];
    }
}
