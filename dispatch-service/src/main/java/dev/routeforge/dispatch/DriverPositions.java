package dev.routeforge.dispatch;

import dev.routeforge.common.events.DriverLocation;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Latest smoothed position of every driver, fed by the driver.locations topic.
 *
 * <p>Every dispatch instance must see ALL drivers, so the listener uses a unique consumer
 * group per instance (broadcast), unlike the other listeners, which share one group so
 * that each event is handled once (work queue). Same Kafka, two different patterns.
 */
@Component
public class DriverPositions {
    private final Map<String, DriverLocation> latest = new ConcurrentHashMap<>();

    public void update(DriverLocation l) {
        latest.merge(l.driverId(), l, (old, neu) -> neu.timestamp() >= old.timestamp() ? neu : old);
    }

    public Optional<DriverLocation> get(String driverId) {
        return Optional.ofNullable(latest.get(driverId));
    }

    public Collection<DriverLocation> all() {
        return latest.values();
    }
}
