package com.ricky.thyme.feature.cpu;

import java.util.List;

public record RCpuSnapshot(
        String model,
        String architecture,
        int logicalProcessors,
        Double totalUsagePercent,
        Double temperatureCelsius,
        List<Core> cores,
        Double packagePowerWatts,
        LoadAverage loadAverage) {

    public RCpuSnapshot(
            String model,
            String architecture,
            int logicalProcessors,
            Double totalUsagePercent,
            Double temperatureCelsius,
            List<Core> cores) {
        this(model, architecture, logicalProcessors, totalUsagePercent, temperatureCelsius, cores, null, null);
    }

    public RCpuSnapshot {
        if (model == null || architecture == null || logicalProcessors < 1)
            throw new IllegalArgumentException("invalid CPU identity");
        validatePercent(totalUsagePercent);
        validateNonNegative(temperatureCelsius, "CPU temperature");
        validateNonNegative(packagePowerWatts, "CPU package power");
        cores = List.copyOf(cores);
        if (cores.size() != logicalProcessors)
            throw new IllegalArgumentException("core count does not match the number of logical processors");
    }

    /** Highest reported current frequency across logical cores, or {@code null} if unavailable. */
    public Long highestFrequencyHz() {
        Long highest = null;
        for (Core core : cores) {
            Long freq = core.frequencyHz();
            if (freq != null && (highest == null || freq > highest)) {
                highest = freq;
            }
        }
        return highest;
    }

    private static void validatePercent(Double value) {
        if (value != null && (!Double.isFinite(value) || value < 0 || value > 100))
            throw new IllegalArgumentException("CPU usage is out of range");
    }

    private static void validateNonNegative(Double value, String field) {
        if (value != null && (!Double.isFinite(value) || value < 0))
            throw new IllegalArgumentException(field + " must be finite and non-negative");
    }

    public record Core(int index, Double usagePercent, Long frequencyHz, Double temperatureCelsius) {
        public Core(int index, Double usagePercent, Long frequencyHz) {
            this(index, usagePercent, frequencyHz, null);
        }

        public Core {
            if (index < 0)
                throw new IllegalArgumentException("invalid core index");
            validatePercent(usagePercent);
            if (frequencyHz != null && frequencyHz < 0)
                throw new IllegalArgumentException("invalid CPU frequency");
            validateNonNegative(temperatureCelsius, "CPU core temperature");
        }
    }

    public record LoadAverage(Double oneMinute, Double fiveMinutes, Double fifteenMinutes) {
        public LoadAverage {
            validateNonNegative(oneMinute, "1m load average");
            validateNonNegative(fiveMinutes, "5m load average");
            validateNonNegative(fifteenMinutes, "15m load average");
        }
    }
}
