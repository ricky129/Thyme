package com.ricky.thyme.feature.dashboard;

import com.ricky.thyme.feature.cpu.OshiCpuProvider;
import com.ricky.thyme.feature.cpu.RCpuSnapshot;
import com.ricky.thyme.feature.disk.IDiskProvider;
import com.ricky.thyme.feature.disk.RDiskSnapshot;
import com.ricky.thyme.feature.gpu.OshiGpuProvider;
import com.ricky.thyme.feature.gpu.RGpuSnapshot;
import com.ricky.thyme.feature.host.IHostProvider;
import com.ricky.thyme.feature.host.RHostSnapshot;
import com.ricky.thyme.feature.memory.OshiMemoryProvider;
import com.ricky.thyme.feature.memory.RMemorySnapshot;
import com.ricky.thyme.feature.network.INetworkProvider;
import com.ricky.thyme.feature.network.RNetworkSnapshot;
import com.ricky.thyme.feature.services.RServiceSnapshot;
import com.ricky.thyme.feature.services.ServiceProvider;
import com.ricky.thyme.feature.telemetry.EventLogBuffer;
import com.ricky.thyme.feature.telemetry.EventTransitionTracker;
import com.ricky.thyme.feature.telemetry.IViewerPresence;
import com.ricky.thyme.feature.telemetry.MetricScheduler;
import com.ricky.thyme.feature.telemetry.TimeSeriesBuffer;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Owns background telemetry scheduling, time-series buffers, event logs, and adaptive sampling
 * based on {@link IViewerPresence}.
 */
public final class TelemetryService implements AutoCloseable {
    public static final int DEFAULT_IDLE_SERVICES_SECONDS = 60;
    private static final int HEAVY_CADENCE_SECONDS = 5;

    public record Providers(
            Supplier<RCpuSnapshot> cpu,
            Supplier<RMemorySnapshot> memory,
            Supplier<List<RGpuSnapshot>> gpu,
            AutoCloseable gpuResource,
            IDiskProvider disk,
            ServiceProvider services,
            IHostProvider host,
            INetworkProvider network) {

        public static Providers of(
                OshiCpuProvider cpuProvider,
                OshiMemoryProvider memoryProvider,
                OshiGpuProvider gpuProvider,
                IDiskProvider diskProvider,
                ServiceProvider serviceProvider,
                IHostProvider hostProvider,
                INetworkProvider networkProvider) {
            return new Providers(
                    cpuProvider == null ? null : cpuProvider::read,
                    memoryProvider == null ? null : memoryProvider::read,
                    gpuProvider == null ? null : gpuProvider::read,
                    gpuProvider,
                    diskProvider,
                    serviceProvider,
                    hostProvider,
                    networkProvider);
        }

        public static Providers empty() {
            return new Providers(null, null, null, null, null, null, null, null);
        }
    }

    private final Supplier<RCpuSnapshot> cpuReader;
    private final Supplier<RMemorySnapshot> memoryReader;
    private final AutoCloseable gpuResource;
    private final Supplier<List<RGpuSnapshot>> gpuReader;
    private final IDiskProvider diskProvider;
    private final ServiceProvider serviceProvider;
    private final IHostProvider hostProvider;
    private final INetworkProvider networkProvider;
    private final IViewerPresence viewerPresence;
    private final int idleServicesTicks;

    private final AtomicReference<RDashboardSnapshot> snapshot = new AtomicReference<>();
    private final TimeSeriesBuffer cpuHistory = new TimeSeriesBuffer();
    private final TimeSeriesBuffer memoryHistory = new TimeSeriesBuffer();
    private final TimeSeriesBuffer swapHistory = new TimeSeriesBuffer();
    private final TimeSeriesBuffer networkRxHistory = new TimeSeriesBuffer();
    private final TimeSeriesBuffer networkTxHistory = new TimeSeriesBuffer();
    private final TimeSeriesBuffer gpuHistory = new TimeSeriesBuffer();
    private final TimeSeriesBuffer gpuVramHistory = new TimeSeriesBuffer();
    private final TimeSeriesBuffer gpuEncoderHistory = new TimeSeriesBuffer();
    private final TimeSeriesBuffer gpuDecoderHistory = new TimeSeriesBuffer();
    private final TimeSeriesBuffer gpuPcieTxHistory = new TimeSeriesBuffer();
    private final TimeSeriesBuffer gpuPcieRxHistory = new TimeSeriesBuffer();
    private final TimeSeriesBuffer diskIoHistory = new TimeSeriesBuffer();
    private final AtomicReference<List<TimeSeriesBuffer>> coreHistories
            = new AtomicReference<>(List.of());
    private final Map<String, FilesystemHistory> filesystemHistories = new HashMap<>();
    private final MetricScheduler scheduler = new MetricScheduler();
    private final EventLogBuffer eventLog = new EventLogBuffer();
    private final EventTransitionTracker transitions = new EventTransitionTracker(eventLog);
    private final AtomicReference<Set<String>> failedServices = new AtomicReference<>(Set.of());
    private final AtomicReference<String> pageError = new AtomicReference<>();
    private final AtomicReference<String> serviceMessage = new AtomicReference<>("Loading services...");
    private final AtomicBoolean loading = new AtomicBoolean();
    private final AtomicBoolean heavyRefreshing = new AtomicBoolean();
    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicInteger idleServiceTickCounter = new AtomicInteger();

    public TelemetryService(Providers providers, IViewerPresence viewerPresence) {
        this(providers, viewerPresence, DEFAULT_IDLE_SERVICES_SECONDS);
    }

    public TelemetryService(
            Providers providers,
            IViewerPresence viewerPresence,
            int idleServicesSeconds) {
        if (idleServicesSeconds < HEAVY_CADENCE_SECONDS) {
            throw new IllegalArgumentException(
                    "idleServicesSeconds must be at least " + HEAVY_CADENCE_SECONDS);
        }
        Providers resolved = providers == null ? Providers.empty() : providers;
        this.cpuReader = resolved.cpu();
        this.memoryReader = resolved.memory();
        this.gpuResource = resolved.gpuResource();
        this.gpuReader = resolved.gpu();
        this.diskProvider = resolved.disk();
        this.serviceProvider = resolved.services();
        this.hostProvider = resolved.host();
        this.networkProvider = resolved.network();
        this.viewerPresence = viewerPresence == null ? IViewerPresence.ALWAYS_ACTIVE : viewerPresence;
        this.idleServicesTicks = Math.max(1, idleServicesSeconds / HEAVY_CADENCE_SECONDS);

        scheduler.register(Duration.ofSeconds(1), this::sampleLight);
        scheduler.register(Duration.ofSeconds(1), this::sampleGpuIfActive);
        scheduler.register(Duration.ofSeconds(HEAVY_CADENCE_SECONDS), this::sampleServicesAdaptive);
    }

    public void start() {
        if (running.compareAndSet(false, true)) {
            scheduler.start();
        }
    }

    public void stop() {
        if (running.compareAndSet(true, false)) {
            scheduler.stop();
        }
    }

    public boolean isRunning() {
        return running.get();
    }

    public void refresh(Executor background) {
        if (background == null || !loading.compareAndSet(false, true)) {
            return;
        }
        try {
            background.execute(() -> {
                try {
                    sampleLight();
                    if (viewerPresence.hasActiveViewers()) {
                        idleServiceTickCounter.set(0);
                        sampleGpu();
                        sampleServices();
                    }
                } finally {
                    loading.set(false);
                }
            });
        } catch (RejectedExecutionException e) {
            loading.set(false);
            pageError.set("Refresh not started: " + message(e));
        }
    }

    public void triggerImmediateHeavyRefresh(Executor background) {
        if (background == null || !heavyRefreshing.compareAndSet(false, true)) {
            return;
        }
        try {
            background.execute(() -> {
                try {
                    idleServiceTickCounter.set(0);
                    sampleGpu();
                    sampleServices();
                } finally {
                    heavyRefreshing.set(false);
                }
            });
        } catch (RejectedExecutionException e) {
            heavyRefreshing.set(false);
            pageError.set("Refresh not started: " + message(e));
        }
    }

    @Override
    public void close() {
        running.set(false);
        scheduler.close();
        if (gpuResource != null) {
            try {
                gpuResource.close();
            } catch (Exception ignored) {
                // Best-effort cleanup on shutdown.
            }
        }
    }

    private void sampleGpuIfActive() {
        if (!viewerPresence.hasActiveViewers()) {
            return;
        }
        sampleGpu();
    }

    private void sampleServicesAdaptive() {
        if (viewerPresence.hasActiveViewers()) {
            idleServiceTickCounter.set(0);
            sampleServices();
            return;
        }
        int elapsed = idleServiceTickCounter.incrementAndGet();
        if (elapsed >= idleServicesTicks) {
            idleServiceTickCounter.set(0);
            sampleServices();
        }
    }

    void sampleLight() {
        RCpuSnapshot cpu = null;
        RMemorySnapshot memory = null;
        RDiskSnapshot disk = null;
        Map<String, String> errors = new LinkedHashMap<>();
        if (cpuReader != null) {
            try {
                cpu = cpuReader.get();
                recordProviderOk("CPU");
            } catch (RuntimeException e) {
                errors.put("CPU", message(e));
                recordProviderError("CPU", message(e));
            }
        }
        if (memoryReader != null) {
            try {
                memory = memoryReader.get();
                recordProviderOk("RAM");
            } catch (RuntimeException e) {
                errors.put("RAM", message(e));
                recordProviderError("RAM", message(e));
            }
        }
        if (diskProvider != null) {
            try {
                disk = diskProvider.read();
                recordProviderOk("Disks");
            } catch (IOException | RuntimeException e) {
                errors.put("Disks", message(e));
                recordProviderError("Disks", message(e));
            }
        }
        RNetworkSnapshot network = null;
        if (networkProvider != null) {
            try {
                network = networkProvider.read();
                recordProviderOk("Network");
            } catch (IOException | RuntimeException e) {
                errors.put("Network", message(e));
                recordProviderError("Network", message(e));
            }
        }
        Double cpuUsage = cpu == null ? null : cpu.totalUsagePercent();
        cpuHistory.append(cpuUsage == null ? Double.NaN : cpuUsage);
        appendCoreHistories(cpu);
        networkRxHistory.append(network == null ? Double.NaN : mbps(network.rxBytesPerSecond()));
        networkTxHistory.append(network == null ? Double.NaN : mbps(network.txBytesPerSecond()));
        memoryHistory.append(memory == null
                ? Double.NaN
                : ratio(memory.usedBytes(), memory.totalBytes()));
        swapHistory.append(memory == null || memory.swapTotalBytes() <= 0
                ? Double.NaN : ratio(memory.swapUsedBytes(), memory.swapTotalBytes()));
        diskIoHistory.append(totalFilesystemIo(disk));
        if (disk != null) {
            for (RDiskSnapshot.Filesystem fs : disk.filesystems()) {
                FilesystemHistory history = filesystemHistory(fs.mountPoint());
                history.read().append(mib(fs.readBytesPerSecond()));
                history.write().append(mib(fs.writeBytesPerSecond()));
                filesystemEvent(fs);
            }
        }
        updateSnapshot(cpu, memory, null, disk, null, errors, readHost(), network);
    }

    private RHostSnapshot readHost() {
        RDashboardSnapshot current = snapshot.get();
        if (hostProvider == null) {
            return current == null ? null : current.host();
        }
        try {
            return hostProvider.read();
        } catch (RuntimeException ignored) {
            // Host identity is cosmetic: keep the last good values.
            return current == null ? null : current.host();
        }
    }

    private void appendCoreHistories(RCpuSnapshot cpu) {
        int coreCount = cpu == null ? coreHistories.get().size() : cpu.cores().size();
        ensureCoreHistories(coreCount);
        List<TimeSeriesBuffer> histories = coreHistories.get();
        for (int index = 0; index < histories.size(); index++) {
            Double usage = cpu == null || index >= cpu.cores().size()
                    ? null : cpu.cores().get(index).usagePercent();
            histories.get(index).append(usage == null ? Double.NaN : usage);
        }
    }

    private void ensureCoreHistories(int coreCount) {
        List<TimeSeriesBuffer> current = coreHistories.get();
        if (current.size() == coreCount) {
            return;
        }
        List<TimeSeriesBuffer> next = new ArrayList<>();
        for (int index = 0; index < coreCount; index++) {
            next.add(index < current.size() ? current.get(index) : new TimeSeriesBuffer());
        }
        coreHistories.set(List.copyOf(next));
    }

    void sampleGpu() {
        if (gpuReader == null) {
            return;
        }
        try {
            List<RGpuSnapshot> gpus = gpuReader.get();
            RGpuSnapshot primary = gpus.isEmpty() ? null : gpus.getFirst();
            appendGpuHistories(primary);
            recordProviderOk("GPU");
            updateSnapshot(null, null, gpus, null, null, Map.of());
            for (RGpuSnapshot device : gpus) {
                thresholdEvent("temperature:" + device.name(), device.temperatureCelsius(),
                        80, 90, "GPU temperature");
            }
        } catch (RuntimeException e) {
            appendGpuHistories(null);
            String err = message(e);
            recordProviderError("GPU", err);
            updateSnapshot(null, null, null, null, null, Map.of("GPU", err));
        }
    }

    private void appendGpuHistories(RGpuSnapshot gpu) {
        if (gpu == null) {
            gpuHistory.append(Double.NaN);
            gpuVramHistory.append(Double.NaN);
            gpuEncoderHistory.append(Double.NaN);
            gpuDecoderHistory.append(Double.NaN);
            gpuPcieTxHistory.append(Double.NaN);
            gpuPcieRxHistory.append(Double.NaN);
            return;
        }
        gpuHistory.append(gpu.utilizationPercent() == null ? Double.NaN : gpu.utilizationPercent());
        double vramPct = gpu.memoryTotalBytes() != null && gpu.memoryTotalBytes() > 0
                && gpu.memoryUsedBytes() != null
                ? gpu.memoryUsedBytes() * 100.0 / gpu.memoryTotalBytes() : Double.NaN;
        gpuVramHistory.append(vramPct);
        gpuEncoderHistory.append(gpu.encoderUtilizationPercent() == null
                ? Double.NaN : gpu.encoderUtilizationPercent());
        gpuDecoderHistory.append(gpu.decoderUtilizationPercent() == null
                ? Double.NaN : gpu.decoderUtilizationPercent());
        gpuPcieTxHistory.append(gpu.pcieTxBytesPerSecond() == null
                ? Double.NaN : gpu.pcieTxBytesPerSecond() / 1024.0);
        gpuPcieRxHistory.append(gpu.pcieRxBytesPerSecond() == null
                ? Double.NaN : gpu.pcieRxBytesPerSecond() / 1024.0);
    }

    void sampleServices() {
        if (serviceProvider == null) {
            return;
        }
        try {
            List<RServiceSnapshot> services = serviceProvider.list();
            serviceMessage.set(services.size() + " services loaded.");
            Set<String> currentFailed = new HashSet<>();
            for (RServiceSnapshot service : services) {
                boolean failed = "failed".equalsIgnoreCase(service.active());
                if (failed) {
                    currentFailed.add(service.unit());
                }
                transition("service:" + service.unit(), failed ? "failed" : "ok",
                        failed ? "Service " + service.unit() + " failed"
                                : "Service " + service.unit() + " recovered",
                        failed ? EventLogBuffer.Severity.CRITICAL : EventLogBuffer.Severity.GOOD);
            }
            for (String previousFailed : failedServices.getAndSet(Set.copyOf(currentFailed))) {
                if (!currentFailed.contains(previousFailed)) {
                    transition("service:" + previousFailed, "ok",
                            "Service " + previousFailed + " recovered",
                            EventLogBuffer.Severity.GOOD);
                }
            }
            recordProviderOk("Services");
            updateSnapshot(null, null, null, null, services, Map.of());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            recordProviderError("Services", "Read interrupted");
        } catch (IOException | RuntimeException e) {
            recordProviderError("Services", message(e));
            serviceMessage.set("Error: " + message(e));
        }
    }

    void filesystemEvent(RDiskSnapshot.Filesystem filesystem) {
        thresholdEvent("filesystem:" + filesystem.mountPoint(),
                filesystem.utilizationPercent(), 85, 95,
                "Filesystem " + filesystem.mountPoint());
    }

    void updateSnapshot(RCpuSnapshot cpu, RMemorySnapshot memory, List<RGpuSnapshot> gpu,
            RDiskSnapshot disk, List<RServiceSnapshot> services, Map<String, String> errors) {
        updateSnapshot(cpu, memory, gpu, disk, services, errors, null);
    }

    void updateSnapshot(RCpuSnapshot cpu, RMemorySnapshot memory, List<RGpuSnapshot> gpu,
            RDiskSnapshot disk, List<RServiceSnapshot> services, Map<String, String> errors,
            RHostSnapshot host) {
        updateSnapshot(cpu, memory, gpu, disk, services, errors, host, null);
    }

    void updateSnapshot(RCpuSnapshot cpu, RMemorySnapshot memory, List<RGpuSnapshot> gpu,
            RDiskSnapshot disk, List<RServiceSnapshot> services, Map<String, String> errors,
            RHostSnapshot host, RNetworkSnapshot network) {
        RDashboardSnapshot old = snapshot.get();
        snapshot.set(new RDashboardSnapshot(Instant.now(),
                cpu != null ? cpu : old == null ? null : old.cpu(),
                memory != null ? memory : old == null ? null : old.memory(),
                gpu != null ? gpu : old == null ? null : old.gpu(),
                disk != null ? disk : old == null ? null : old.disk(),
                services != null ? services : old == null ? List.of() : old.services(),
                errors.isEmpty() && old != null ? old.errors() : errors,
                host != null ? host : old == null ? null : old.host(),
                network != null ? network : old == null ? null : old.network()));
        pageError.set(errors.isEmpty() ? null : errors.values().iterator().next());
    }

    void testTickNow() {
        scheduler.testTickNow();
    }

    public RDashboardSnapshot snapshot() {
        return snapshot.get();
    }

    public TelemetryView view() {
        return new TelemetryView(
                snapshot.get(),
                cpuHistory,
                memoryHistory,
                swapHistory,
                networkRxHistory,
                networkTxHistory,
                gpuSeries(),
                diskIoHistory,
                coreHistories.get(),
                filesystemSeries(),
                eventLog,
                pageError.get());
    }

    TimeSeriesBuffer cpuHistory() {
        return cpuHistory;
    }

    TimeSeriesBuffer memoryHistory() {
        return memoryHistory;
    }

    TimeSeriesBuffer swapHistory() {
        return swapHistory;
    }

    TimeSeriesBuffer networkRxHistory() {
        return networkRxHistory;
    }

    TimeSeriesBuffer networkTxHistory() {
        return networkTxHistory;
    }

    TimeSeriesBuffer gpuHistory() {
        return gpuHistory;
    }

    TimeSeriesBuffer diskIoHistory() {
        return diskIoHistory;
    }

    RGpuSeries gpuSeries() {
        return new RGpuSeries(gpuHistory, gpuVramHistory, gpuEncoderHistory,
                gpuDecoderHistory, gpuPcieTxHistory, gpuPcieRxHistory);
    }

    List<TimeSeriesBuffer> coreHistories() {
        return coreHistories.get();
    }

    FilesystemHistory filesystemHistory(String mount) {
        synchronized (filesystemHistories) {
            return filesystemHistories.computeIfAbsent(mount, ignored
                    -> new FilesystemHistory(new TimeSeriesBuffer(), new TimeSeriesBuffer()));
        }
    }

    List<RFilesystemSeries> filesystemSeries() {
        RDashboardSnapshot current = snapshot.get();
        if (current == null || current.disk() == null) {
            return List.of();
        }
        List<RFilesystemSeries> series = new ArrayList<>();
        for (RDiskSnapshot.Filesystem filesystem : current.disk().filesystems()) {
            FilesystemHistory history = filesystemHistory(filesystem.mountPoint());
            series.add(RFilesystemSeries.from(filesystem, history.read(), history.write()));
        }
        return List.copyOf(series);
    }

    public EventLogBuffer eventLog() {
        return eventLog;
    }

    String pageError() {
        return pageError.get();
    }

    String serviceMessage() {
        return serviceMessage.get();
    }

    private void thresholdEvent(String key, Double value, double warning, double critical, String label) {
        String state = value == null ? "unknown"
                : value >= critical ? "critical"
                : value >= warning ? "warning" : "ok";
        String message = "ok".equals(state)
                ? label + " back to normal"
                : label + " above threshold (" + state + ")";
        EventLogBuffer.Severity severity = "critical".equals(state) ? EventLogBuffer.Severity.CRITICAL
                : "warning".equals(state) ? EventLogBuffer.Severity.WARM
                : EventLogBuffer.Severity.GOOD;
        transition(key, state, message, severity);
    }

    private void recordProviderError(String provider, String detail) {
        transition("provider:" + provider, "error", provider + " provider error: " + detail,
                EventLogBuffer.Severity.CRITICAL);
    }

    private void recordProviderOk(String provider) {
        transition("provider:" + provider, "ok", provider + " provider recovered",
                EventLogBuffer.Severity.GOOD);
    }

    private void transition(String key, String state, String message, EventLogBuffer.Severity severity) {
        transitions.transition(key, state, severity, message);
    }

    private static String message(Exception exception) {
        return exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
    }

    private static double totalFilesystemIo(RDiskSnapshot disk) {
        if (disk == null) {
            return Double.NaN;
        }
        double total = 0;
        boolean available = false;
        for (RDiskSnapshot.Filesystem filesystem : disk.filesystems()) {
            double value = combinedMib(filesystem);
            if (!Double.isNaN(value)) {
                total += value;
                available = true;
            }
        }
        return available ? total : Double.NaN;
    }

    private static double combinedMib(RDiskSnapshot.Filesystem filesystem) {
        boolean hasRead = filesystem.readBytesPerSecond() != null;
        boolean hasWrite = filesystem.writeBytesPerSecond() != null;
        if (!hasRead && !hasWrite) {
            return Double.NaN;
        }
        double bytes = (hasRead ? filesystem.readBytesPerSecond() : 0)
                + (hasWrite ? filesystem.writeBytesPerSecond() : 0);
        return bytes / (1024.0 * 1024);
    }

    private static double ratio(long used, long total) {
        return total == 0 ? 0.0 : Math.min(100.0, used * 100.0 / total);
    }

    private static double mbps(Double bytesPerSecond) {
        return bytesPerSecond == null
                ? Double.NaN : bytesPerSecond * 8.0 / 1_000_000.0;
    }

    private static double mib(Double bytesPerSecond) {
        return bytesPerSecond == null
                ? Double.NaN : bytesPerSecond / (1024.0 * 1024);
    }

    record FilesystemHistory(TimeSeriesBuffer read, TimeSeriesBuffer write) {
    }
}
