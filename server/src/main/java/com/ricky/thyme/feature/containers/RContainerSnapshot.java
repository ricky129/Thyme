package com.ricky.thyme.feature.containers;

public record RContainerSnapshot(
        String id,
        String name,
        String image,
        String state,
        String status,
        String runningFor,
        int restartCount,
        Integer exitCode,
        String cpuPercent,
        String memoryUsage,
        String memoryPercent,
        String networkIo,
        String blockIo,
        String processCount,
        String icon) {
    public RContainerSnapshot(
            String id, String name, String image, String state, String status,
            String runningFor, int restartCount, Integer exitCode, String cpuPercent,
            String memoryUsage, String memoryPercent, String networkIo, String blockIo,
            String processCount) {
        this(id, name, image, state, status, runningFor, restartCount, exitCode, cpuPercent,
                memoryUsage, memoryPercent, networkIo, blockIo, processCount, null);
    }

    public RContainerSnapshot {
        if (id == null || !id.matches("[0-9a-f]{12,64}")
                || name == null || name.isBlank()
                || image == null || state == null || status == null)
            throw new IllegalArgumentException("invalid container snapshot");
    }
}
