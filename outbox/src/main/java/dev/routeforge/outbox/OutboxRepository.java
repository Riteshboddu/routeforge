package dev.routeforge.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Writes and reads the outbox table. Call {@link #add} inside the same {@code @Transactional}
 * method that changes your business data; that is the whole trick of the pattern.
 */
@Repository
public class OutboxRepository {
    public record OutboxRow(long id, String topic, String key, String payload) {}

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public OutboxRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Serializes {@code event} to JSON and queues it for {@code topic}. */
    public void addEvent(String topic, String key, Object event) {
        try {
            add(topic, key, json.writeValueAsString(event));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    public void add(String topic, String key, String jsonPayload) {
        jdbc.sql("INSERT INTO outbox (topic, msg_key, payload) VALUES (:t, :k, :p::jsonb)")
                .param("t", topic).param("k", key).param("p", jsonPayload).update();
    }

    /**
     * Locks the oldest unpublished rows. {@code SKIP LOCKED} lets several order-service
     * instances run the relay at once: each grabs a different set of rows instead of waiting.
     * Must be called inside a transaction (the lock lasts until commit).
     */
    public List<OutboxRow> lockBatch(int limit) {
        return jdbc.sql("""
                        SELECT id, topic, msg_key, payload::text AS payload FROM outbox
                        WHERE published_at IS NULL ORDER BY id LIMIT :n
                        FOR UPDATE SKIP LOCKED
                        """)
                .param("n", limit)
                .query((rs, i) -> new OutboxRow(rs.getLong("id"), rs.getString("topic"), rs.getString("msg_key"),
                        rs.getString("payload")))
                .list();
    }

    public void markPublished(List<Long> ids) {
        jdbc.sql("UPDATE outbox SET published_at = now() WHERE id = ANY(:ids)")
                .param("ids", ids.toArray(Long[]::new)).update();
    }

    public long countUnpublished() {
        return jdbc.sql("SELECT count(*) FROM outbox WHERE published_at IS NULL").query(Long.class).single();
    }
}
