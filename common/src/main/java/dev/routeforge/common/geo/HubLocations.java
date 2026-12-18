package dev.routeforge.common.geo;

import java.util.List;

/**
 * Approximate centres of busy Bengaluru neighbourhoods, used as delivery hubs (depots).
 * Shared by the optimizer (nearest hub to a zone), the simulator and the benchmarks.
 */
public final class HubLocations {
    public static final List<LatLng> HUBS = List.of(
            new LatLng(12.9352, 77.6245), // Koramangala
            new LatLng(12.9784, 77.6408), // Indiranagar
            new LatLng(12.9698, 77.7500), // Whitefield
            new LatLng(12.9250, 77.5938), // Jayanagar
            new LatLng(12.9116, 77.6474), // HSR Layout
            new LatLng(13.0035, 77.5710), // Malleshwaram
            new LatLng(12.8452, 77.6602), // Electronic City
            new LatLng(13.0358, 77.5970)  // Hebbal
    );

    private HubLocations() {}
}
