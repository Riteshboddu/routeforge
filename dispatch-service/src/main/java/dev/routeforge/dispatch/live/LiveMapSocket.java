package dev.routeforge.dispatch.live;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.routeforge.common.events.DriverLocation;
import dev.routeforge.dispatch.DispatchRepository;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * Pushes live updates to every open map page.
 *
 * <p>Instead of forwarding every single GPS update (hundreds per second), it collects the
 * latest position per driver and sends ONE message per second. Routes are re-sent only when
 * something changed. Throttling like this keeps browsers and the network happy.
 */
@Component
public class LiveMapSocket extends TextWebSocketHandler {
    private final Set<WebSocketSession> sessions = ConcurrentHashMap.newKeySet();
    private final Map<String, DriverLocation> pendingDrivers = new ConcurrentHashMap<>();
    private final AtomicBoolean routesDirty = new AtomicBoolean(true);
    private final ObjectMapper json;
    private final DispatchRepository repo;

    public LiveMapSocket(ObjectMapper json, @Lazy DispatchRepository repo) {
        this.json = json;
        this.repo = repo;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        // The decorator makes sends thread-safe and drops slow clients instead of blocking us.
        sessions.add(new ConcurrentWebSocketSessionDecorator(session, 5_000, 1 << 20));
        routesDirty.set(true);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.removeIf(s -> s.getId().equals(session.getId()));
    }

    public void driverMoved(DriverLocation l) {
        pendingDrivers.put(l.driverId(), l);
    }

    public void routesChanged() {
        routesDirty.set(true);
    }

    @Scheduled(fixedRate = 1000)
    void flush() throws IOException {
        if (sessions.isEmpty()) return;
        if (!pendingDrivers.isEmpty()) {
            var batch = Map.copyOf(pendingDrivers);
            pendingDrivers.keySet().removeAll(batch.keySet());
            broadcast(Map.of("type", "drivers", "drivers", batch.values()));
        }
        if (routesDirty.getAndSet(false)) {
            broadcast(Map.of("type", "routes", "routes", repo.activeRoutes()));
        }
    }

    private void broadcast(Object payload) throws IOException {
        TextMessage msg = new TextMessage(json.writeValueAsString(payload));
        for (WebSocketSession s : sessions) {
            try {
                if (s.isOpen()) s.sendMessage(msg);
            } catch (IOException | IllegalStateException e) {
                sessions.remove(s);
            }
        }
    }
}
