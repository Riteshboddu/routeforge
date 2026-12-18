package dev.routeforge.bench;

import dev.routeforge.common.kalman.KalmanFilter2D;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * How much does the Kalman filter reduce GPS error?
 *
 * <p>Generates seeded, city-like trips (straight road segments joined by turns, with
 * accelerating, cruising, braking and stops at intersections), samples them at 1 Hz,
 * adds Gaussian GPS noise, runs the filter, and compares both against the truth.
 *
 * <pre>
 * ./gradlew :bench:kalman
 * ./gradlew :bench:kalman -Pargs="--trips 200 --noise 10 --accel-sigmas 0.5,1,1.5,2,3"
 * </pre>
 *
 * Output: one line per accel-sigma setting, plus a CSV in bench/results/.
 * Note how a too-small accel-sigma trusts the motion model too much and lags at turns,
 * while a too-large one barely smooths. Pick the best and set KALMAN_ACCEL_SIGMA.
 */
public final class KalmanBenchmark {

    public static void main(String[] argv) throws IOException {
        Args a = new Args(argv);
        int trips = a.i("trips", 100);
        int seconds = a.i("seconds", 600);
        double noise = a.d("noise", 8);
        long seed = a.l("seed", 1);
        String[] sigmas = a.s("accel-sigmas", "0.5,1,1.5,2,3,5").split(",");

        Path out = Path.of("bench/results/kalman-" + stamp() + ".csv");
        Files.createDirectories(out.getParent());
        try (PrintWriter csv = new PrintWriter(Files.newBufferedWriter(out))) {
            csv.println("accel_sigma,trips,noise_m,raw_rmse_m,kalman_rmse_m,reduction_pct");
            System.out.printf("Kalman benchmark: %d trips x %d s at 1 Hz, GPS noise sigma %.1f m, seed %d%n",
                    trips, seconds, noise, seed);
            System.out.println("accel_sigma  raw_RMSE_m  kalman_RMSE_m  reduction");
            for (String s : sigmas) {
                double sigma = Double.parseDouble(s.trim());
                double[] r = run(trips, seconds, noise, sigma, seed);
                double reduction = 100 * (1 - r[1] / r[0]);
                System.out.printf("%11.1f  %10.2f  %13.2f  %8.1f%%%n", sigma, r[0], r[1], reduction);
                csv.printf("%.2f,%d,%.1f,%.3f,%.3f,%.2f%n", sigma, trips, noise, r[0], r[1], reduction);
            }
        }
        System.out.println("Wrote " + out);
    }

    /** @return {raw RMSE, filtered RMSE} over all trips (same seed = same trips for every sigma) */
    static double[] run(int trips, int seconds, double noise, double accelSigma, long seed) {
        Random rnd = new Random(seed);
        double rawSq = 0, filtSq = 0;
        long n = 0;
        for (int t = 0; t < trips; t++) {
            List<double[]> truth = trip(rnd, seconds);
            KalmanFilter2D kf = new KalmanFilter2D(accelSigma);
            for (int k = 0; k < truth.size(); k++) {
                double[] p = truth.get(k);
                double mx = p[0] + rnd.nextGaussian() * noise;
                double my = p[1] + rnd.nextGaussian() * noise;
                double[] f = kf.update(k, mx, my, noise);
                if (k < 5) continue; // let the filter warm up, same as the live tracker would
                rawSq += sq(mx - p[0]) + sq(my - p[1]);
                filtSq += sq(f[0] - p[0]) + sq(f[1] - p[1]);
                n++;
            }
        }
        return new double[] {Math.sqrt(rawSq / n), Math.sqrt(filtSq / n)};
    }

    /**
     * A city-like trip in flat metres: segments of 100-600 m on a street grid (turns of
     * +-90 degrees, sometimes straight on), cruising at 4-11 m/s with realistic acceleration
     * and braking, and a 0-30 s stop at some intersections.
     */
    static List<double[]> trip(Random rnd, int seconds) {
        List<double[]> pts = new ArrayList<>();
        double x = 0, y = 0, heading = rnd.nextInt(4) * Math.PI / 2, v = 0;
        double segLeft = 100 + rnd.nextDouble() * 500, cruise = 4 + rnd.nextDouble() * 7;
        int stopLeft = 0;
        for (int t = 0; t < seconds; t++) {
            pts.add(new double[] {x, y});
            if (stopLeft > 0) { stopLeft--; continue; }
            double brakeDist = v * v / (2 * 2.0); // distance needed to stop at 2 m/s^2
            if (segLeft <= brakeDist + v) v = Math.max(0, v - 2.0);       // brake before the corner
            else v = Math.min(cruise, v + 1.5);                            // accelerate
            double step = Math.min(v, segLeft);
            x += step * Math.cos(heading);
            y += step * Math.sin(heading);
            segLeft -= step;
            if (segLeft <= 0.01) {
                heading += (rnd.nextInt(3) - 1) * Math.PI / 2;
                segLeft = 100 + rnd.nextDouble() * 500;
                cruise = 4 + rnd.nextDouble() * 7;
                if (rnd.nextDouble() < 0.3) stopLeft = rnd.nextInt(30);
                v = Math.min(v, 3); // slow through the turn
            }
        }
        return pts;
    }

    private static double sq(double v) { return v * v; }

    static String stamp() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
    }
}
