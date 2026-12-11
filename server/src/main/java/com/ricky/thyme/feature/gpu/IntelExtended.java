package com.ricky.thyme.feature.gpu;

import java.nio.file.Path;

/**
 * Extended Intel GPU telemetry via Linux DRM sysfs.
 *
 * <p>This class supplements discrete Intel VRAM ({@code lmem_total_bytes} /
 * {@code lmem_avail_bytes}) and classic {@code i915} / {@code xe} sysfs fallbacks
 * for core clock and utilization.</p>
 */
public class IntelExtended implements IGpuTelemetryBackend {

    private static final String INTEL_VENDOR_HEX = "0x8086";

    @Override
    public boolean isAvailable() {
        return LinuxDrmSysfs.hasVendorCard(INTEL_VENDOR_HEX);
    }

    @Override
    public String findDevice(String cardName) {
        return LinuxDrmSysfs.findDeviceByVendor(INTEL_VENDOR_HEX);
    }

    @Override
    public double getGpuUtilization(String deviceId) {
        if (deviceId == null)
            return -1.0;
        long actMhz = getCoreClockMhz(deviceId);
        long maxMhz = getMaxClockMhz(deviceId);
        if (actMhz < 0 || maxMhz <= 0)
            return -1.0;
        if (actMhz == 0)
            return 0.0;
        return Math.min(100.0, actMhz * 100.0 / maxMhz);
    }

    @Override
    public long getVramTotal(String deviceId) {
        return LinuxDrmSysfs.readLong(Path.of(deviceId, "device", "lmem_total_bytes"));
    }

    @Override
    public long getVramUsed(String deviceId) {
        long total = getVramTotal(deviceId);
        long avail = LinuxDrmSysfs.readLong(Path.of(deviceId, "device", "lmem_avail_bytes"));
        if (total >= 0 && avail >= 0)
            return total - avail;
        return -1L;
    }

    @Override
    public long getCoreClockMhz(String deviceId) {
        if (deviceId == null)
            return -1L;
        long mhz = LinuxDrmSysfs.readLong(Path.of(deviceId, "gt_act_freq_mhz"));
        if (mhz >= 0)
            return mhz;
        mhz = LinuxDrmSysfs.readLong(Path.of(deviceId, "gt", "gt0", "rps_act_freq_mhz"));
        if (mhz >= 0)
            return mhz;
        return LinuxDrmSysfs.readLong(Path.of(deviceId, "device", "tile0", "gt0", "freq0", "act_freq"));
    }

    private long getMaxClockMhz(String deviceId) {
        long mhz = LinuxDrmSysfs.readLong(Path.of(deviceId, "gt_max_freq_mhz"));
        if (mhz > 0)
            return mhz;
        mhz = LinuxDrmSysfs.readLong(Path.of(deviceId, "gt_RP0_freq_mhz"));
        if (mhz > 0)
            return mhz;
        mhz = LinuxDrmSysfs.readLong(Path.of(deviceId, "gt", "gt0", "rps_max_freq_mhz"));
        if (mhz > 0)
            return mhz;
        mhz = LinuxDrmSysfs.readLong(Path.of(deviceId, "gt", "gt0", "rps_RP0_freq_mhz"));
        if (mhz > 0)
            return mhz;
        mhz = LinuxDrmSysfs.readLong(Path.of(deviceId, "device", "tile0", "gt0", "freq0", "max_freq"));
        if (mhz > 0)
            return mhz;
        return LinuxDrmSysfs.readLong(Path.of(deviceId, "device", "tile0", "gt0", "freq0", "rp0_freq"));
    }
}
