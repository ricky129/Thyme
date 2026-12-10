package com.ricky.thyme.feature.gpu;

import java.nio.file.Path;

public class AMDGPUProvider implements IGpuTelemetryBackend {

    private static final String AMD_VENDOR_HEX = "0x1002";

    @Override
    public boolean isAvailable() {
        return LinuxDrmSysfs.hasVendorCard(AMD_VENDOR_HEX);
    }

    @Override
    public String findDevice(String pciBusId) {
        return LinuxDrmSysfs.findDeviceByVendor(AMD_VENDOR_HEX, pciBusId);
    }

    @Override
    public double getGpuUtilization(String deviceId) {
        long busy = LinuxDrmSysfs.readLong(Path.of(deviceId, "device", "gpu_busy_percent"));
        return busy >= 0 ? (double) busy : -1.0;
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
    public long getVramUsed(String deviceId) {
        return LinuxDrmSysfs.readLong(Path.of(deviceId, "device", "mem_info_vram_used"));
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
    public double getPowerLimit(String deviceId) {
        Path hwmon = LinuxDrmSysfs.findHwmonDir(deviceId);
        if (hwmon == null) {
            return -1.0;
        }
        long microwatts = LinuxDrmSysfs.readLong(hwmon.resolve("power1_cap"));
        return microwatts > 0 ? microwatts / 1_000_000.0 : -1.0;
    }

    @Override
    public long getCoreClockMhz(String deviceId) {
        Path hwmon = LinuxDrmSysfs.findHwmonDir(deviceId);
        if (hwmon != null) {
            long hz = LinuxDrmSysfs.readLong(hwmon.resolve("freq1_input"));
            if (hz > 0) {
                return hz / 1_000_000L;
            }
        }
        return LinuxDrmSysfs.readActiveDpmClockMhz(Path.of(deviceId, "device", "pp_dpm_sclk"));
    }

    @Override
    public long getMemoryClockMhz(String deviceId) {
        Path hwmon = LinuxDrmSysfs.findHwmonDir(deviceId);
        if (hwmon != null) {
            long hz = LinuxDrmSysfs.readLong(hwmon.resolve("freq2_input"));
            if (hz > 0) {
                return hz / 1_000_000L;
            }
        }
        return LinuxDrmSysfs.readActiveDpmClockMhz(Path.of(deviceId, "device", "pp_dpm_mclk"));
    }
}
