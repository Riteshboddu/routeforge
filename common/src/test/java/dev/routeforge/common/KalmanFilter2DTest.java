package dev.routeforge.common;

import static org.assertj.core.api.Assertions.assertThat;

import dev.routeforge.common.kalman.KalmanFilter2D;
import java.util.Random;
import org.junit.jupiter.api.Test;

class KalmanFilter2DTest {

    /** A driver moving in a straight line at 8 m/s, GPS noise sigma 8 m, 1 Hz pings. */
    @Test
    void reducesErrorOnStraightLineMotion() {
        Random rnd = new Random(42);
        KalmanFilter2D kf = new KalmanFilter2D(1.0);
        double rawSq = 0, filtSq = 0;
        int n = 0;
        for (int t = 0; t < 300; t++) {
            double trueX = 8.0 * t, trueY = 3.0 * t;
            double mx = trueX + rnd.nextGaussian() * 8, my = trueY + rnd.nextGaussian() * 8;
            double[] f = kf.update(t, mx, my, 8);
            if (t >= 10) { // skip warm-up
                rawSq += sq(mx - trueX) + sq(my - trueY);
                filtSq += sq(f[0] - trueX) + sq(f[1] - trueY);
                n++;
            }
        }
        double rawRmse = Math.sqrt(rawSq / n), filtRmse = Math.sqrt(filtSq / n);
        assertThat(filtRmse).isLessThan(rawRmse * 0.7);
        // It should also learn the speed (true speed is hypot(8, 3) = 8.54 m/s).
        // The estimate wobbles because each reading is noisy, so the bounds are loose.
        double speed = Math.hypot(kf.velocity()[0], kf.velocity()[1]);
        assertThat(speed).isBetween(6.5, 10.5);
    }

    @Test
    void ignoresReadingsThatGoBackInTime() {
        KalmanFilter2D kf = new KalmanFilter2D(1.0);
        kf.update(10, 0, 0, 5);
        kf.update(11, 5, 0, 5);
        double[] before = kf.update(12, 10, 0, 5);
        double[] stale = kf.update(5, 999, 999, 5);
        assertThat(stale).containsExactly(before);
    }

    @Test
    void restartsAfterALongGapOrAJump() {
        KalmanFilter2D kf = new KalmanFilter2D(1.0);
        for (int t = 0; t < 60; t++) kf.update(t, 10.0 * t, 0, 5); // confident: 10 m/s east
        // The same driver id reappears 5 km away (new phone session). Without a reset the
        // estimate would be dragged slowly from the old track; with it, we snap to the reading.
        double[] jumped = kf.update(61, 0, 5_000, 5);
        assertThat(jumped).containsExactly(0, 5_000);
        double[] afterGap = kf.update(200, 123, 456, 5);
        assertThat(afterGap).containsExactly(123, 456);
    }

    private static double sq(double v) { return v * v; }
}
