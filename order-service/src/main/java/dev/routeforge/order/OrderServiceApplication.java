package dev.routeforge.order;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Entry point. {@code @EnableScheduling} turns on the outbox relay's timer. */
@SpringBootApplication(scanBasePackages = {"dev.routeforge.order", "dev.routeforge.outbox"})
@EnableScheduling
public class OrderServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(OrderServiceApplication.class, args);
    }
}
