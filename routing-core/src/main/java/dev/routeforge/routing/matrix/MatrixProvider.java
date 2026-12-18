package dev.routeforge.routing.matrix;

import dev.routeforge.common.geo.LatLng;
import java.util.List;

/** Builds a {@link TravelMatrix} for a list of points (the first is the depot). */
public interface MatrixProvider {
    TravelMatrix build(List<LatLng> points);
}
