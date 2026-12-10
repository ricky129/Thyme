package com.ricky.thyme.feature.memory;

public record RMemorySnapshot(
        long totalBytes,
        long usedBytes,
        long swapTotalBytes,
        long swapUsedBytes) {
    public RMemorySnapshot {
        if (usedBytes < 0 || usedBytes > totalBytes)
            throw new IllegalArgumentException("invalid RAM values");
        if (swapUsedBytes < 0 || swapUsedBytes > swapTotalBytes)
            throw new IllegalArgumentException("invalid swap values");
    }

    /** Available RAM in bytes ({@code totalBytes - usedBytes}). */
    public long availableBytes() {
        return totalBytes - usedBytes;
    }
}
