package dev.routeforge.dispatch.live;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/** The map page (static/index.html) connects to ws://host:8084/ws/live. */
@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {
    private final LiveMapSocket liveMap;

    public WebSocketConfig(LiveMapSocket liveMap) {
        this.liveMap = liveMap;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(liveMap, "/ws/live").setAllowedOrigins("*");
    }
}
