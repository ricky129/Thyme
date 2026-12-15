package com.ricky.thyme.feature.disk;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import oshi.SystemInfo;
import oshi.hardware.HWDiskStore;
import oshi.hardware.HWPartition;
import oshi.software.os.OSFileStore;
import oshi.util.driver.linux.proc.DiskStats;
import oshi.util.driver.linux.proc.DiskStats.IoStat;

/** Reads raw disk counters, block topology, and mounted filesystems from OSHI with TTL caching. */
final class OshiDiskSource {

    private static final long BLOCKS_TTL_NANOS = Duration.ofSeconds(30).toNanos();
    private static final long MOUNTS_TTL_NANOS = Duration.ofSeconds(15).toNanos();

    private final SystemInfo systemInfo;
    private final LinuxDiskTopology topology;
    private final LongSupplier clockNanos;

    private List<OshiDiskProvider.BlockInfo> cachedBlocks = List.of();
    private long blocksReadNanos;

    private List<OSFileStore> cachedStores = List.of();
    private long mountsReadNanos;

    OshiDiskSource(LinuxDiskTopology topology) {
        this(new SystemInfo(), topology, System::nanoTime);
    }

    OshiDiskSource(SystemInfo systemInfo, LinuxDiskTopology topology, LongSupplier clockNanos) {
        this.systemInfo = systemInfo;
        this.topology = topology;
        this.clockNanos = clockNanos;
    }

    Map<String, OshiDiskProvider.Snapshot> readCounters() {
        Map<String, OshiDiskProvider.Snapshot> result = new HashMap<>();
        Map<String, Map<IoStat, Long>> raw = DiskStats.getDiskStats();
        for (Map.Entry<String, Map<IoStat, Long>> entry : raw.entrySet()) {
            String name = topology.blockDeviceName(entry.getKey());
            if (name == null)
                continue;
            Map<IoStat, Long> stats = entry.getValue();
            result.put(name, new OshiDiskProvider.Snapshot(
                    stats.getOrDefault(IoStat.READS, 0L),
                    stats.getOrDefault(IoStat.READS_SECTOR, 0L),
                    stats.getOrDefault(IoStat.READS_MS, 0L),
                    stats.getOrDefault(IoStat.WRITES, 0L),
                    stats.getOrDefault(IoStat.WRITES_SECTOR, 0L),
                    stats.getOrDefault(IoStat.WRITES_MS, 0L),
                    stats.getOrDefault(IoStat.IO_MS, 0L)));
        }
        return Map.copyOf(result);
    }

    List<OshiDiskProvider.BlockInfo> readBlocks() {
        long now = clockNanos.getAsLong();
        if (!cachedBlocks.isEmpty() && now - blocksReadNanos < BLOCKS_TTL_NANOS)
            return cachedBlocks;
        List<OshiDiskProvider.BlockInfo> result = new ArrayList<>();
        for (HWDiskStore disk : systemInfo.getHardware().getDiskStores()) {
            String diskName = topology.blockDeviceName(disk.getName());
            if (diskName != null)
                result.add(new OshiDiskProvider.BlockInfo(diskName, Math.max(0L, disk.getSize())));
            for (HWPartition part : disk.getPartitions()) {
                String partName = topology.blockDeviceName(part.getName());
                if (partName != null)
                    result.add(new OshiDiskProvider.BlockInfo(partName, Math.max(0L, part.getSize())));
            }
        }
        cachedBlocks = List.copyOf(result);
        blocksReadNanos = now;
        return cachedBlocks;
    }

    List<OshiDiskProvider.MountInfo> readMounts() {
        long now = clockNanos.getAsLong();
        boolean refreshList = cachedStores.isEmpty() || now - mountsReadNanos >= MOUNTS_TTL_NANOS;
        if (refreshList) {
            cachedStores = List.copyOf(
                    systemInfo.getOperatingSystem().getFileSystem().getFileStores(true));
            mountsReadNanos = now;
        } else {
            boolean anyStale = false;
            for (OSFileStore store : cachedStores) {
                if (!store.updateAttributes())
                    anyStale = true;
            }
            if (anyStale)
                mountsReadNanos = 0L;
        }
        List<OshiDiskProvider.MountInfo> result = new ArrayList<>(cachedStores.size());
        for (OSFileStore store : cachedStores) {
            long total = Math.max(0L, store.getTotalSpace());
            long available = Math.min(total, Math.max(0L, store.getUsableSpace()));
            long used = Math.min(total, Math.max(0L, total - store.getFreeSpace()));
            result.add(new OshiDiskProvider.MountInfo(
                    store.getVolume(),
                    store.getLogicalVolume(),
                    store.getMount(),
                    store.getType(),
                    store.getUUID(),
                    total,
                    available,
                    used));
        }
        return List.copyOf(result);
    }
}
