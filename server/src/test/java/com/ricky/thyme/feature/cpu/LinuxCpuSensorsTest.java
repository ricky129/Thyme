package com.ricky.thyme.feature.cpu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import oshi.hardware.CentralProcessor;

class LinuxCpuSensorsTest {

    @TempDir
    Path sysRoot;

    @Test
    void computesPackagePowerFromRaplDeltaAndHandlesCounterWrap() throws IOException {
        Path rapl = Files.createDirectories(sysRoot.resolve("class/powercap/intel-rapl:0"));
        Files.writeString(rapl.resolve("max_energy_range_uj"), "100000000\n");
        Files.writeString(rapl.resolve("energy_uj"), "10000000\n");

        AtomicLong nowNanos = new AtomicLong(1_000_000_000L);
        LinuxCpuSensors sensors = new LinuxCpuSensors(sysRoot, nowNanos::get);

        // First read seeds the baseline and returns null rather than 0.
        assertNull(sensors.readPackagePowerWatts());

        // +7.13 J over 1 second -> 7.13 W
        nowNanos.addAndGet(1_000_000_000L);
        Files.writeString(rapl.resolve("energy_uj"), "17130000\n");
        assertEquals(7.13, sensors.readPackagePowerWatts(), 0.01);

        // Counter wrap past max_energy_range_uj (100_000_000): 95_000_000 -> 5_000_000 over 2s = 10 J / 2s = 5.0 W
        Files.writeString(rapl.resolve("energy_uj"), "95000000\n");
        nowNanos.addAndGet(1_000_000_000L);
        sensors.readPackagePowerWatts();

        Files.writeString(rapl.resolve("energy_uj"), "5000000\n");
        nowNanos.addAndGet(2_000_000_000L);
        assertEquals(5.0, sensors.readPackagePowerWatts(), 0.01);
    }

    @Test
    void fallsBackToHwmonPowerWhenRaplIsMissing() throws IOException {
        Path hwmon = Files.createDirectories(sysRoot.resolve("class/hwmon/hwmon2"));
        Files.writeString(hwmon.resolve("name"), "amd_energy\n");
        Files.writeString(hwmon.resolve("power1_average"), "14500000\n");

        LinuxCpuSensors sensors = new LinuxCpuSensors(sysRoot, System::nanoTime);
        assertEquals(14.5, sensors.readPackagePowerWatts(), 0.001);
    }

    @Test
    void returnsNullPowerWhenNoSensorFilesExist() {
        LinuxCpuSensors sensors = new LinuxCpuSensors(sysRoot, System::nanoTime);
        assertNull(sensors.readPackagePowerWatts());
    }

    @Test
    void mapsCoretempHwmonReadingsToLogicalProcessors() throws IOException {
        Path hwmon = Files.createDirectories(sysRoot.resolve("class/hwmon/hwmon1"));
        Files.writeString(hwmon.resolve("name"), "coretemp\n");
        Files.writeString(hwmon.resolve("temp1_label"), "Package id 0\n");
        Files.writeString(hwmon.resolve("temp1_input"), "26000\n");
        Files.writeString(hwmon.resolve("temp2_label"), "Core 0\n");
        Files.writeString(hwmon.resolve("temp2_input"), "25000\n");
        Files.writeString(hwmon.resolve("temp3_label"), "Core 1\n");
        Files.writeString(hwmon.resolve("temp3_input"), "27500\n");

        List<CentralProcessor.LogicalProcessor> logicals = List.of(
                new CentralProcessor.LogicalProcessor(0, 0, 0),
                new CentralProcessor.LogicalProcessor(1, 0, 0),
                new CentralProcessor.LogicalProcessor(2, 1, 0),
                new CentralProcessor.LogicalProcessor(3, 1, 0));

        LinuxCpuSensors sensors = new LinuxCpuSensors(sysRoot, System::nanoTime);
        Map<Integer, Double> temps = sensors.readCoreTemperatures(logicals);

        assertEquals(25.0, temps.get(0));
        assertEquals(25.0, temps.get(1));
        assertEquals(27.5, temps.get(2));
        assertEquals(27.5, temps.get(3));
        assertTrue(temps.size() == 4);
    }
}
