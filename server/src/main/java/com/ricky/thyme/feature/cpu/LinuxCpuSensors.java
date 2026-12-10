package com.ricky.thyme.feature.cpu;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import oshi.hardware.CentralProcessor;

/**
 * Reads optional Linux CPU package power (RAPL / hwmon) and per-core temperatures (hwmon).
 * Missing or unreadable sysfs entries always produce {@code null} rather than {@code 0}.
 */
final class LinuxCpuSensors {

    private static final Path DEFAULT_SYS_ROOT = Path.of("/sys");
    private static final Set<String> POWER_HWMON_DRIVERS =
            Set.of("amd_energy", "zenpower", "k10temp", "coretemp");
    private static final Set<String> CORE_TEMP_DRIVERS =
            Set.of("coretemp", "zenpower");
    private static final Pattern CORE_LABEL_PATTERN = Pattern.compile("^Core\\s+(\\d+)$");
    private static final Pattern TEMP_LABEL_FILE = Pattern.compile("^temp(\\d+)_label$");

    private final Path sysRoot;
    private final LongSupplier nanoTime;
    private Long lastEnergyUj;
    private long lastEnergyNanos;

    LinuxCpuSensors() {
        this(DEFAULT_SYS_ROOT, System::nanoTime);
    }

    LinuxCpuSensors(Path sysRoot, LongSupplier nanoTime) {
        this.sysRoot = sysRoot;
        this.nanoTime = nanoTime;
    }

    synchronized Double readPackagePowerWatts() {
        Double rapl = readRaplPowerWatts();
        if (rapl != null) {
            return rapl;
        }
        return readHwmonPowerWatts();
    }

    Map<Integer, Double> readCoreTemperatures(List<CentralProcessor.LogicalProcessor> logicalProcessors) {
        Path hwmonRoot = sysRoot.resolve("class/hwmon");
        if (!Files.isDirectory(hwmonRoot)) {
            return Map.of();
        }
        Map<Integer, Double> byPhysicalCore = new HashMap<>();
        try (Stream<Path> dirs = Files.list(hwmonRoot)) {
            for (Path dir : dirs.toList()) {
                String name = readTrimmed(dir.resolve("name")).toLowerCase(Locale.ROOT);
                if (!CORE_TEMP_DRIVERS.contains(name)) {
                    continue;
                }
                collectCoreTemps(dir, byPhysicalCore);
            }
        } catch (IOException ignored) {
            // Unreadable hwmon root simply yields no per-core temperatures.
            return Map.of();
        }
        if (byPhysicalCore.isEmpty()) {
            return Map.of();
        }
        Map<Integer, Double> result = new HashMap<>();
        if (logicalProcessors != null && !logicalProcessors.isEmpty()) {
            for (CentralProcessor.LogicalProcessor lp : logicalProcessors) {
                Double temp = byPhysicalCore.get(lp.getPhysicalProcessorNumber());
                if (temp == null) {
                    temp = byPhysicalCore.get(lp.getProcessorNumber());
                }
                if (temp != null) {
                    result.put(lp.getProcessorNumber(), temp);
                }
            }
        } else {
            result.putAll(byPhysicalCore);
        }
        return Map.copyOf(result);
    }

    private Double readRaplPowerWatts() {
        Path raplDir = sysRoot.resolve("class/powercap/intel-rapl:0");
        Long energyUj = readLong(raplDir.resolve("energy_uj"));
        if (energyUj == null || energyUj < 0) {
            return null;
        }
        long now = nanoTime.getAsLong();
        if (lastEnergyUj == null) {
            lastEnergyUj = energyUj;
            lastEnergyNanos = now;
            return null;
        }
        long deltaNanos = now - lastEnergyNanos;
        long deltaUj = energyUj - lastEnergyUj;
        if (deltaUj < 0) {
            Long maxRange = readLong(raplDir.resolve("max_energy_range_uj"));
            if (maxRange != null && maxRange > 0) {
                deltaUj += maxRange;
            } else {
                lastEnergyUj = energyUj;
                lastEnergyNanos = now;
                return null;
            }
        }
        lastEnergyUj = energyUj;
        lastEnergyNanos = now;
        if (deltaNanos <= 0 || deltaUj < 0) {
            return null;
        }
        double watts = (deltaUj / 1_000_000.0) / (deltaNanos / 1_000_000_000.0);
        return Double.isFinite(watts) && watts >= 0 ? watts : null;
    }

    private Double readHwmonPowerWatts() {
        Path hwmonRoot = sysRoot.resolve("class/hwmon");
        if (!Files.isDirectory(hwmonRoot)) {
            return null;
        }
        try (Stream<Path> dirs = Files.list(hwmonRoot)) {
            for (Path dir : dirs.toList()) {
                String name = readTrimmed(dir.resolve("name")).toLowerCase(Locale.ROOT);
                if (!POWER_HWMON_DRIVERS.contains(name)) {
                    continue;
                }
                Long microwatts = readLong(dir.resolve("power1_average"));
                if (microwatts == null || microwatts < 0) {
                    microwatts = readLong(dir.resolve("power1_input"));
                }
                if (microwatts != null && microwatts >= 0) {
                    return microwatts / 1_000_000.0;
                }
            }
        } catch (IOException ignored) {
            // Fall through to null when hwmon is unavailable.
        }
        return null;
    }

    private static void collectCoreTemps(Path hwmonDir, Map<Integer, Double> target) {
        try (Stream<Path> files = Files.list(hwmonDir)) {
            for (Path file : files.toList()) {
                Matcher fileMatcher = TEMP_LABEL_FILE.matcher(file.getFileName().toString());
                if (!fileMatcher.matches()) {
                    continue;
                }
                String label = readTrimmed(file);
                Matcher labelMatcher = CORE_LABEL_PATTERN.matcher(label);
                if (!labelMatcher.matches()) {
                    continue;
                }
                int coreId = Integer.parseInt(labelMatcher.group(1));
                Long millidegrees = readLong(hwmonDir.resolve("temp" + fileMatcher.group(1) + "_input"));
                if (millidegrees != null && millidegrees > 0) {
                    target.putIfAbsent(coreId, millidegrees / 1000.0);
                }
            }
        } catch (IOException | NumberFormatException ignored) {
            // Skip unreadable or malformed sensor files.
        }
    }

    private static Long readLong(Path path) {
        String text = readTrimmed(path);
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException ignored) {
            // Non-numeric sysfs entry is treated as unavailable.
            return null;
        }
    }

    private static String readTrimmed(Path path) {
        if (path == null || !Files.isReadable(path)) {
            return "";
        }
        try {
            return Files.readString(path).trim();
        } catch (IOException ignored) {
            // Permission denied (e.g. root-only RAPL) is expected and yields empty.
            return "";
        }
    }
}
