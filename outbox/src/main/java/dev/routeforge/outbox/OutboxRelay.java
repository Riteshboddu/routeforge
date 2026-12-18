package dev.routeforge.outbox;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publishes outbox rows to Kafka.
 *
 * <p>Delivery guarantee: AT LEAST ONCE. If the process dies after Kafka accepted a message
 * but before {@code published_at} is committed, the row is sent again after restart. That
 * is why every consumer in RouteForge is idempotent (safe to process the same event twice).
 * Exactly-once across a database and Kafka would need distributed transactions, which are
 * slow and complex; at-least-once plus idempotent consumers gets the same visible result.
 */
@Component
public class OutboxRelay {
    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private final OutboxRepository outbox;
    private final KafkaTemplate<String, String> kafka;
    private final int batchSize;

    public OutboxRelay(OutboxRepository outbox, KafkaTemplate<String, String> kafka,
                       @Value("${routeforge.outbox.batch-size}") int batchSize, MeterRegistry metrics) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.batchSize = batchSize;
        // Exposed at /actuator/prometheus. If this keeps growing, the relay is falling behind.
        Gauge.builder("outbox.unpublished", outbox, OutboxRepository::countUnpublished).register(metrics);
    }

    @Scheduled(fixedDelayString = "${routeforge.outbox.poll-ms}")
    @Transactional
    public void publishBatch() {
        List<OutboxRepository.OutboxRow> rows = outbox.lockBatch(batchSize);
        if (rows.isEmpty()) return;
        // Send all, then wait for all: batching sends is much faster than one round trip each.
        List<CompletableFuture<?>> sends = new ArrayList<>(rows.size());
        for (var row : rows) sends.add(kafka.send(row.topic(), row.key(), row.payload()));
        try {
            CompletableFuture.allOf(sends.toArray(CompletableFuture[]::new)).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            // Throwing rolls back the transaction: rows stay unpublished and are retried next tick.
            log.warn("Kafka send failed, will retry {} outbox rows: {}", rows.size(), e.toString());
            throw new IllegalStateException(e);
        }
        outbox.markPublished(rows.stream().map(OutboxRepository.OutboxRow::id).toList());
    }
}
