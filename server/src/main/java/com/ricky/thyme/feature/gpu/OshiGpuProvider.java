package com.ricky.thyme.feature.gpu;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import oshi.SystemInfo;
import oshi.hardware.GpuStats;
import oshi.hardware.GraphicsCard;

public final class OshiGpuProvider implements AutoCloseable {

    static final class TCard {

        final GraphicsCard gpu;
        final IGpuTelemetryBackend backend;
        final GpuStats stats;
        private boolean deviceResolved;
        private String deviceId;

        TCard(GraphicsCard gpu, IGpuTelemetryBackend backend) {
            this.gpu = Objects.requireNonNull(gpu, "gpu");
            this.backend = Objects.requireNonNull(backend, "backend");
            this.stats = openStatsSession(gpu);
        }

        synchronized String resolveDeviceId() {
            if (!deviceResolved) {
                if (backend.isAvailable())
                    deviceId = backend.findDevice(gpu.getName());
                deviceResolved = true;
            }
            return deviceId;
        }
    }

    private final List<TCard> cards;

    public OshiGpuProvider() {
        this(new SystemInfo().getHardware().getGraphicsCards().stream()
                .map(card -> new TCard(card, selectBackend(card)))
                .toList());
    }

    private OshiGpuProvider(List<TCard> cards) {
        this.cards = List.copyOf(Objects.requireNonNull(cards, "cards"));
    }

    static OshiGpuProvider testCreate(GraphicsCard gpu, IGpuTelemetryBackend backend) {
        return new OshiGpuProvider(List.of(new TCard(gpu, backend)));
    }

    static OshiGpuProvider testCreate(List<TCard> cards) {
        return new OshiGpuProvider(cards);
    }

    static IGpuTelemetryBackend selectBackend(GraphicsCard gpu) {
        Objects.requireNonNull(gpu, "gpu");
        return switch (normalizeVendor(gpu.getVendor())) {
            case "NVIDIA" ->
                new NvidiaExtended();
            case "AMD" ->
                new AmdExtended();
            case "Intel" ->
                new IntelExtended();
            default ->
                IGpuTelemetryBackend.UNSUPPORTED;
        };
    }

    public List<RGpuSnapshot> read() {
        List<RGpuSnapshot> devices = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (TCard card : cards)
            readCard(card, devices, errors);
        if (devices.isEmpty() && !errors.isEmpty())
            throw new IllegalStateException(String.join("; ", errors));
        return List.copyOf(devices);
    }

    @Override
    public void close() {
        for (TCard card : cards) {
            if (card.stats != null && !card.stats.isClosed())
                card.stats.close();
        }
    }

    private static GpuStats openStatsSession(GraphicsCard gpu) {
        try {
            return gpu.createStatsSession();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static void readCard(TCard card, List<RGpuSnapshot> devices, List<String> errors) {
        GraphicsCard gpu = card.gpu;
        IGpuTelemetryBackend backend = card.backend;
        GpuStats stats = card.stats;
        String vendor = normalizeVendor(gpu.getVendor());
        String name = resolveName(gpu.getName(), vendor);
        try {
            String deviceId = card.resolveDeviceId();
            String pciAddress = resolvePciAddress(deviceId, gpu.getDeviceId());
            boolean hasStats = stats != null && !stats.isClosed();
            if (!hasStats && deviceId == null) {
                devices.add(new RGpuSnapshot(
                        vendor, name, pciAddress, null, positiveOrNull(gpu.getVRam()),
                        null, null, null, null, null, null));
                return;
            }

            Double utilization = firstNonNull(
                    hasStats ? validPercentage(stats.getGpuUtilization()) : null,
                    deviceId != null ? validPercentage(backend.getGpuUtilization(deviceId)) : null);
            Long memoryTotalBytes = firstNonNull(
                    deviceId != null ? nonNegativeLong(backend.getVramTotal(deviceId)) : null,
                    positiveOrNull(gpu.getVRam()));
            Long memoryUsedBytes = firstNonNull(
                    hasStats ? nonNegativeLong(stats.getVramUsed()) : null,
                    deviceId != null ? nonNegativeLong(backend.getVramUsed(deviceId)) : null);
            if (memoryTotalBytes != null && memoryUsedBytes != null && memoryUsedBytes > memoryTotalBytes)
                memoryUsedBytes = null;
            Long coreClockMhz = firstNonNull(
                    hasStats ? nonNegativeLong(stats.getCoreClockMhz()) : null,
                    deviceId != null ? nonNegativeLong(backend.getCoreClockMhz(deviceId)) : null);

            devices.add(new RGpuSnapshot(
                    vendor,
                    name,
                    pciAddress,
                    utilization,
                    memoryTotalBytes,
                    memoryUsedBytes,
                    hasStats ? nonNegativeDouble(stats.getTemperature()) : null,
                    hasStats ? nonNegativeDouble(stats.getPowerDraw()) : null,
                    deviceId != null ? nonNegativeDouble(backend.getPowerLimit(deviceId)) : null,
                    coreClockMhz,
                    hasStats ? nonNegativeLong(stats.getMemoryClockMhz()) : null,
                    deviceId != null ? validPercentage(backend.getMemoryUtilization(deviceId)) : null,
                    deviceId != null ? validPercentage(backend.getEncoderUtilization(deviceId)) : null,
                    deviceId != null ? validPercentage(backend.getDecoderUtilization(deviceId)) : null,
                    deviceId != null ? nonNegativeLong(backend.getPcieTxBytesPerSecond(deviceId)) : null,
                    deviceId != null ? nonNegativeLong(backend.getPcieRxBytesPerSecond(deviceId)) : null));
        } catch (RuntimeException e) {
            String message = e.getMessage() == null || e.getMessage().isBlank()
                    ? e.getClass().getSimpleName()
                    : e.getMessage();
            errors.add(vendor + ": " + message);
        }
    }

    private static <T> T firstNonNull(T primary, T fallback) {
        return primary != null ? primary : fallback;
    }

    private static String normalizeVendor(String rawVendor) {
        if (rawVendor == null || rawVendor.isBlank())
            return "Unknown";
        String lower = rawVendor.trim().toLowerCase(Locale.ROOT);
        if (lower.contains("nvidia") || lower.contains("10de"))
            return "NVIDIA";
        if (lower.contains("amd") || lower.contains("1002") || lower.matches(".*\\bati\\b.*"))
            return "AMD";
        if (lower.contains("intel") || lower.contains("8086"))
            return "Intel";
        return rawVendor.trim();
    }

    private static String resolveName(String rawName, String vendor) {
        if (rawName != null && !rawName.isBlank())
            return rawName.trim();
        return vendor + " GPU";
    }

    private static String resolvePciAddress(String deviceId, String fallbackDeviceId) {
        if (deviceId != null && !deviceId.isBlank()) {
            String slot = LinuxDrmSysfs.readPciSlotName(deviceId);
            if (slot != null)
                return slot;
            String trimmed = deviceId.trim();
            if (!trimmed.matches("\\d+"))
                return trimmed;
        }
        return fallbackDeviceId != null ? fallbackDeviceId.trim() : "";
    }

    private static Double validPercentage(double value) {
        return Double.isFinite(value) && value >= 0 && value <= 100 ? value : null;
    }

    private static Double nonNegativeDouble(double value) {
        return Double.isFinite(value) && value >= 0 ? value : null;
    }

    private static Long nonNegativeLong(long value) {
        return value >= 0 ? value : null;
    }

    private static Long positiveOrNull(long value) {
        return value > 0 ? value : null;
    }
}
