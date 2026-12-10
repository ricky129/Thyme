package com.ricky.thyme.feature.gpu;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

final class LinuxDrmSysfs {

    private static final Path DRM_ROOT = Path.of("/sys/class/drm");
    private static final Pattern CARD_PATTERN = Pattern.compile("^card\\d+$");
    private static final Pattern MHZ_PATTERN = Pattern.compile("(\\d+)\\s*mhz", Pattern.CASE_INSENSITIVE);

    private LinuxDrmSysfs() {
    }

    static boolean isLinux() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
    }

    static boolean hasVendorCard(String vendorHex) {
        return findDeviceByVendor(vendorHex, null) != null;
    }

    static String findDeviceByVendor(String vendorHex, String pciBusId) {
        if (!isLinux() || !Files.isDirectory(DRM_ROOT)) {
            return null;
        }

        String targetVendor = vendorHex.toLowerCase(Locale.ROOT);
        String targetBus = normalizePciBusId(pciBusId);

        try (Stream<Path> entries = Files.list(DRM_ROOT)) {
            return entries
                    .filter(path -> CARD_PATTERN.matcher(path.getFileName().toString()).matches())
                    .filter(path -> targetVendor.equals(readTrimmed(path.resolve("device/vendor")).toLowerCase(Locale.ROOT)))
                    .filter(path -> targetBus == null || matchesPciBusId(path.resolve("device"), targetBus))
                    .map(Path::toString)
                    .findFirst()
                    .orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    static Path findHwmonDir(String cardPath) {
        if (cardPath == null) {
            return null;
        }
        Path hwmonRoot = Path.of(cardPath, "device", "hwmon");
        if (!Files.isDirectory(hwmonRoot)) {
            return null;
        }
        try (Stream<Path> entries = Files.list(hwmonRoot)) {
            return entries.filter(Files::isDirectory).findFirst().orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    static long readLong(Path path) {
        String text = readTrimmed(path);
        if (text.isEmpty()) {
            return -1L;
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    static long readActiveDpmClockMhz(Path path) {
        String content = readAll(path);
        if (content.isEmpty()) {
            return -1L;
        }
        for (String line : content.split("\n")) {
            if (line.contains("*")) {
                Matcher matcher = MHZ_PATTERN.matcher(line);
                if (matcher.find()) {
                    return Long.parseLong(matcher.group(1));
                }
            }
        }
        return -1L;
    }

    static String readTrimmed(Path path) {
        return readAll(path).trim();
    }

    static String readAll(Path path) {
        if (path == null || !Files.isReadable(path)) {
            return "";
        }
        try {
            return Files.readString(path);
        } catch (IOException e) {
            return "";
        }
    }

    static String readPciSlotName(String cardPath) {
        if (cardPath == null || cardPath.isBlank()) {
            return null;
        }
        String uevent = readAll(Path.of(cardPath, "device", "uevent"));
        for (String line : uevent.split("\n")) {
            if (line.startsWith("PCI_SLOT_NAME=")) {
                return normalizePciBusId(line.substring("PCI_SLOT_NAME=".length()));
            }
        }
        return null;
    }

    private static boolean matchesPciBusId(Path deviceDir, String targetBus) {
        String uevent = readAll(deviceDir.resolve("uevent"));
        for (String line : uevent.split("\n")) {
            if (line.startsWith("PCI_SLOT_NAME=")) {
                String slot = normalizePciBusId(line.substring("PCI_SLOT_NAME=".length()));
                if (targetBus.equals(slot)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String normalizePciBusId(String pciBusId) {
        if (pciBusId == null || pciBusId.isBlank()) {
            return null;
        }
        String normalized = pciBusId.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() == 7 && normalized.charAt(2) == ':') {
            return "0000:" + normalized;
        }
        return normalized;
    }
}
