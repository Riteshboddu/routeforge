package dev.routeforge.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import dev.routeforge.order.api.CreateOrderRequest;
import dev.routeforge.order.api.OrderView;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Starts REAL PostgreSQL+PostGIS and Kafka in Docker containers (Testcontainers) and tests
 * the service end to end. Skipped automatically on machines without Docker; GitHub Actions
 * runners have Docker, so CI always runs it.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OrderServiceIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"));

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:3.9.1");

    @Autowired TestRestTemplate http;
    @Autowired JdbcClient jdbc;

    private HttpEntity<CreateOrderRequest> request(String key, double lat, double lon) {
        HttpHeaders h = new HttpHeaders();
        h.set("Idempotency-Key", key);
        Instant now = Instant.now();
        return new HttpEntity<>(new CreateOrderRequest("cust-1", lat, lon, 2, now, now.plusSeconds(3600), false), h);
    }

    @Test
    void sameIdempotencyKeyCreatesOnlyOneOrder() {
        String key = UUID.randomUUID().toString();
        var first = http.postForEntity("/orders", request(key, 12.9352, 77.6245), OrderView.class);
        var retry = http.postForEntity("/orders", request(key, 12.9352, 77.6245), OrderView.class);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(retry.getBody().id()).isEqualTo(first.getBody().id());
        assertThat(first.getBody().zone()).hasSize(5);
    }

    @Test
    void outboxRowIsPublishedToKafka() {
        var res = http.postForEntity("/orders", request(UUID.randomUUID().toString(), 12.97, 77.60), OrderView.class);
        String id = res.getBody().id().toString();
        // The relay runs every 200 ms; within a few seconds the row must be marked published.
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(
                jdbc.sql("SELECT count(*) FROM outbox WHERE payload->>'orderId' = :id AND published_at IS NOT NULL")
                        .param("id", id).query(Long.class).single()).isEqualTo(1L));
    }

    @Test
    void spatialSearchFindsNearbyOrdersOnly() {
        http.postForEntity("/orders", request(UUID.randomUUID().toString(), 13.0358, 77.5970), OrderView.class); // Hebbal
        http.postForEntity("/orders", request(UUID.randomUUID().toString(), 12.8452, 77.6602), OrderView.class); // E-City
        List<OrderView> near = http.exchange("/orders/near?lat=13.0358&lon=77.5970&radiusM=1000", HttpMethod.GET, null,
                new ParameterizedTypeReference<List<OrderView>>() {}).getBody();
        assertThat(near).isNotEmpty().allSatisfy(o -> assertThat(o.lat()).isGreaterThan(13.0));
    }

    @Test
    void invalidTimeWindowIsRejected() {
        HttpHeaders h = new HttpHeaders();
        h.set("Idempotency-Key", UUID.randomUUID().toString());
        Instant now = Instant.now();
        var bad = new CreateOrderRequest("c", 12.9, 77.6, 1, now, now.minusSeconds(60), false);
        var res = http.postForEntity("/orders", new HttpEntity<>(bad, h), String.class);
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
