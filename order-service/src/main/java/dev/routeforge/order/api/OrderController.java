package dev.routeforge.order.api;

import dev.routeforge.order.OrderRepository;
import dev.routeforge.order.OrderService;
import jakarta.validation.Valid;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST API.
 * <pre>
 * POST /orders                 create (header Idempotency-Key required) -> 201 new, 200 replay
 * GET  /orders/{id}            fetch one
 * GET  /orders/near?lat&lon    spatial search (PostGIS)
 * GET  /orders/stats?minutes   on-time rate and order-to-assignment latency percentiles
 * </pre>
 */
@RestController
@RequestMapping("/orders")
public class OrderController {
    private final OrderService service;
    private final OrderRepository repo;

    public OrderController(OrderService service, OrderRepository repo) {
        this.service = service;
        this.repo = repo;
    }

    @PostMapping
    public ResponseEntity<OrderView> create(@RequestHeader("Idempotency-Key") String key,
                                            @Valid @RequestBody CreateOrderRequest body) {
        var result = service.create(key, body);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.order());
    }

    @GetMapping("/{id}")
    public ResponseEntity<OrderView> get(@PathVariable UUID id) {
        return ResponseEntity.of(repo.findById(id));
    }

    @GetMapping("/near")
    public List<OrderView> near(@RequestParam double lat, @RequestParam double lon,
                                @RequestParam(defaultValue = "2000") double radiusM,
                                @RequestParam(required = false) String status,
                                @RequestParam(defaultValue = "50") int limit) {
        return repo.findNear(lat, lon, radiusM, status, Math.min(limit, 500));
    }

    @GetMapping("/stats")
    public Map<String, Object> stats(@RequestParam(defaultValue = "60") long minutes) {
        return repo.stats(Instant.now().minus(Duration.ofMinutes(minutes)));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }
}
