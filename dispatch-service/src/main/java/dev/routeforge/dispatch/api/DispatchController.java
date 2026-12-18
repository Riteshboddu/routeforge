package dev.routeforge.dispatch.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.routeforge.common.events.DeliveryEvent;
import dev.routeforge.common.events.Topics;
import dev.routeforge.dispatch.DispatchRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * <pre>
 * POST /drivers                      register / start shift   {"driverId","capacity","shiftHours"}
 * GET  /drivers                      all drivers and their status
 * POST /drivers/{id}/unavailable     simulate a breakdown (triggers re-routing)
 * GET  /routes/active                pending and assigned routes (the map uses this)
 * </pre>
 */
@RestController
public class DispatchController {
    public record RegisterDriver(String driverId, @Min(1) int capacity, @Min(1) int shiftHours) {}

    private final DispatchRepository repo;
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper json;

    public DispatchController(DispatchRepository repo, KafkaTemplate<String, String> kafka, ObjectMapper json) {
        this.repo = repo;
        this.kafka = kafka;
        this.json = json;
    }

    @PostMapping("/drivers")
    public ResponseEntity<Void> register(@Valid @RequestBody RegisterDriver body) {
        repo.upsertDriver(body.driverId(), body.capacity(), Instant.now().plus(Duration.ofHours(body.shiftHours())));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/drivers")
    public List<Map<String, Object>> drivers() {
        return repo.listDrivers();
    }

    /**
     * Publishes the same event a driver app would send. Going through Kafka (instead of
     * calling the service directly) means the simulator also hears it and stops that driver.
     */
    @PostMapping("/drivers/{id}/unavailable")
    public ResponseEntity<Void> unavailable(@PathVariable String id) throws Exception {
        var e = new DeliveryEvent(DeliveryEvent.Type.DRIVER_UNAVAILABLE, id, null, null, Instant.now());
        kafka.send(Topics.DELIVERY_EVENTS, id, json.writeValueAsString(e)).get();
        return ResponseEntity.accepted().build();
    }

    @GetMapping("/routes/active")
    public List<DispatchRepository.RouteRow> activeRoutes() {
        return repo.activeRoutes();
    }
}
