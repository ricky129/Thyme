package com.ricky.thyme.feature.gpu;

public record RGpuSnapshot(
        String vendor,
        String name,
        String pciAddress,
        Double utilizationPercent,
        Long memoryTotalBytes,
        Long memoryUsedBytes,
        Double temperatureCelsius,
        Double powerWatts,
        Double powerLimitWatts,
        Long graphicsClockMhz,
        Long memoryClockMhz,
        Double memoryUtilizationPercent,
        Double encoderUtilizationPercent,
        Double decoderUtilizationPercent,
        Long pcieTxBytesPerSecond,
        Long pcieRxBytesPerSecond) {

    public RGpuSnapshot(
            String vendor,
            String name,
            String pciAddress,
            Double utilizationPercent,
            Long memoryTotalBytes,
            Long memoryUsedBytes,
            Double temperatureCelsius,
            Double powerWatts,
            Double powerLimitWatts,
            Long graphicsClockMhz,
            Long memoryClockMhz) {
        this(vendor, name, pciAddress, utilizationPercent, memoryTotalBytes, memoryUsedBytes,
                temperatureCelsius, powerWatts, powerLimitWatts, graphicsClockMhz, memoryClockMhz,
                null, null, null, null, null);
    }

    public RGpuSnapshot {
        if (vendor == null || vendor.isBlank() || name == null || pciAddress == null)
            throw new IllegalArgumentException("invalid GPU identity");
        validatePercent(utilizationPercent, "GPU usage");
        validatePercent(memoryUtilizationPercent, "GPU memory utilization");
        validatePercent(encoderUtilizationPercent, "GPU encoder utilization");
        validatePercent(decoderUtilizationPercent, "GPU decoder utilization");
        if (memoryTotalBytes != null && memoryTotalBytes < 0
                || memoryUsedBytes != null && memoryUsedBytes < 0
                || memoryTotalBytes != null && memoryUsedBytes != null && memoryUsedBytes > memoryTotalBytes)
            throw new IllegalArgumentException("invalid GPU memory");
        validateNonNegative(temperatureCelsius, "GPU temperature");
        validateNonNegative(powerWatts, "GPU power");
        validateNonNegative(powerLimitWatts, "GPU power limit");
        if (graphicsClockMhz != null && graphicsClockMhz < 0
                || memoryClockMhz != null && memoryClockMhz < 0)
            throw new IllegalArgumentException("invalid GPU frequency");
        if (pcieTxBytesPerSecond != null && pcieTxBytesPerSecond < 0
                || pcieRxBytesPerSecond != null && pcieRxBytesPerSecond < 0)
            throw new IllegalArgumentException("invalid GPU PCIe throughput");
    }

    private static void validatePercent(Double value, String field) {
        if (value != null && (!Double.isFinite(value) || value < 0 || value > 100))
            throw new IllegalArgumentException(field + " is out of range");
    }

    private static void validateNonNegative(Double value, String field) {
        if (value != null && (!Double.isFinite(value) || value < 0))
            throw new IllegalArgumentException("invalid " + field);
    }
}
