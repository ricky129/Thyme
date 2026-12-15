package com.ricky.thyme.feature.disk;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

public final class OshiDiskProvider implements IDiskProvider {

    private static final long BYTES_PER_SECTOR = 512L;

    record Snapshot(
            long reads, long sectorsRead, long readMillis,
            long writes, long sectorsWritten, long writeMillis, long ioMillis) {

        boolean dominates(Snapshot prev) {
            return reads >= prev.reads
                    && sectorsRead >= prev.sectorsRead
                    && readMillis >= prev.readMillis
                    && writes >= prev.writes
                    && sectorsWritten >= prev.sectorsWritten
                    && writeMillis >= prev.writeMillis
                    && ioMillis >= prev.ioMillis;
        }
    }

    record BlockInfo(String name, long sizeBytes) {

    }

    record MountInfo(
            String source, String logicalVolume, String mountPoint,
            String type, String uuid,
            long totalBytes, long availableBytes, long usedBytes) {

    }

    private final Supplier<Map<String, Snapshot>> counterReader;
    private final Supplier<List<BlockInfo>> blockReader;
    private final Supplier<List<MountInfo>> mountReader;
    private final LinuxDiskTopology topology;
    private final LongSupplier clockNanos;

    private Map<String, Snapshot> previousCounters = Map.of();
    private long previousSampleNanos;

    public OshiDiskProvider() {
        this(Path.of("/"), Path.of("/sys"));
    }

    public OshiDiskProvider(Path hostRoot, Path sysRoot) {
        this(new LinuxDiskTopology(hostRoot, sysRoot));
    }

    private OshiDiskProvider(LinuxDiskTopology topology) {
        this(new OshiDiskSource(topology), topology, System::nanoTime);
    }

    private OshiDiskProvider(OshiDiskSource source, LinuxDiskTopology topology, LongSupplier clockNanos) {
        this(source::readCounters, source::readBlocks, source::readMounts, topology, clockNanos);
    }

    private OshiDiskProvider(
            Supplier<Map<String, Snapshot>> counterReader,
            Supplier<List<BlockInfo>> blockReader,
            Supplier<List<MountInfo>> mountReader,
            LinuxDiskTopology topology,
            LongSupplier clockNanos) {
        this.counterReader = counterReader;
        this.blockReader = blockReader;
        this.mountReader = mountReader;
        this.topology = topology;
        this.clockNanos = clockNanos;
    }

    static OshiDiskProvider testCreate(
            Supplier<Map<String, Snapshot>> counterReader,
            Supplier<List<BlockInfo>> blockReader,
            Supplier<List<MountInfo>> mountReader,
            LinuxDiskTopology topology,
            LongSupplier clockNanos) {
        return new OshiDiskProvider(counterReader, blockReader, mountReader, topology, clockNanos);
    }

    @Override
    public synchronized RDiskSnapshot read() throws IOException {
        long now = clockNanos.getAsLong();
        Map<String, Snapshot> current = counterReader.get();
        long elapsed = previousSampleNanos == 0 ? 0 : now - previousSampleNanos;

        List<RDiskSnapshot.Device> devices = new ArrayList<>();
        for (BlockInfo b : blockReader.get()) {
            Snapshot after = current.get(b.name());
            if (after != null)
                devices.add(calculateDevice(b.name(), b.sizeBytes(), previousCounters.get(b.name()), after, elapsed));
        }

        List<RDiskSnapshot.Filesystem> filesystems = new ArrayList<>();
        Set<String> seenMounts = new HashSet<>();
        for (MountInfo m : mountReader.get()) {
            String mount = topology.visibleMountPoint(m.mountPoint(), m.type());
            if (mount == null || !seenMounts.add(mount))
                continue;
            List<String> backing = topology.backingDevices(
                    m.source(), m.logicalVolume(), m.type(), m.uuid(), current.keySet());
            filesystems.add(buildFilesystem(m, mount, backing, current, elapsed));
        }

        previousCounters = current;
        previousSampleNanos = now;
        return new RDiskSnapshot(devices, filesystems);
    }

    private static RDiskSnapshot.Device calculateDevice(
            String name, long sizeBytes, Snapshot prev, Snapshot curr, long elapsedNanos) {
        if (prev == null || elapsedNanos <= 0 || !curr.dominates(prev))
            return new RDiskSnapshot.Device(name, sizeBytes, null, null, null, null, null, null, null);
        double elapsedSeconds = elapsedNanos / 1_000_000_000.0;
        long readOps = curr.reads() - prev.reads();
        long writeOps = curr.writes() - prev.writes();
        long readSectors = curr.sectorsRead() - prev.sectorsRead();
        long writeSectors = curr.sectorsWritten() - prev.sectorsWritten();
        long readMillis = curr.readMillis() - prev.readMillis();
        long writeMillis = curr.writeMillis() - prev.writeMillis();
        long ioMillis = curr.ioMillis() - prev.ioMillis();
        return new RDiskSnapshot.Device(
                name,
                sizeBytes,
                readSectors * (double) BYTES_PER_SECTOR / elapsedSeconds,
                writeSectors * (double) BYTES_PER_SECTOR / elapsedSeconds,
                readOps / elapsedSeconds,
                writeOps / elapsedSeconds,
                Math.min(100.0, ioMillis * 1_000_000.0 / elapsedNanos * 100.0),
                readOps == 0 ? null : readMillis / (double) readOps,
                writeOps == 0 ? null : writeMillis / (double) writeOps);
    }

    private RDiskSnapshot.Filesystem buildFilesystem(
            MountInfo m, String mountPoint, List<String> backing,
            Map<String, Snapshot> current, long elapsedNanos) {
        if (backing.isEmpty() || elapsedNanos <= 0)
            return new RDiskSnapshot.Filesystem(
                    m.source(), mountPoint, m.type(),
                    m.totalBytes(), m.availableBytes(), m.usedBytes(),
                    backing, null, null, null, null, null);
        double readRate = 0;
        double writeRate = 0;
        double utilization = 0;
        long readOps = 0;
        long writeOps = 0;
        long readMillis = 0;
        long writeMillis = 0;
        int measured = 0;
        for (String dev : backing) {
            Snapshot before = previousCounters.get(dev);
            Snapshot after = current.get(dev);
            if (before == null || after == null || !after.dominates(before))
                continue;
            RDiskSnapshot.Device sample = calculateDevice(dev, 0L, before, after, elapsedNanos);
            readRate += sample.readBytesPerSecond() == null ? 0 : sample.readBytesPerSecond();
            writeRate += sample.writeBytesPerSecond() == null ? 0 : sample.writeBytesPerSecond();
            utilization += sample.utilizationPercent() == null ? 0 : sample.utilizationPercent();
            readOps += after.reads() - before.reads();
            writeOps += after.writes() - before.writes();
            readMillis += after.readMillis() - before.readMillis();
            writeMillis += after.writeMillis() - before.writeMillis();
            measured++;
        }
        if (measured == 0)
            return new RDiskSnapshot.Filesystem(
                    m.source(), mountPoint, m.type(),
                    m.totalBytes(), m.availableBytes(), m.usedBytes(),
                    backing, null, null, null, null, null);
        return new RDiskSnapshot.Filesystem(
                m.source(), mountPoint, m.type(),
                m.totalBytes(), m.availableBytes(), m.usedBytes(),
                backing,
                readRate,
                writeRate,
                utilization / measured,
                readOps == 0 ? null : readMillis / (double) readOps,
                writeOps == 0 ? null : writeMillis / (double) writeOps);
    }
}
