package dev.routeforge.optimizer;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.routeforge.common.events.OrderCreated;
import dev.routeforge.common.events.Topics;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRebalanceListener;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.WakeupException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * The optimizer's main loop. It uses a plain Kafka consumer (not {@code @KafkaListener})
 * because we need full control over WHEN offsets are committed.
 *
 * <pre>
 * loop:
 *   poll orders for up to 250 ms, add each to its zone's buffer (dedup by orderId)
 *   if the batch window has passed, or an urgent order arrived:
 *       solve every zone (in parallel, zones are independent)
 *       publish all plans to routes.planned and WAIT for Kafka to confirm
 *       re-publish orders no vehicle could take to orders.replan
 *       commit consumer offsets                     <-- only now
 *       clear buffers
 * </pre>
 *
 * <h2>Why commit last? (the crash question)</h2>
 * If the optimizer crashes halfway through a batch, offsets were not committed, so after
 * restart Kafka redelivers the same orders and they are planned again. Nothing is lost.
 * The cost: a plan might be published twice (crash after publish, before commit). The
 * dispatch service handles that with a UNIQUE constraint on order id, so an order can
 * never be assigned twice. At-least-once delivery + idempotent consumer = effectively once.
 *
 * <h2>Scaling out</h2>
 * Run more optimizer instances: Kafka splits the partitions among them. Orders are keyed by
 * zone, so a zone's orders always meet in the same instance's buffer.
 */
@Component
public class BatchLoop implements SmartLifecycle {
    private static final Logger log = LoggerFactory.getLogger(BatchLoop.class);

    private final ConsumerFactory<String, String> consumerFactory;
    private final KafkaTemplate<String, String> kafka;
    private final ZoneOptimizer optimizer;
    private final ObjectMapper json;
    private final long batchWindowMs;
    private final int maxStopsPerSolve;
    private final ExecutorService solverPool;

    private volatile boolean running = false;
    private Thread thread;
    private Consumer<String, String> consumer;
    /** zone -> (orderId -> order). LinkedHashMap keeps arrival order; map dedups replays. */
    private final Map<String, LinkedHashMap<java.util.UUID, OrderCreated>> buffers = new HashMap<>();

    public BatchLoop(ConsumerFactory<String, String> consumerFactory, KafkaTemplate<String, String> kafka,
                     ZoneOptimizer optimizer, ObjectMapper json,
                     @Value("${routeforge.optimizer.batch-window-ms}") long batchWindowMs,
                     @Value("${routeforge.optimizer.max-stops-per-solve}") int maxStopsPerSolve,
                     @Value("${routeforge.optimizer.solver-threads}") int solverThreads) {
        this.consumerFactory = consumerFactory;
        this.kafka = kafka;
        this.optimizer = optimizer;
        this.json = json;
        this.batchWindowMs = batchWindowMs;
        this.maxStopsPerSolve = maxStopsPerSolve;
        this.solverPool = Executors.newFixedThreadPool(solverThreads);
    }

    @Override
    public void start() {
        running = true;
        thread = new Thread(this::run, "optimizer-batch-loop");
        thread.start();
    }

    @Override
    public void stop() {
        running = false;
        if (consumer != null) consumer.wakeup(); // makes a blocked poll() throw WakeupException
        try {
            thread.join(10_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        solverPool.shutdownNow();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void run() {
        consumer = consumerFactory.createConsumer();
        // On a rebalance we may lose partitions whose orders sit in our buffers uncommitted.
        // Drop the buffers: the new owner will re-read those orders from the last commit.
        consumer.subscribe(List.of(Topics.ORDERS_CREATED, Topics.ORDERS_REPLAN), new ConsumerRebalanceListener() {
            @Override public void onPartitionsRevoked(java.util.Collection<TopicPartition> parts) { buffers.clear(); }
            @Override public void onPartitionsAssigned(java.util.Collection<TopicPartition> parts) {}
        });
        long batchStarted = System.currentTimeMillis();
        try {
            while (running) {
                boolean urgent = false;
                for (ConsumerRecord<String, String> rec : consumer.poll(Duration.ofMillis(250))) {
                    try {
                        OrderCreated o = json.readValue(rec.value(), OrderCreated.class);
                        buffers.computeIfAbsent(o.zone(), z -> new LinkedHashMap<>()).put(o.orderId(), o);
                        urgent |= o.urgent();
                    } catch (Exception e) {
                        log.warn("Skipping malformed order event at {}: {}", rec.offset(), e.getMessage());
                    }
                }
                boolean windowElapsed = System.currentTimeMillis() - batchStarted >= batchWindowMs;
                if ((windowElapsed || urgent) && !buffers.isEmpty()) {
                    solveAndPublish();
                    consumer.commitSync(); // the safe point: everything polled so far is planned and published
                    buffers.clear();
                    batchStarted = System.currentTimeMillis();
                } else if (windowElapsed) {
                    batchStarted = System.currentTimeMillis();
                }
            }
        } catch (WakeupException e) {
            // normal shutdown
        } catch (Exception e) {
            // Crash without committing: offsets stay where they were, orders will be replayed.
            log.error("Batch loop failed; orders since the last commit will be replayed on restart", e);
        } finally {
            consumer.close();
        }
    }

    private void solveAndPublish() throws Exception {
        Instant now = Instant.now();
        List<CompletableFuture<ZoneOptimizer.Result>> jobs = new ArrayList<>();
        for (var entry : buffers.entrySet()) {
            List<OrderCreated> all = new ArrayList<>(entry.getValue().values());
            // Split very large zones so a single solve stays inside its time budget.
            for (int i = 0; i < all.size(); i += maxStopsPerSolve) {
                List<OrderCreated> chunk = all.subList(i, Math.min(all.size(), i + maxStopsPerSolve));
                jobs.add(CompletableFuture.supplyAsync(() -> optimizer.optimize(entry.getKey(), chunk, now), solverPool));
            }
        }
        List<CompletableFuture<?>> sends = new ArrayList<>();
        for (var job : jobs) {
            ZoneOptimizer.Result r = job.get();
            sends.add(kafka.send(Topics.ROUTES_PLANNED, r.plan().zone(), json.writeValueAsString(r.plan())));
            for (OrderCreated d : r.dropped()) {
                sends.add(kafka.send(Topics.ORDERS_REPLAN, d.zone(), json.writeValueAsString(d)));
            }
        }
        // Wait for Kafka to acknowledge every message before we allow the offset commit.
        CompletableFuture.allOf(sends.toArray(CompletableFuture[]::new)).get(30, TimeUnit.SECONDS);
    }
}
