package com.ricky.thyme.feature.cpu;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import oshi.SystemInfo;
import oshi.hardware.CentralProcessor;
import oshi.hardware.Sensors;

public final class OshiCpuProvider {
    private final SystemInfo systemInfo = new SystemInfo();
    private final CentralProcessor processor = systemInfo.getHardware().getProcessor();
    private final Sensors sensors = systemInfo.getHardware().getSensors();
    private final LinuxCpuSensors linuxSensors = new LinuxCpuSensors();
    private long[] previousSystemTicks;
    private long[][] previousCoreTicks;

    public synchronized RCpuSnapshot read() {
        long[] systemTicks = processor.getSystemCpuLoadTicks();
        long[][] coreTicks = processor.getProcessorCpuLoadTicks();
        boolean sampleReady = previousSystemTicks != null && previousCoreTicks != null;

        Double totalUsage = sampleReady
                ? percent(processor.getSystemCpuLoadBetweenTicks(previousSystemTicks))
                : null;
        double[] coreLoads = sampleReady
                ? processor.getProcessorCpuLoadBetweenTicks(previousCoreTicks)
                : new double[processor.getLogicalProcessorCount()];
        long[] frequencies = processor.getCurrentFreq();
        Map<Integer, Double> coreTemps = linuxSensors.readCoreTemperatures(processor.getLogicalProcessors());
        List<RCpuSnapshot.Core> cores = new ArrayList<>(processor.getLogicalProcessorCount());
        for (int i = 0; i < processor.getLogicalProcessorCount(); i++) {
            Double usage = sampleReady && i < coreLoads.length ? percent(coreLoads[i]) : null;
            Long frequency = i < frequencies.length && frequencies[i] > 0 ? frequencies[i] : null;
            cores.add(new RCpuSnapshot.Core(i, usage, frequency, coreTemps.get(i)));
        }

        previousSystemTicks = systemTicks;
        previousCoreTicks = coreTicks;

        double cpuTemperature = sensors.getCpuTemperature();
        Double packagePower = linuxSensors.readPackagePowerWatts();
        RCpuSnapshot.LoadAverage loadAverage = readLoadAverage();
        return new RCpuSnapshot(
                processor.getProcessorIdentifier().getName(),
                System.getProperty("os.arch", "unknown"),
                processor.getLogicalProcessorCount(),
                totalUsage,
                Double.isFinite(cpuTemperature) && cpuTemperature > 0 ? cpuTemperature : null,
                cores,
                packagePower,
                loadAverage);
    }

    private RCpuSnapshot.LoadAverage readLoadAverage() {
        double[] raw = processor.getSystemLoadAverage(3);
        if (raw == null || raw.length < 3) {
            return null;
        }
        Double one = nonNegative(raw[0]);
        Double five = nonNegative(raw[1]);
        Double fifteen = nonNegative(raw[2]);
        if (one == null && five == null && fifteen == null) {
            return null;
        }
        return new RCpuSnapshot.LoadAverage(one, five, fifteen);
    }

    private static Double nonNegative(double value) {
        return Double.isFinite(value) && value >= 0 ? value : null;
    }

    private static Double percent(double fraction) {
        return Double.isFinite(fraction) && fraction >= 0 ? Math.min(100, fraction * 100) : null;
    }
}
