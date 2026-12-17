package com.ricky.thyme.ui;

import java.util.Locale;

/**
 * Shared byte-size formatting helpers.
 */
public final class Format {

    private static final double BYTES_PER_KIB = 1024.0;
    private static final double BYTES_PER_MIB = 1024.0 * 1024.0;
    private static final double BYTES_PER_GIB = 1024.0 * 1024.0 * 1024.0;

    private Format() {
    }

    public static String formatBinaryBytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + "B";
        }
        double kib = bytes / BYTES_PER_KIB;
        if (kib < 1024.0) {
            return String.format(Locale.ROOT, "%.1fKiB", kib);
        }
        double mib = kib / 1024.0;
        if (mib < 1024.0) {
            return String.format(Locale.ROOT, "%.1fMiB", mib);
        }
        double gib = mib / 1024.0;
        return String.format(Locale.ROOT, "%.2fGiB", gib);
    }

    public static String formatDecimalBytes(long bytes) {
        if (bytes < 1000L) {
            return bytes + "B";
        }
        double kb = bytes / 1000.0;
        if (kb < 1000.0) {
            return String.format(Locale.ROOT, "%.1fkB", kb);
        }
        double mb = kb / 1000.0;
        if (mb < 1000.0) {
            return String.format(Locale.ROOT, "%.1fMB", mb);
        }
        double gb = mb / 1000.0;
        return String.format(Locale.ROOT, "%.2fGB", gb);
    }

    public static String formatBytesBinary(Long bytes) {
        if (bytes == null) {
            return "n/a";
        }
        if (bytes >= BYTES_PER_GIB) {
            return String.format(Locale.US, "%.2f GiB", bytes / BYTES_PER_GIB);
        }
        if (bytes >= BYTES_PER_MIB) {
            return String.format(Locale.US, "%.0f MiB", bytes / BYTES_PER_MIB);
        }
        return String.format(Locale.US, "%.0f KiB", bytes / BYTES_PER_KIB);
    }
}
