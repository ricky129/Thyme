package com.ricky.thyme.feature.dashboard;

import com.ricky.thyme.feature.cpu.RCpuSnapshot;
import com.ricky.thyme.feature.disk.RDiskSnapshot;
import com.ricky.thyme.feature.gpu.RGpuSnapshot;
import com.ricky.thyme.feature.host.RHostSnapshot;
import com.ricky.thyme.feature.memory.RMemorySnapshot;
import com.ricky.thyme.feature.network.RNetworkSnapshot;
import com.ricky.thyme.feature.services.RServiceSnapshot;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public record RDashboardSnapshot(
        Instant sampledAt,
        RCpuSnapshot cpu,
        RMemorySnapshot memory,
        List<RGpuSnapshot> gpu,
        RDiskSnapshot disk,
        List<RServiceSnapshot> services,
        Map<String, String> errors,
        RHostSnapshot host,
        RNetworkSnapshot network) {
    public RDashboardSnapshot {
        if (sampledAt == null)
            throw new IllegalArgumentException("dashboard timestamp is required");
        gpu = gpu == null ? null : List.copyOf(gpu);
        services = List.copyOf(services);
        errors = Map.copyOf(errors);
    }

    /** Compatibility constructor for callers that do not provide network data. */
    public RDashboardSnapshot(
            Instant sampledAt,
            RCpuSnapshot cpu,
            RMemorySnapshot memory,
            List<RGpuSnapshot> gpu,
            RDiskSnapshot disk,
            List<RServiceSnapshot> services,
            Map<String, String> errors,
            RHostSnapshot host) {
        this(sampledAt, cpu, memory, gpu, disk, services, errors, host, null);
    }

    /** Compatibility constructor for callers that do not provide host identity. */
    public RDashboardSnapshot(
            Instant sampledAt,
            RCpuSnapshot cpu,
            RMemorySnapshot memory,
            List<RGpuSnapshot> gpu,
            RDiskSnapshot disk,
            List<RServiceSnapshot> services,
            Map<String, String> errors) {
        this(sampledAt, cpu, memory, gpu, disk, services, errors, null, null);
    }
}
