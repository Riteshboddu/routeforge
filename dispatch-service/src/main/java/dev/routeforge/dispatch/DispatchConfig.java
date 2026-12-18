package dev.routeforge.dispatch;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import dev.routeforge.common.events.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class DispatchConfig {

    @Bean
    NewTopic assignments(@Value("${routeforge.topic-partitions}") int p) {
        return TopicBuilder.name(Topics.ASSIGNMENTS).partitions(p).replicas(1).build();
    }

    @Bean
    NewTopic deliveryEvents(@Value("${routeforge.topic-partitions}") int p) {
        return TopicBuilder.name(Topics.DELIVERY_EVENTS).partitions(p).replicas(1).build();
    }

    @Bean
    ObjectMapper objectMapper() {
        return new ObjectMapper().registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }
}
