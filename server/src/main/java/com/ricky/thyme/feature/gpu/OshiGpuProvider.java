package com.ricky.thyme.feature.gpu;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import oshi.SystemInfo;
import oshi.hardware.GraphicsCard;

public final class OshiGpuProvider implements IGPUProvider {

    record TCard(GraphicsCard gpu, IGpuTelemetryBackend backend) {
        TCard {
            Objects.requireNonNull(gpu, "gpu");
            Objects.requireNonNull(backend, "backend");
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
        String vendor = safeLower(gpu.getVendor());

        return switch (vendor) {
            case String s when s.contains("nvidia") || s.contains("10de") ->
                new NvidiaGPUProvider();
            case String s when s.contains("amd") || s.contains("1002") || s.matches(".*\\bati\\b.*") ->
                new AMDGPUProvider();
            case String s when s.contains("intel") || s.contains("8086") ->
                new IntelGPUProvider();
            default ->
                IGpuTelemetryBackend.UNSUPPORTED;
        };
    }

    @Override
    public RGpuReading read() {
        List<RGpuSnapshot> devices = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (TCard card : cards) {
            readCard(card.gpu(), card.backend(), devices, errors);
        }
        return new RGpuReading(devices, errors);
    }

    private static void readCard(
            GraphicsCard gpu,
            IGpuTelemetryBackend backend,
            List<RGpuSnapshot> devices,
            List<String> errors) {
        String vendor = normalizeVendor(gpu.getVendor());
        String name = resolveName(gpu.getName(), vendor);
        try {
            String deviceId = null;
            if (backend.isAvailable()) {
                deviceId = backend.findDeviceByName(gpu.getName());
                if (deviceId == null) {
                    deviceId = backend.findDevice(null);
                }
            }
            String pciAddress = resolvePciAddress(deviceId, gpu.getDeviceId());
            if (deviceId == null) {
                devices.add(new RGpuSnapshot(
                        vendor,
                        name,
                        pciAddress,
                        null,
                        positiveOrNull(gpu.getVRam()),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null));
                return;
            }

            Long memoryTotalBytes = nonNegativeLong(backend.getVramTotal(deviceId));
            if (memoryTotalBytes == null) {
                memoryTotalBytes = positiveOrNull(gpu.getVRam());
            }
            Long memoryUsedBytes = nonNegativeLong(backend.getVramUsed(deviceId));
            if (memoryTotalBytes != null && memoryUsedBytes != null && memoryUsedBytes > memoryTotalBytes) {
                memoryUsedBytes = null;
            }
            devices.add(new RGpuSnapshot(
                    vendor,
                    name,
                    pciAddress,
                    validPercentage(backend.getGpuUtilization(deviceId)),
                    memoryTotalBytes,
                    memoryUsedBytes,
                    nonNegativeDouble(backend.getTemperature(deviceId)),
                    nonNegativeDouble(backend.getPowerDraw(deviceId)),
                    nonNegativeDouble(backend.getPowerLimit(deviceId)),
                    nonNegativeLong(backend.getCoreClockMhz(deviceId)),
                    nonNegativeLong(backend.getMemoryClockMhz(deviceId)),
                    validPercentage(backend.getMemoryUtilization(deviceId)),
                    validPercentage(backend.getEncoderUtilization(deviceId)),
                    validPercentage(backend.getDecoderUtilization(deviceId)),
                    nonNegativeLong(backend.getPcieTxBytesPerSecond(deviceId)),
                    nonNegativeLong(backend.getPcieRxBytesPerSecond(deviceId))));
        } catch (RuntimeException e) {
            String message = e.getMessage() == null || e.getMessage().isBlank()
                    ? e.getClass().getSimpleName()
                    : e.getMessage();
            errors.add(vendor + ": " + message);
        }
    }

    private static String normalizeVendor(String rawVendor) {
        if (rawVendor == null || rawVendor.isBlank()) {
            return "Unknown";
        }
        String lower = rawVendor.trim().toLowerCase(Locale.ROOT);
        if (lower.contains("nvidia") || lower.contains("10de")) {
            return "NVIDIA";
        }
        if (lower.contains("amd") || lower.contains("1002") || lower.matches(".*\\bati\\b.*")) {
            return "AMD";
        }
        if (lower.contains("intel") || lower.contains("8086")) {
            return "Intel";
        }
        return rawVendor.trim();
    }

    private static String resolveName(String rawName, String vendor) {
        if (rawName != null && !rawName.isBlank()) {
            return rawName.trim();
        }
        return vendor + " GPU";
    }

    private static String resolvePciAddress(String deviceId, String fallbackDeviceId) {
        if (deviceId != null && !deviceId.isBlank()) {
            String slot = LinuxDrmSysfs.readPciSlotName(deviceId);
            return slot != null ? slot : deviceId.trim();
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

    private static String safeLower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }
}
