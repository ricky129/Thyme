package com.ricky.thyme.feature.telemetry;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * One monotonic one-second clock shared by periodic tasks.
 */
public final class MetricScheduler implements AutoCloseable {

    private static final long TICK_NANOS = Duration.ofSeconds(1).toNanos();
    private final ScheduledExecutorService executor;
    private final List<Job> jobs = new ArrayList<>();
    private ScheduledFuture<?> task;
    private long tick;

    public MetricScheduler() {
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "thyme-metric-ticker");
            thread.setDaemon(true);
            return thread;
        });
    }

    // Registers a periodic task. Cadence must be a positive whole number of seconds.
    public synchronized void register(Duration cadence, Runnable task) {
        if (task == null)
            throw new IllegalArgumentException("Task must not be null");
        long seconds = cadence.toSeconds();
        if (seconds <= 0 || cadence.toNanos() != seconds * TICK_NANOS)
            throw new IllegalArgumentException("Cadence must be a positive whole number of seconds");
        jobs.add(new Job(seconds, task));
    }

    // Removes page-specific registrations before the page is shown again.
    public synchronized void clear() {
        jobs.clear();
        tick = 0;
    }

    // Starts the shared clock once; the first tick occurs after one second.
    public synchronized void start() {
        if (task == null)
            task = executor.scheduleAtFixedRate(this::tick, 1, 1, TimeUnit.SECONDS);
    }

    // Stops delivery without destroying the scheduler; it may be started again on page show.
    public synchronized void stop() {
        if (task != null) {
            task.cancel(false);
            task = null;
        }
    }

    // Performs one tick synchronously; useful for deterministic tests and manual clocks.
    public synchronized void testTickNow() {
        tick();
    }

    private synchronized void tick() {
        tick++;
        for (Job job : jobs) {
            if (tick % job.cadenceSeconds == 0) {
                job.task.run();
            }
        }
    }

    @Override
    public synchronized void close() {
        stop();
        executor.shutdownNow();
    }

    private record Job(long cadenceSeconds, Runnable task) {

    }
}
