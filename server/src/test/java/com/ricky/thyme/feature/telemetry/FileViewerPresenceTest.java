package com.ricky.thyme.feature.telemetry;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileViewerPresenceTest {
    @TempDir Path tempDir;

    @Test
    void returnsFalseWhenViewerCountIsZero() throws IOException {
        Path file = tempDir.resolve("viewers");
        Files.writeString(file, "0");
        assertFalse(new FileViewerPresence(file).hasActiveViewers());

        Files.writeString(file, "  0 \n");
        assertFalse(new FileViewerPresence(file).hasActiveViewers());
    }

    @Test
    void returnsTrueWhenViewerCountIsPositive() throws IOException {
        Path file = tempDir.resolve("viewers");
        Files.writeString(file, "1");
        assertTrue(new FileViewerPresence(file).hasActiveViewers());

        Files.writeString(file, "2\n");
        assertTrue(new FileViewerPresence(file).hasActiveViewers());

        Files.writeString(file, "  3 \r\n");
        assertTrue(new FileViewerPresence(file).hasActiveViewers());
    }

    @Test
    void fallsBackToTrueWhenFileIsMissingEmptyMalformedOrUnreadable() throws IOException {
        Path missing = tempDir.resolve("missing");
        assertTrue(new FileViewerPresence(missing).hasActiveViewers());

        Path empty = tempDir.resolve("empty");
        Files.writeString(empty, "   \n");
        assertTrue(new FileViewerPresence(empty).hasActiveViewers());

        Path malformed = tempDir.resolve("malformed");
        Files.writeString(malformed, "abc");
        assertTrue(new FileViewerPresence(malformed).hasActiveViewers());

        Files.writeString(malformed, "1.5");
        assertTrue(new FileViewerPresence(malformed).hasActiveViewers());

        Files.writeString(malformed, "-1");
        assertTrue(new FileViewerPresence(malformed).hasActiveViewers());

        Path directory = tempDir.resolve("dir");
        Files.createDirectory(directory);
        assertTrue(new FileViewerPresence(directory).hasActiveViewers());
    }

    @Test
    void alwaysActiveConstantReturnsTrue() {
        assertTrue(IViewerPresence.ALWAYS_ACTIVE.hasActiveViewers());
    }
}
