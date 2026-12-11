package com.ricky.thyme.feature.gpu;

import java.nio.file.Path;

/**
 * Extended AMD GPU telemetry via Linux DRM/hwmon sysfs.
 * 
 * <p>This class supplements the AMD sysfs metrics OSHI's {@code GpuStats}
 * does not expose: VRAM total, memory controller utilization, and
 * power cap.</p>
 */
public class AmdExtended implements IGpuTelemetryBackend {

    private static final String AMD_VENDOR_HEX = "0x1002";

    @Override
    public boolean isAvailable() {
        return LinuxDrmSysfs.hasVendorCard(AMD_VENDOR_HEX);
    }

    @Override
    public String findDevice(String cardName) {
        return LinuxDrmSysfs.findDeviceByVendor(AMD_VENDOR_HEX);
    }

    @Override
    public double getMemoryUtilization(String deviceId) {
        long busy = LinuxDrmSysfs.readLong(Path.of(deviceId, "device", "mem_busy_percent"));
        return busy >= 0 && busy <= 100 ? (double) busy : -1.0;
    }

    @Override
    public long getVramTotal(String deviceId) {
        return LinuxDrmSysfs.readLong(Path.of(deviceId, "device", "mem_info_vram_total"));
    }

    @Override
    public double getPowerLimit(String deviceId) {
        Path hwmon = LinuxDrmSysfs.findHwmonDir(deviceId);
        if (hwmon == null)
            return -1.0;
        long microwatts = LinuxDrmSysfs.readLong(hwmon.resolve("power1_cap"));
        return microwatts > 0 ? microwatts / 1_000_000.0 : -1.0;
    }
}
