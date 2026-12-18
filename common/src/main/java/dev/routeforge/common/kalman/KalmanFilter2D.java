package dev.routeforge.common.kalman;

/**
 * A constant-velocity Kalman filter for smoothing noisy GPS positions.
 *
 * <h2>The idea in one paragraph</h2>
 * GPS readings jump around by several metres. We also know a delivery bike cannot teleport:
 * it keeps roughly the same speed and direction from one second to the next. A Kalman
 * filter combines both facts. Each step it (1) PREDICTS where the driver should be now from
 * the last estimate and velocity, then (2) UPDATES that guess with the new GPS reading,
 * trusting whichever is less uncertain. The "Kalman gain" K is exactly that trust weight.
 *
 * <h2>Model</h2>
 * <pre>
 * state     x = [px, py, vx, vy]^T      (metres east/north and metres per second)
 * predict   x' = F x,    P' = F P F^T + Q
 *           F = [[1,0,dt,0],[0,1,0,dt],[0,0,1,0],[0,0,0,1]]
 * measure   z = H x + noise,  H = [[1,0,0,0],[0,1,0,0]],  R = sigma_gps^2 * I
 * update    y = z - H x'                 (innovation: how surprised we are)
 *           S = H P' H^T + R             (how big we expect that surprise to be)
 *           K = P' H^T S^-1              (Kalman gain)
 *           x = x' + K y,  P = (I - K H) P'
 * </pre>
 * Q models unknown acceleration (braking, turning) with the standard "white noise
 * acceleration" form, scaled by {@code accelSigma^2}.
 *
 * <h2>ECE link</h2>
 * This is the same recursive minimum-mean-square-error estimator from signals and systems
 * coursework; here the "signal" is a moving vehicle and the "noise" is GPS error.
 *
 * <p>Matrices are small (4x4) so we write the arithmetic by hand instead of pulling in a
 * linear-algebra library. That keeps every line explainable in an interview.
 *
 * <p>Not thread-safe: the telemetry service keeps one filter per driver, and Kafka
 * partitioning by driver id guarantees one thread handles a given driver.
 */
public final class KalmanFilter2D {
    /**
     * If no reading arrived for this long, the old estimate is worthless (the phone was off,
     * or the driver id was reused), so start again from the next reading.
     */
    public static final double MAX_GAP_S = 30;
    /**
     * Reset if a reading is this many standard deviations away from the prediction. Without
     * this, a filter that has become very confident (small P) reacts to a sudden jump only
     * slowly, and the error stays large for a long time. Squared Mahalanobis distance; for 2
     * dimensions, values above ~14 happen by chance less than 0.1% of the time.
     */
    public static final double RESET_MAHALANOBIS_SQ = 100;

    private final double accelSigma; // m/s^2, how hard we think drivers accelerate
    private final double[] x = new double[4];
    private final double[][] p = new double[4][4];
    private boolean initialised = false;
    private double lastT;

    /** @param accelSigma process noise: typical acceleration in m/s^2 (about 1 to 3 for city traffic) */
    public KalmanFilter2D(double accelSigma) {
        this.accelSigma = accelSigma;
    }

    /**
     * Feeds one measurement and returns the filtered position.
     *
     * @param t       time of the reading in seconds (any epoch, must not go backwards)
     * @param mx      measured x in metres
     * @param my      measured y in metres
     * @param sigmaM  standard deviation of this reading in metres (phones report "accuracy")
     * @return {x, y} filtered position in metres
     */
    public double[] update(double t, double mx, double my, double sigmaM) {
        double r = sigmaM * sigmaM;
        if (initialised && (t - lastT > MAX_GAP_S || innovationMahalanobisSq(t - lastT, mx, my, r) > RESET_MAHALANOBIS_SQ)) {
            initialised = false; // fall through to a fresh start
        }
        if (!initialised) {
            // First reading: take it as is, with a wide velocity uncertainty.
            x[0] = mx; x[1] = my; x[2] = 0; x[3] = 0;
            for (double[] row : p) java.util.Arrays.fill(row, 0);
            p[0][0] = r; p[1][1] = r; p[2][2] = 100; p[3][3] = 100; // 10 m/s std on speed
            lastT = t;
            initialised = true;
            return new double[] {mx, my};
        }
        double dt = t - lastT;
        if (dt < 0) return new double[] {x[0], x[1]}; // out-of-order reading: ignore it
        lastT = t;
        predict(dt);
        correct(mx, my, r);
        return new double[] {x[0], x[1]};
    }

    /**
     * How surprising is this reading? Computes y^T S^-1 y for the innovation y, using the
     * predicted state, WITHOUT changing the filter. Used only for the reset check above.
     */
    private double innovationMahalanobisSq(double dt, double mx, double my, double r) {
        if (dt < 0) return 0;
        double px = x[0] + dt * x[2], py = x[1] + dt * x[3];
        double q = accelSigma * accelSigma, dt2 = dt * dt;
        // Predicted position variance (diagonal only, a good enough approximation for a gate).
        double vx = p[0][0] + 2 * dt * p[0][2] + dt2 * p[2][2] + q * dt2 * dt2 / 4 + r;
        double vy = p[1][1] + 2 * dt * p[1][3] + dt2 * p[3][3] + q * dt2 * dt2 / 4 + r;
        return sq(mx - px) / vx + sq(my - py) / vy;
    }

    private static double sq(double v) {
        return v * v;
    }

    private void predict(double dt) {
        // x' = F x
        x[0] += dt * x[2];
        x[1] += dt * x[3];

        // P' = F P F^T. Written out for F above (identity plus dt in two places).
        double[][] fp = new double[4][4];
        for (int j = 0; j < 4; j++) {
            fp[0][j] = p[0][j] + dt * p[2][j];
            fp[1][j] = p[1][j] + dt * p[3][j];
            fp[2][j] = p[2][j];
            fp[3][j] = p[3][j];
        }
        for (int i = 0; i < 4; i++) {
            p[i][0] = fp[i][0] + dt * fp[i][2];
            p[i][1] = fp[i][1] + dt * fp[i][3];
            p[i][2] = fp[i][2];
            p[i][3] = fp[i][3];
        }

        // + Q (white-noise acceleration model, applied independently to x and y axes)
        double q = accelSigma * accelSigma;
        double dt2 = dt * dt, dt3 = dt2 * dt, dt4 = dt3 * dt;
        p[0][0] += q * dt4 / 4; p[0][2] += q * dt3 / 2; p[2][0] += q * dt3 / 2; p[2][2] += q * dt2;
        p[1][1] += q * dt4 / 4; p[1][3] += q * dt3 / 2; p[3][1] += q * dt3 / 2; p[3][3] += q * dt2;
    }

    private void correct(double mx, double my, double r) {
        // Innovation y = z - H x
        double y0 = mx - x[0];
        double y1 = my - x[1];

        // S = H P H^T + R is the top-left 2x2 block of P plus R.
        double s00 = p[0][0] + r, s01 = p[0][1], s10 = p[1][0], s11 = p[1][1] + r;
        double det = s00 * s11 - s01 * s10;
        double i00 = s11 / det, i01 = -s01 / det, i10 = -s10 / det, i11 = s00 / det; // S^-1

        // K = P H^T S^-1 ; P H^T is just the first two columns of P (4x2).
        double[][] k = new double[4][2];
        for (int i = 0; i < 4; i++) {
            k[i][0] = p[i][0] * i00 + p[i][1] * i10;
            k[i][1] = p[i][0] * i01 + p[i][1] * i11;
        }

        // x = x + K y
        for (int i = 0; i < 4; i++) x[i] += k[i][0] * y0 + k[i][1] * y1;

        // P = (I - K H) P  ;  (K H) only has non-zero columns 0 and 1.
        double[][] np = new double[4][4];
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                np[i][j] = p[i][j] - (k[i][0] * p[0][j] + k[i][1] * p[1][j]);
            }
        }
        for (int i = 0; i < 4; i++) System.arraycopy(np[i], 0, p[i], 0, 4);
    }

    /** Current velocity estimate {vx, vy} in m/s. */
    public double[] velocity() {
        return new double[] {x[2], x[3]};
    }

    public boolean isInitialised() {
        return initialised;
    }
}
