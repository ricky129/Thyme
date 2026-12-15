package com.ricky.thyme.feature.disk;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

final class LinuxDiskTopology {

    private static final List<String> SYSTEM_MOUNTS = List.of("/boot", "/efi", "/sys", "/proc", "/dev", "/run", "/tmp");
    private static final Set<String> PSEUDO_FS_TYPES = Set.of(
            "tmpfs", "devtmpfs", "ramfs", "overlay", "squashfs", "proc", "sysfs", "devpts",
            "cgroup", "cgroup2", "securityfs", "debugfs", "tracefs", "configfs", "mqueue",
            "fusectl", "pstore", "hugetlbfs", "rpc_pipefs", "autofs", "efivarfs", "bpf",
            "binfmt_misc", "nsfs");
    private static final List<String> PSEUDO_DISKS = List.of("loop", "ram", "zram");

    private final Path hostRoot;
    private final Path sysRoot;

    public LinuxDiskTopology(Path hostRoot, Path sysRoot) {
        this.hostRoot = hostRoot.toAbsolutePath().normalize();
        this.sysRoot = sysRoot.toAbsolutePath().normalize();
    }

    public LinuxDiskTopology() {
        this(Path.of("/"), Path.of("/sys"));
    }

    String visibleMountPoint(String rawMount, String type) {
        if (rawMount == null || rawMount.isBlank())
            return null;
        if (type != null && PSEUDO_FS_TYPES.contains(type.toLowerCase(Locale.ROOT)))
            return null;
        String mount = rawMount;
        if (!hostRoot.equals(Path.of("/"))) {
            String prefix = hostRoot.toString();
            if (mount.equals(prefix))
                mount = "/";
            else if (mount.startsWith(prefix + "/"))
                mount = mount.substring(prefix.length());
            else
                return null;
        }
        String lower = mount.toLowerCase(Locale.ROOT);
        boolean system = SYSTEM_MOUNTS.stream()
                .anyMatch(p -> lower.equals(p) || lower.startsWith(p + "/"));
        return system ? null : mount;
    }

    String blockDeviceName(String devOrName) {
        if (devOrName == null || devOrName.isBlank())
            return null;
        Path path = devOrName.startsWith("/dev/")
                ? hostRoot.resolve(devOrName.substring(1))
                : Path.of(devOrName);
        String name;
        try {
            name = Files.exists(path)
                    ? path.toRealPath().getFileName().toString()
                    : path.getFileName().toString();
        } catch (IOException ignored) {
            name = path.getFileName().toString();
        }
        String finalName = name;
        return PSEUDO_DISKS.stream().anyMatch(finalName::startsWith) ? null : finalName;
    }

    List<String> backingDevices(
            String volume,
            String logicalVolume,
            String type,
            String uuid,
            Set<String> knownDevices) {
        String candidate = (logicalVolume != null && logicalVolume.startsWith("/dev/"))
                ? logicalVolume : volume;
        String primary = blockDeviceName(candidate);

        if ("btrfs".equalsIgnoreCase(type)) {
            List<String> members = readBtrfsMembers(uuid, primary, knownDevices);
            if (!members.isEmpty())
                return members;
        }
        if (primary != null && knownDevices.contains(primary))
            return List.of(primary);
        return List.of();
    }

    private List<String> readBtrfsMembers(String uuid, String primary, Set<String> knownDevices) {
        Path btrfsRoot = sysRoot.resolve("fs/btrfs");
        if (!Files.isDirectory(btrfsRoot))
            return List.of();

        if (uuid != null && !uuid.isBlank()) {
            List<String> direct = readDeviceNames(btrfsRoot.resolve(uuid).resolve("devices"), knownDevices);
            if (!direct.isEmpty())
                return direct;
        }

        if (primary == null)
            return List.of();
        try (Stream<Path> dirs = Files.list(btrfsRoot)) {
            for (Path fsDir : dirs.toList()) {
                Path devicesDir = fsDir.resolve("devices");
                if (Files.exists(devicesDir.resolve(primary))) {
                    List<String> found = readDeviceNames(devicesDir, knownDevices);
                    if (!found.isEmpty())
                        return found;
                }
            }
        } catch (IOException ignored) {
            return List.of();
        }
        return List.of();
    }

    private List<String> readDeviceNames(Path devicesDir, Set<String> knownDevices) {
        if (!Files.isDirectory(devicesDir))
            return List.of();
        try (Stream<Path> entries = Files.list(devicesDir)) {
            return entries
                    .map(p -> blockDeviceName(p.getFileName().toString()))
                    .filter(name -> name != null && knownDevices.contains(name))
                    .distinct()
                    .sorted()
                    .toList();
        } catch (IOException ignored) {
            return List.of();
        }
    }

}
