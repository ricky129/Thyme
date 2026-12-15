package com.ricky.thyme.feature.disk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ricky.thyme.feature.disk.OshiDiskProvider.BlockInfo;
import com.ricky.thyme.feature.disk.OshiDiskProvider.MountInfo;
import com.ricky.thyme.feature.disk.OshiDiskProvider.Snapshot;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OshiDiskProviderTest {

    @TempDir
    Path tempDir;

    @Test
    void returnsNullRatesOnFirstReadAndComputesDeltasOnSecondRead() throws IOException {
        AtomicLong clock = new AtomicLong(1_000_000_000L);
        AtomicReference<Map<String, Snapshot>> counters = new AtomicReference<>(Map.of(
                "sda", new Snapshot(10, 100, 50, 20, 200, 40, 100),
                "sda1", new Snapshot(5, 50, 25, 0, 0, 0, 50)));
        List<BlockInfo> blocks = List.of(
                new BlockInfo("sda", 500_000L),
                new BlockInfo("sda1", 200_000L));
        List<MountInfo> mounts = List.of(
                new MountInfo("/dev/sda1", "", "/", "ext4", "uuid-1", 200_000L, 120_000L, 80_000L));

        OshiDiskProvider provider = OshiDiskProvider.testCreate(
                counters::get, () -> blocks, () -> mounts, new LinuxDiskTopology(), clock::get);

        RDiskSnapshot first = provider.read();
        assertEquals(2, first.devices().size());
        assertEquals(500_000L, first.devices().get(0).sizeBytes());
        assertNull(first.devices().get(0).readBytesPerSecond());
        assertEquals(1, first.filesystems().size());
        assertNull(first.filesystems().getFirst().readBytesPerSecond());

        clock.addAndGet(2_000_000_000L); // +2s
        counters.set(Map.of(
                "sda", new Snapshot(14, 500, 90, 22, 600, 70, 2_600), // ioMillis delta 2500ms > 2000ms -> cap 100%
                "sda1", new Snapshot(9, 250, 65, 0, 0, 0, 250)));     // 0 writes -> null write latency

        RDiskSnapshot second = provider.read();
        RDiskSnapshot.Device sda = second.devices().get(0);
        assertEquals(400 * 512.0 / 2.0, sda.readBytesPerSecond(), 1e-6);
        assertEquals(400 * 512.0 / 2.0, sda.writeBytesPerSecond(), 1e-6);
        assertEquals(2.0, sda.readsPerSecond(), 1e-6);
        assertEquals(1.0, sda.writesPerSecond(), 1e-6);
        assertEquals(100.0, sda.utilizationPercent(), 1e-6);
        assertEquals(10.0, sda.averageReadLatencyMillis(), 1e-6);
        assertEquals(15.0, sda.averageWriteLatencyMillis(), 1e-6);

        RDiskSnapshot.Filesystem root = second.filesystems().getFirst();
        assertEquals(List.of("sda1"), root.backingDevices());
        assertEquals(200 * 512.0 / 2.0, root.readBytesPerSecond(), 1e-6);
        assertEquals(0.0, root.writeBytesPerSecond(), 1e-6);
        assertEquals(10.0, root.utilizationPercent(), 1e-6);
        assertEquals(10.0, root.averageReadLatencyMillis(), 1e-6);
        assertNull(root.averageWriteLatencyMillis());
    }

    @Test
    void returnsNullRatesOnRegressedCountersAndRecovers() throws IOException {
        AtomicLong clock = new AtomicLong(1_000_000_000L);
        AtomicReference<Map<String, Snapshot>> counters = new AtomicReference<>(Map.of(
                "nvme0n1", new Snapshot(100, 1000, 500, 50, 500, 200, 300)));
        List<BlockInfo> blocks = List.of(new BlockInfo("nvme0n1", 1_000_000L));

        OshiDiskProvider provider = OshiDiskProvider.testCreate(
                counters::get, () -> blocks, List::of, new LinuxDiskTopology(), clock::get);
        provider.read();

        // elapsed == 0
        assertNull(provider.read().devices().getFirst().readBytesPerSecond());

        // regressed counter
        clock.addAndGet(1_000_000_000L);
        counters.set(Map.of("nvme0n1", new Snapshot(10, 100, 50, 5, 50, 20, 30)));
        assertNull(provider.read().devices().getFirst().readBytesPerSecond());

        // recovers on next sample
        clock.addAndGet(1_000_000_000L);
        counters.set(Map.of("nvme0n1", new Snapshot(12, 200, 70, 6, 150, 30, 80)));
        RDiskSnapshot.Device recovered = provider.read().devices().getFirst();
        assertEquals(100 * 512.0, recovered.readBytesPerSecond(), 1e-6);
        assertEquals(100 * 512.0, recovered.writeBytesPerSecond(), 1e-6);
    }

    @Test
    void filtersSystemMountsPseudoDisksAndDuplicateMounts() throws IOException {
        LinuxDiskTopology topology = new LinuxDiskTopology();
        assertNull(topology.blockDeviceName("loop0"));
        assertNull(topology.blockDeviceName("ram0"));
        assertNull(topology.blockDeviceName("zram0"));
        assertEquals("nvme0n1p2", topology.blockDeviceName("/dev/nvme0n1p2"));

        List<MountInfo> mounts = List.of(
                new MountInfo("/dev/nvme0n1p1", "", "/boot", "ext4", "", 100, 50, 50),
                new MountInfo("/dev/nvme0n1p1", "", "/boot/efi", "vfat", "", 100, 50, 50),
                new MountInfo("/dev/nvme0n1p1", "", "/efi", "vfat", "", 100, 50, 50),
                new MountInfo("cgroup2", "", "/sys/fs/cgroup", "cgroup2", "", 100, 50, 50),
                new MountInfo("proc", "", "/proc", "proc", "", 100, 50, 50),
                new MountInfo("udev", "", "/dev", "devtmpfs", "", 100, 50, 50),
                new MountInfo("tmpfs", "", "/run", "tmpfs", "", 100, 50, 50),
                new MountInfo("tmpfs", "", "/tmp", "tmpfs", "", 100, 50, 50),
                new MountInfo("tmpfs", "", "/var/cache/ram", "tmpfs", "", 100, 50, 50),
                new MountInfo("/dev/nvme0n1p3", "", "/tmp/sub", "ext4", "", 100, 50, 50),
                new MountInfo("/dev/nvme0n1p2", "", "/", "ext4", "", 1000, 400, 600),
                new MountInfo("/dev/nvme0n1p2", "", "/", "ext4", "", 1000, 400, 600));

        OshiDiskProvider provider = OshiDiskProvider.testCreate(
                Map::of, List::of, () -> mounts, topology, () -> 1_000_000_000L);

        RDiskSnapshot snapshot = provider.read();
        assertEquals(List.of("/"), snapshot.filesystems().stream()
                .map(RDiskSnapshot.Filesystem::mountPoint).toList());
    }

    @Test
    void normalizesHostMountsInContainerMode() throws IOException {
        LinuxDiskTopology topology = new LinuxDiskTopology(Path.of("/host"), Path.of("/sys"));
        List<MountInfo> mounts = List.of(
                new MountInfo("overlay", "", "/", "overlay", "", 100, 50, 50),
                new MountInfo("tmpfs", "", "/tmp", "tmpfs", "", 100, 50, 50),
                new MountInfo("tmpfs", "", "/run/thyme-jna", "tmpfs", "", 100, 50, 50),
                new MountInfo("/dev/nvme0n1p2", "", "/host", "ext4", "", 1000, 400, 600),
                new MountInfo("/dev/sda1", "", "/host/mnt/media_drive", "btrfs", "", 2000, 1000, 1000),
                new MountInfo("/dev/nvme0n1p1", "", "/host/boot", "ext4", "", 100, 50, 50),
                new MountInfo("udev", "", "/host/dev", "devtmpfs", "", 100, 50, 50));

        OshiDiskProvider provider = OshiDiskProvider.testCreate(
                Map::of, List::of, () -> mounts, topology, () -> 1_000_000_000L);

        RDiskSnapshot snapshot = provider.read();
        assertEquals(List.of("/", "/mnt/media_drive"), snapshot.filesystems().stream()
                .map(RDiskSnapshot.Filesystem::mountPoint).toList());
    }

    @Test
    void resolvesBtrfsJbodFromSysfsByUuidAndByMemberScan() throws IOException {
        Path sysRoot = tempDir.resolve("sys");
        Path btrfsDevices = sysRoot.resolve("fs/btrfs/1111-2222/devices");
        Files.createDirectories(btrfsDevices);
        Files.createFile(btrfsDevices.resolve("sda1"));
        Files.createFile(btrfsDevices.resolve("sdb1"));

        AtomicLong clock = new AtomicLong(1_000_000_000L);
        AtomicReference<Map<String, Snapshot>> counters = new AtomicReference<>(Map.of(
                "sda1", new Snapshot(10, 100, 50, 20, 200, 40, 60),
                "sdb1", new Snapshot(10, 100, 50, 20, 200, 40, 60)));
        List<MountInfo> mounts = List.of(
                new MountInfo("/dev/sda1", "", "/mnt/by-uuid", "btrfs", "1111-2222", 4000, 2000, 2000),
                new MountInfo("/dev/sda1", "", "/mnt/by-scan", "btrfs", "", 4000, 2000, 2000));

        LinuxDiskTopology topology = new LinuxDiskTopology(Path.of("/"), sysRoot);
        OshiDiskProvider provider = OshiDiskProvider.testCreate(
                counters::get, List::of, () -> mounts, topology, clock::get);
        provider.read();

        clock.addAndGet(1_000_000_000L);
        counters.set(Map.of(
                "sda1", new Snapshot(12, 300, 70, 22, 400, 60, 160),
                "sdb1", new Snapshot(13, 400, 80, 24, 500, 70, 260)));

        RDiskSnapshot snapshot = provider.read();
        for (RDiskSnapshot.Filesystem fs : snapshot.filesystems()) {
            assertEquals(List.of("sda1", "sdb1"), fs.backingDevices());
            assertEquals(500 * 512.0, fs.readBytesPerSecond(), 1e-6);
            assertEquals(500 * 512.0, fs.writeBytesPerSecond(), 1e-6);
            assertEquals(15.0, fs.utilizationPercent(), 1e-6);
            assertEquals(10.0, fs.averageReadLatencyMillis(), 1e-6);
            assertEquals(50.0 / 6.0, fs.averageWriteLatencyMillis(), 1e-6);
        }

        // Fallback when sysfs btrfs dir is absent
        LinuxDiskTopology noSysfs = new LinuxDiskTopology(Path.of("/"), tempDir.resolve("missing-sys"));
        assertEquals(List.of("sda1"),
                noSysfs.backingDevices("/dev/sda1", "", "btrfs", "", counters.get().keySet()));
    }

    @Test
    void usesLogicalVolumeForLvmBackingDevice() throws IOException {
        LinuxDiskTopology topology = new LinuxDiskTopology();
        Map<String, Snapshot> counters = Map.of("dm-0", new Snapshot(1, 2, 3, 4, 5, 6, 7));
        List<MountInfo> mounts = List.of(
                new MountInfo("/dev/mapper/vg-root", "/dev/dm-0", "/", "ext4", "", 1000, 500, 500));

        OshiDiskProvider provider = OshiDiskProvider.testCreate(
                () -> counters, List::of, () -> mounts, topology, () -> 1_000_000_000L);

        assertEquals(List.of("dm-0"), provider.read().filesystems().getFirst().backingDevices());
    }

    @Test
    void readsLiveSystemSnapshotWithoutError() throws IOException {
        RDiskSnapshot snapshot = new OshiDiskProvider().read();
        assertNotNull(snapshot);
        assertNotNull(snapshot.devices());
        assertNotNull(snapshot.filesystems());
        assertTrue(snapshot.devices().size() >= 0);
    }
}
