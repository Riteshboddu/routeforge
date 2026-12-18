package dev.routeforge.order;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import dev.routeforge.common.events.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Creates the topics this service produces (Spring's KafkaAdmin does it at startup if they
 * are missing). Messages are JSON strings; every service uses the same plain ObjectMapper,
 * so there is no hidden type information in headers.
 */
@Configuration
public class KafkaConfig {
    @Bean
    NewTopic ordersCreated(@Value("${routeforge.topic-partitions}") int partitions) {
        return TopicBuilder.name(Topics.ORDERS_CREATED).partitions(partitions).replicas(1).build();
    }

    @Bean
    ObjectMapper objectMapper() {
        return new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }
}
