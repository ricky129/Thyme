package com.ricky.thyme.feature.gpu;

import java.nio.file.Path;

public class IntelGPUProvider implements IGpuTelemetryBackend {

    private static final String INTEL_VENDOR_HEX = "0x8086";

    @Override
    public boolean isAvailable() {
        return LinuxDrmSysfs.hasVendorCard(INTEL_VENDOR_HEX);
    }

    @Override
    public String findDevice(String pciBusId) {
        return LinuxDrmSysfs.findDeviceByVendor(INTEL_VENDOR_HEX, pciBusId);
    }

    @Override
    public double getGpuUtilization(String deviceId) {
        if (deviceId == null) {
            return -1.0;
        }
        long actMhz = getCoreClockMhz(deviceId);
        long maxMhz = getMaxClockMhz(deviceId);
        if (actMhz < 0 || maxMhz <= 0) {
            return -1.0;
        }
        if (actMhz == 0) {
            return 0.0;
        }
        return Math.min(100.0, actMhz * 100.0 / maxMhz);
    }

    @Override
    public long getVramTotal(String deviceId) {
        // Disponibile sulle GPU Intel discrete come Arc tramite sysfs, altrimenti -1
        return LinuxDrmSysfs.readLong(Path.of(deviceId, "device", "lmem_total_bytes"));
    }

    @Override
    public long getVramUsed(String deviceId) {
        long total = getVramTotal(deviceId);
        long avail = LinuxDrmSysfs.readLong(Path.of(deviceId, "device", "lmem_avail_bytes"));
        if (total >= 0 && avail >= 0) {
            return total - avail;
        }
        return -1L;
    }

    @Override
    public double getTemperature(String deviceId) {
        Path hwmon = LinuxDrmSysfs.findHwmonDir(deviceId);
        if (hwmon == null) {
            return -1.0;
        }
        long millidegrees = LinuxDrmSysfs.readLong(hwmon.resolve("temp1_input"));
        return millidegrees >= 0 ? millidegrees / 1000.0 : -1.0;
    }

    @Override
    public double getPowerDraw(String deviceId) {
        Path hwmon = LinuxDrmSysfs.findHwmonDir(deviceId);
        if (hwmon == null) {
            return -1.0;
        }
        long microwatts = LinuxDrmSysfs.readLong(hwmon.resolve("power1_average"));
        if (microwatts < 0) {
            microwatts = LinuxDrmSysfs.readLong(hwmon.resolve("power1_input"));
        }
        return microwatts >= 0 ? microwatts / 1_000_000.0 : -1.0;
    }

    @Override
    public long getCoreClockMhz(String deviceId) {
        if (deviceId == null) {
            return -1L;
        }
        // Percorso driver i915
        long mhz = LinuxDrmSysfs.readLong(Path.of(deviceId, "gt_act_freq_mhz"));
        if (mhz >= 0) {
            return mhz;
        }
        // Percorso driver i915 multi-tile
        mhz = LinuxDrmSysfs.readLong(Path.of(deviceId, "gt", "gt0", "rps_act_freq_mhz"));
        if (mhz >= 0) {
            return mhz;
        }
        // Percorso driver xe
        return LinuxDrmSysfs.readLong(Path.of(deviceId, "device", "tile0", "gt0", "freq0", "act_freq"));
    }

    private long getMaxClockMhz(String deviceId) {
        long mhz = LinuxDrmSysfs.readLong(Path.of(deviceId, "gt_max_freq_mhz"));
        if (mhz > 0) {
            return mhz;
        }
        mhz = LinuxDrmSysfs.readLong(Path.of(deviceId, "gt_RP0_freq_mhz"));
        if (mhz > 0) {
            return mhz;
        }
        mhz = LinuxDrmSysfs.readLong(Path.of(deviceId, "gt", "gt0", "rps_max_freq_mhz"));
        if (mhz > 0) {
            return mhz;
        }
        mhz = LinuxDrmSysfs.readLong(Path.of(deviceId, "gt", "gt0", "rps_RP0_freq_mhz"));
        if (mhz > 0) {
            return mhz;
        }
        mhz = LinuxDrmSysfs.readLong(Path.of(deviceId, "device", "tile0", "gt0", "freq0", "max_freq"));
        if (mhz > 0) {
            return mhz;
        }
        return LinuxDrmSysfs.readLong(Path.of(deviceId, "device", "tile0", "gt0", "freq0", "rp0_freq"));
    }

    @Override
    public long getMemoryClockMhz(String deviceId) {
        // Non esposto in sysfs dai driver Intel standard
        return -1L;
    }
}
