package dev.routeforge.dispatch;

import dev.routeforge.dispatch.live.LiveMapSocket;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the assignment integer program every few seconds. Kept separate from
 * {@link DispatchService} so the {@code @Transactional} proxy applies (Spring only wraps
 * calls that come from another bean).
 */
@Component
public class AssignmentScheduler {
    private final DispatchService service;
    private final LiveMapSocket live;

    public AssignmentScheduler(DispatchService service, LiveMapSocket live) {
        this.service = service;
        this.live = live;
    }

    @Scheduled(fixedDelayString = "${routeforge.dispatch.assign-every-ms}")
    public void tick() {
        if (!service.assignPendingRoutes().isEmpty()) live.routesChanged();
    }
}
