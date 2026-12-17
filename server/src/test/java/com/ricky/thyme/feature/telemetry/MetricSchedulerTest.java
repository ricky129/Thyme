package com.ricky.thyme.feature.telemetry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class MetricSchedulerTest {
    @Test
    void runsTaskAtConfiguredSecondCadence() {
        List<Integer> ticks = new ArrayList<>();
        AtomicInteger calls = new AtomicInteger();
        try (MetricScheduler scheduler = new MetricScheduler()) {
            scheduler.register(Duration.ofSeconds(5), () -> {
                int call = calls.incrementAndGet();
                ticks.add(call);
            });
            for (int i = 0; i < 10; i++) scheduler.testTickNow();
        }
        assertEquals(2, calls.get());
        assertEquals(List.of(1, 2), ticks);
    }

    @Test
    void clearRemovesRegisteredTasksAndResetsTick() {
        AtomicInteger calls = new AtomicInteger();
        try (MetricScheduler scheduler = new MetricScheduler()) {
            scheduler.register(Duration.ofSeconds(2), calls::incrementAndGet);
            scheduler.testTickNow();
            scheduler.clear();
            scheduler.testTickNow();
            scheduler.testTickNow();
        }
        assertEquals(0, calls.get());
    }

    @Test
    void rejectsNonPositiveOrSubSecondCadences() {
        try (MetricScheduler scheduler = new MetricScheduler()) {
            assertThrows(IllegalArgumentException.class, () -> scheduler.register(Duration.ZERO, () -> {}));
            assertThrows(IllegalArgumentException.class, () -> scheduler.register(Duration.ofMillis(500), () -> {}));
            assertThrows(IllegalArgumentException.class, () -> scheduler.register(Duration.ofSeconds(1), null));
        }
    }
}
