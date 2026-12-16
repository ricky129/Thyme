package com.ricky.thyme.feature.telemetry;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Reads the active viewer count from a small status file (for example updated by tmux hooks).
 * Falls back safely to {@code true} if the file is missing, unreadable, empty, or malformed.
 */
public final class FileViewerPresence implements IViewerPresence {
    private final Path viewerFile;

    public FileViewerPresence(Path viewerFile) {
        this.viewerFile = Objects.requireNonNull(viewerFile, "viewerFile");
    }

    @Override
    public boolean hasActiveViewers() {
        try {
            String raw = Files.readString(viewerFile).trim();
            if (raw.isEmpty()) {
                return true;
            }
            int count = Integer.parseInt(raw);
            if (count < 0) {
                return true;
            }
            return count > 0;
        } catch (IOException | NumberFormatException ignored) {
            // Safe fallback: treat missing, unreadable, or malformed state as active.
            return true;
        }
    }
}
