package dev.routeforge.optimizer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import dev.routeforge.common.events.Topics;
import dev.routeforge.routing.matrix.HaversineMatrixProvider;
import dev.routeforge.routing.matrix.MatrixProvider;
import dev.routeforge.routing.matrix.OsrmMatrixProvider;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class OptimizerConfig {

    /** OSRM when configured, with straight-line distance as the fallback. */
    @Bean
    MatrixProvider matrixProvider(@Value("${routeforge.matrix.osrm-url}") String osrmUrl,
                                  @Value("${routeforge.matrix.detour-factor}") double detour,
                                  @Value("${routeforge.matrix.speed-mps}") double speed) {
        var haversine = new HaversineMatrixProvider(detour, speed);
        return osrmUrl == null || osrmUrl.isBlank() ? haversine : new OsrmMatrixProvider(osrmUrl, haversine);
    }

    @Bean
    NewTopic routesPlanned(@Value("${routeforge.topic-partitions}") int p) {
        return TopicBuilder.name(Topics.ROUTES_PLANNED).partitions(p).replicas(1).build();
    }

    @Bean
    NewTopic ordersCreated(@Value("${routeforge.topic-partitions}") int p) {
        return TopicBuilder.name(Topics.ORDERS_CREATED).partitions(p).replicas(1).build();
    }

    @Bean
    NewTopic ordersReplan(@Value("${routeforge.topic-partitions}") int p) {
        return TopicBuilder.name(Topics.ORDERS_REPLAN).partitions(p).replicas(1).build();
    }

    @Bean
    ObjectMapper objectMapper() {
        return new ObjectMapper().registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }
}
