package com.ricky.thyme.feature.gpu;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Stream;
import oshi.util.gpu.NvmlUtilJNA;

public class NvidiaGPUProvider implements IGpuTelemetryBackend {

    private static final String NVIDIA_VENDOR_HEX = "0x10de";
    private static final Path DEFAULT_PROC_ROOT = Path.of("/proc/driver/nvidia/gpus");
    private static final Path DEFAULT_PCI_ROOT = Path.of("/sys/bus/pci/devices");

    private final Path nvidiaProcRoot;
    private final Path pciDevicesRoot;
    private final Function<String, String> findByBus;
    private final Function<String, String> findByName;
    private final INvmlExtended extended;

    public NvidiaGPUProvider() {
        this(DEFAULT_PROC_ROOT, DEFAULT_PCI_ROOT, NvmlUtilJNA::findDevice,
                NvmlUtilJNA::findDeviceByName, NvmlExtended.defaultInstance());
    }

    private NvidiaGPUProvider(
            Path nvidiaProcRoot,
            Path pciDevicesRoot,
            Function<String, String> findByBus,
            Function<String, String> findByName,
            INvmlExtended extended) {
        this.nvidiaProcRoot = Objects.requireNonNull(nvidiaProcRoot, "nvidiaProcRoot");
        this.pciDevicesRoot = Objects.requireNonNull(pciDevicesRoot, "pciDevicesRoot");
        this.findByBus = Objects.requireNonNull(findByBus, "findByBus");
        this.findByName = Objects.requireNonNull(findByName, "findByName");
        this.extended = Objects.requireNonNull(extended, "extended");
    }

    static NvidiaGPUProvider testCreate(
            Path nvidiaProcRoot,
            Path pciDevicesRoot,
            Function<String, String> findByBus,
            Function<String, String> findByName) {
        return new NvidiaGPUProvider(nvidiaProcRoot, pciDevicesRoot, findByBus, findByName,
                INvmlExtended.UNSUPPORTED);
    }

    static NvidiaGPUProvider testCreate(
            Path nvidiaProcRoot,
            Path pciDevicesRoot,
            Function<String, String> findByBus,
            Function<String, String> findByName,
            INvmlExtended extended) {
        return new NvidiaGPUProvider(nvidiaProcRoot, pciDevicesRoot, findByBus, findByName, extended);
    }

    @Override
    public boolean isAvailable() {
        return NvmlUtilJNA.isAvailable();
    }

    @Override
    public String findDevice(String pciBusId) {
        if (pciBusId != null && !pciBusId.isBlank()) {
            return findByBusWithFallback(pciBusId.trim());
        }

        String fromProc = findFirstFromProc();
        if (fromProc != null) {
            return fromProc;
        }

        String drmCard = LinuxDrmSysfs.findDeviceByVendor(NVIDIA_VENDOR_HEX, null);
        if (drmCard != null) {
            String slot = LinuxDrmSysfs.readPciSlotName(drmCard);
            String fromDrm = findByBusWithFallback(slot);
            if (fromDrm != null) {
                return fromDrm;
            }
        }

        return findFirstFromPciDevices();
    }

    @Override
    public String findDeviceByName(String cardName) {
        if (cardName == null || cardName.isBlank()) {
            return null;
        }
        String trimmed = cardName.trim();
        String match = findByName.apply(trimmed);
        if (match != null) {
            return match;
        }
        String bracketed = extractBracketedName(trimmed);
        return bracketed != null ? findByName.apply(bracketed) : null;
    }

    @Override
    public double getGpuUtilization(String deviceId) {
        return NvmlUtilJNA.getGpuUtilization(deviceId);
    }

    @Override
    public long getVramTotal(String deviceId) {
        return NvmlUtilJNA.getVramTotal(deviceId);
    }

    @Override
    public long getVramUsed(String deviceId) {
        return NvmlUtilJNA.getVramUsed(deviceId);
    }

    @Override
    public double getTemperature(String deviceId) {
        return NvmlUtilJNA.getTemperature(deviceId);
    }

    @Override
    public double getPowerDraw(String deviceId) {
        return NvmlUtilJNA.getPowerDraw(deviceId);
    }

    @Override
    public long getCoreClockMhz(String deviceId) {
        return NvmlUtilJNA.getCoreClockMhz(deviceId);
    }

    @Override
    public long getMemoryClockMhz(String deviceId) {
        return NvmlUtilJNA.getMemoryClockMhz(deviceId);
    }

    @Override
    public double getPowerLimit(String deviceId) {
        return extended.getPowerLimit(deviceId);
    }

    @Override
    public double getMemoryUtilization(String deviceId) {
        return extended.getMemoryUtilization(deviceId);
    }

    @Override
    public double getEncoderUtilization(String deviceId) {
        return extended.getEncoderUtilization(deviceId);
    }

    @Override
    public double getDecoderUtilization(String deviceId) {
        return extended.getDecoderUtilization(deviceId);
    }

    @Override
    public long getPcieTxBytesPerSecond(String deviceId) {
        return extended.getPcieTxBytesPerSecond(deviceId);
    }

    @Override
    public long getPcieRxBytesPerSecond(String deviceId) {
        return extended.getPcieRxBytesPerSecond(deviceId);
    }

    private String findByBusWithFallback(String busId) {
        if (busId == null || busId.isBlank()) {
            return null;
        }
        String trimmed = busId.trim();
        String found = findByBus.apply(trimmed);
        if (found != null) {
            return found;
        }
        String shortBus = stripPciDomain(trimmed);
        return shortBus != null ? findByBus.apply(shortBus) : null;
    }

    private String findFirstFromProc() {
        if (!Files.isDirectory(nvidiaProcRoot)) {
            return null;
        }
        try (Stream<Path> entries = Files.list(nvidiaProcRoot)) {
            for (Path entry : entries.sorted(Comparator.comparing(Path::toString)).toList()) {
                if (!Files.isDirectory(entry)) {
                    continue;
                }
                String busLocation = readProcBusLocation(entry.resolve("information"));
                String candidate = busLocation != null
                        ? busLocation
                        : entry.getFileName().toString().trim().toLowerCase(Locale.ROOT);
                String found = findByBusWithFallback(candidate);
                if (found != null) {
                    return found;
                }
            }
        } catch (IOException ignored) {
            // Fall through to DRM / PCI discovery.
        }
        return null;
    }

    private String findFirstFromPciDevices() {
        if (!Files.isDirectory(pciDevicesRoot)) {
            return null;
        }
        try (Stream<Path> entries = Files.list(pciDevicesRoot)) {
            for (Path entry : entries.sorted(Comparator.comparing(Path::toString)).toList()) {
                String vendor = LinuxDrmSysfs.readTrimmed(entry.resolve("vendor"));
                String pciClass = LinuxDrmSysfs.readTrimmed(entry.resolve("class"));
                if (!NVIDIA_VENDOR_HEX.equalsIgnoreCase(vendor)
                        || !pciClass.toLowerCase(Locale.ROOT).startsWith("0x03")) {
                    continue;
                }
                String found = findByBusWithFallback(entry.getFileName().toString());
                if (found != null) {
                    return found;
                }
            }
        } catch (IOException ignored) {
            // Ignore unreadable sysfs entries.
        }
        return null;
    }

    private static String readProcBusLocation(Path infoFile) {
        String content = LinuxDrmSysfs.readAll(infoFile);
        if (content.isEmpty()) {
            return null;
        }
        for (String line : content.split("\n")) {
            int colon = line.indexOf(':');
            if (colon < 0) {
                continue;
            }
            String key = line.substring(0, colon).trim();
            String value = line.substring(colon + 1).trim();
            if ("Bus Location".equalsIgnoreCase(key) && !value.isEmpty()) {
                return value.toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    private static String stripPciDomain(String busId) {
        String lower = busId.toLowerCase(Locale.ROOT);
        int firstColon = lower.indexOf(':');
        if (firstColon < 4 || firstColon > 8) {
            return null;
        }
        String domain = lower.substring(0, firstColon);
        String rest = lower.substring(firstColon + 1);
        if (domain.matches("[0-9a-f]{4,8}") && rest.matches("[0-9a-f]{2}:[0-9a-f]{2}\\.[0-7]")) {
            return rest;
        }
        return null;
    }

    private static String extractBracketedName(String cardName) {
        int open = cardName.indexOf('[');
        int close = cardName.indexOf(']', open + 1);
        if (open >= 0 && close > open + 1) {
            String inside = cardName.substring(open + 1, close).trim();
            return inside.isEmpty() ? null : inside;
        }
        return null;
    }
}
