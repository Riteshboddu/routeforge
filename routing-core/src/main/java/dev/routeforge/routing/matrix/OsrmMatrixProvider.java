package dev.routeforge.routing.matrix;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.routeforge.common.geo.LatLng;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Real road distances and times from a self-hosted OSRM server (OpenStreetMap data).
 * One HTTP call to OSRM's "table" service returns the whole n x n matrix.
 *
 * <p>If OSRM fails or times out we fall back to {@link HaversineMatrixProvider} and log a
 * warning, so a map-server outage slows nothing down; it only makes routes a bit worse.
 */
public final class OsrmMatrixProvider implements MatrixProvider {
    private static final Logger log = LoggerFactory.getLogger(OsrmMatrixProvider.class);
    private final String baseUrl;
    private final MatrixProvider fallback;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final ObjectMapper json = new ObjectMapper();

    public OsrmMatrixProvider(String baseUrl, MatrixProvider fallback) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.fallback = fallback;
    }

    @Override
    public TravelMatrix build(List<LatLng> points) {
        // OSRM wants "lon,lat;lon,lat;..." (longitude first!).
        String coords = points.stream().map(p -> p.lon() + "," + p.lat()).collect(Collectors.joining(";"));
        URI uri = URI.create(baseUrl + "/table/v1/driving/" + coords + "?annotations=distance,duration");
        try {
            HttpResponse<String> res = http.send(
                    HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            JsonNode root = json.readTree(res.body());
            if (res.statusCode() != 200 || !"Ok".equals(root.path("code").asText())) {
                throw new IllegalStateException("OSRM returned " + res.statusCode() + " " + root.path("code"));
            }
            int n = points.size();
            long[][] d = new long[n][n];
            long[][] t = new long[n][n];
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    // null means "no road route"; use a large cost so the solver avoids it.
                    JsonNode dv = root.path("distances").path(i).path(j);
                    JsonNode tv = root.path("durations").path(i).path(j);
                    d[i][j] = dv.isNull() ? 1_000_000 : Math.round(dv.asDouble());
                    t[i][j] = tv.isNull() ? 100_000 : Math.round(tv.asDouble());
                }
            }
            return new TravelMatrix(d, t);
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            log.warn("OSRM unavailable ({}), using haversine fallback", e.toString());
            return fallback.build(points);
        }
    }
}
