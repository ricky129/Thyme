package com.ricky.thyme.feature.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.screen.Screen;
import com.googlecode.lanterna.screen.TerminalScreen;
import com.googlecode.lanterna.terminal.virtual.DefaultVirtualTerminal;
import com.ricky.thyme.feature.cpu.RCpuSnapshot;
import com.ricky.thyme.feature.disk.RDiskSnapshot;
import com.ricky.thyme.feature.host.RHostSnapshot;
import com.ricky.thyme.feature.memory.RMemorySnapshot;
import com.ricky.thyme.feature.telemetry.EventLogBuffer;
import com.ricky.thyme.feature.telemetry.TimeSeriesBuffer;
import com.ricky.thyme.ui.Theme;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Text snapshots for the responsive overview and KPI detail overlay. */
class UiSnapshotTest {
    private static final List<TerminalSize> SIZES = List.of(
            new TerminalSize(48, 15), new TerminalSize(80, 24),
            new TerminalSize(120, 35), new TerminalSize(200, 60));

    @Test
    void writesOverviewAndDetailSnapshotsAtAllSupportedSizes() throws IOException {
        RDashboardSnapshot snapshot = snapshot();
        TimeSeriesBuffer cpu = history(42, 900);
        TimeSeriesBuffer memory = history(68, 900);
        TimeSeriesBuffer temperature = history(54, 900);
        TimeSeriesBuffer gpu = history(12, 900);
        TimeSeriesBuffer disk = history(3.5, 900);
        EventLogBuffer events = new EventLogBuffer();
        events.add(new EventLogBuffer.Event(Instant.parse("2026-01-01T12:00:00Z"),
                EventLogBuffer.Severity.WARM, "CPU threshold"));

        for (TerminalSize size : SIZES) {
            TelemetryView telemetry = TelemetryView.builder(snapshot)
                    .cpuHistory(cpu).memoryHistory(memory).networkRxHistory(temperature)
                    .gpuHistory(gpu).diskIoHistory(disk).eventLog(events).build();
            writeSnapshot("overview", size, (graphics, terminalSize) ->
                    DashboardOverviewRenderer.draw(graphics, terminalSize, telemetry,
                            DashboardViewState.initial()));
            writeSnapshot("detail", size, (graphics, terminalSize) ->
                    DashboardOverviewRenderer.draw(graphics, terminalSize, telemetry,
                            DashboardViewState.builder().details(true).cursor(899).explainer(true).build()));
        }
        Path overview = Path.of("target", "ui-snapshots", "overview-120x35.txt");
        assertTrue(Files.exists(overview));
        String overviewText = Files.readString(overview);
        assertTrue(overviewText.contains("myserver"), "header must show the hostname");
        assertTrue(overviewText.contains("up 12d 4h"), "header must show the uptime");
        assertTrue(overviewText.contains("CPU") && overviewText.contains("RAM")
                && overviewText.contains("Network") && overviewText.contains("GPU")
                && overviewText.contains("Disk I/O"),
                "home collage must show all five metric panels");
        assertTrue(overviewText.contains("Failed events"),
                "wide home view must keep the failed events sidebar");
        assertTrue(overviewText.contains("-15m") && overviewText.contains("now"),
                "charts must label the x axis with time");
        assertTrue(overviewText.contains("54°C"), "CPU tile must show the temperature");
        assertFalse(overviewText.contains("Temp ·"), "no standalone temperature tile");
        assertFalse(overviewText.contains("Core 0"),
                "home collage must show total CPU only, not per-core charts");
        String detailText = Files.readString(Path.of("target", "ui-snapshots", "detail-120x35.txt"));
        assertTrue(detailText.contains("-15m") && detailText.contains("now"));
        assertTrue(detailText.contains("● total"));
        assertTrue(detailText.contains("Temp  54°C"), "CPU drill-in must show the temperature");
    }

    @Test
    void writesPerCoreSnapshotsWithOneGraphPerCore() throws IOException {
        RDashboardSnapshot snapshot = snapshotWithCores();
        List<TimeSeriesBuffer> cores = List.of(history(10, 900), history(20, 900),
                history(30, 900), history(40, 900));
        int[] cursors = {89, -1, 50, -1};
        for (TerminalSize size : SIZES) {
            writeSnapshot("per-core", size, (graphics, terminalSize) ->
                    DashboardOverviewRenderer.draw(graphics, terminalSize,
                            TelemetryView.builder(snapshot)
                                    .cpuHistory(history(25, 18)).memoryHistory(history(68, 900))
                                    .swapHistory(history(5, 900)).networkRxHistory(history(54, 900))
                                    .gpuHistory(history(12, 900)).diskIoHistory(history(3.5, 900))
                                    .coreHistories(cores).build(),
                            DashboardViewState.builder()
                                    .details(true).range(TimeSeriesBuffer.Range.ONE_HOUR)
                                    .cursor(17).perCore(true).explainer(true)
                                    .selectedCore(2).coreCursors(cursors).build()));
        }
        Path snapshotFile = Path.of("target", "ui-snapshots", "per-core-120x35.txt");
        assertTrue(Files.exists(snapshotFile));
        String content = Files.readString(snapshotFile);
        assertEquals(1, content.lines()
                .filter(line -> line.contains("history covers 18s of 1h"))
                .count());
        assertTrue(content.contains("Core 0 ▸ cursor"));
        assertTrue(content.contains("Core 2 * ▸ cursor"));
        assertTrue(content.contains("2.0 GHz"));
        assertTrue(content.contains("Temp  54°C"));
    }

    @Test
    void rendersSingleUsedSeriesAndNumericSwapInRamDetail() throws IOException {
        TerminalSize size = new TerminalSize(120, 35);
        RDashboardSnapshot snapshot = snapshot();
        writeSnapshot("ram-detail", size, (graphics, terminalSize) ->
                DashboardOverviewRenderer.draw(graphics, terminalSize,
                        TelemetryView.builder(snapshot)
                                .cpuHistory(history(42, 900)).memoryHistory(history(68, 150))
                                .swapHistory(history(12, 150)).networkRxHistory(history(54, 900))
                                .gpuHistory(history(12, 900)).diskIoHistory(history(3.5, 900)).build(),
                        DashboardViewState.builder()
                                .selectedCard(1).details(true).cursor(149).explainer(true).build()));
        String text = Files.readString(Path.of("target", "ui-snapshots", "ram-detail-120x35.txt"));
        assertTrue(text.contains("● used"), "RAM detail must chart single used series");
        assertFalse(text.contains("▼ swap"), "RAM detail must not chart swap as a mirrored series");
        assertTrue(text.contains("swap "), "RAM detail must keep numeric swap summary");
        if (Theme.BRAILLE)
            assertTrue(hasBraille(text), "RAM detail should draw braille chart");
        else
            assertTrue(text.contains("█"), "RAM detail should draw block chart");
    }

    @Test
    void writesFilesystemOverviewAndDiskDetailSnapshots() throws IOException {
        RDashboardSnapshot snapshot = snapshotWithFilesystems();
        List<RFilesystemSeries> filesystems = filesystemSeries(snapshot);
        TimeSeriesBuffer cpu = history(42, 900);
        TimeSeriesBuffer memory = history(68, 900);
        TimeSeriesBuffer temperature = history(54, 900);
        TimeSeriesBuffer gpu = history(12, 900);
        TimeSeriesBuffer disk = history(3.5, 900);
        TimeSeriesBuffer swap = history(5, 900);
        TelemetryView fsView = TelemetryView.builder(snapshot)
                .cpuHistory(cpu).memoryHistory(memory).swapHistory(swap)
                .networkRxHistory(temperature).gpuHistory(gpu).diskIoHistory(disk)
                .filesystemSeries(filesystems).build();
        for (TerminalSize size : SIZES) {
            writeSnapshot("filesystem-overview", size, (graphics, terminalSize) ->
                    DashboardOverviewRenderer.draw(graphics, terminalSize, fsView,
                            DashboardViewState.builder().explainer(true).build()));
            writeSnapshot("disk-detail", size, (graphics, terminalSize) ->
                    DashboardOverviewRenderer.draw(graphics, terminalSize, fsView,
                            DashboardViewState.builder()
                                    .selectedCard(ROverviewCard.SYSTEM_CARD_COUNT)
                                    .details(true).cursor(898).explainer(true).selectedFilesystem(1).build()));
        }
        writeSnapshot("disk-detail-read", new TerminalSize(120, 35), (graphics, terminalSize) ->
                DashboardOverviewRenderer.draw(graphics, terminalSize, fsView,
                        DashboardViewState.builder()
                                .selectedCard(ROverviewCard.SYSTEM_CARD_COUNT)
                                .details(true).cursor(898).explainer(true)
                                .filesystemIoMode(DashboardOverviewRenderer.FilesystemIoMode.READ)
                                .selectedFilesystem(1).build()));
        writeSnapshot("disk-detail-write", new TerminalSize(120, 35), (graphics, terminalSize) ->
                DashboardOverviewRenderer.draw(graphics, terminalSize, fsView,
                        DashboardViewState.builder()
                                .selectedCard(ROverviewCard.SYSTEM_CARD_COUNT)
                                .details(true).cursor(898).explainer(true)
                                .filesystemIoMode(DashboardOverviewRenderer.FilesystemIoMode.WRITE)
                                .selectedFilesystem(1).build()));
        String overview = Files.readString(
                Path.of("target", "ui-snapshots", "filesystem-overview-120x35.txt"));
        assertTrue(overview.contains("Disk /"));
        assertTrue(overview.contains("/home"));
        assertTrue(overview.contains("▲ 1.2 MB/s") && overview.contains("▼ 0.8 MB/s"),
                "Disk / tile must show split read and write rates");
        assertTrue(overview.contains("▲ 2.4 MB/s") && overview.contains("▼ 0.4 MB/s"),
                "Disk /home tile must show split read and write rates");
        assertFalse(overview.contains("R avg ") || overview.contains("W avg "),
                "Homepage disk tiles must not show avg stats");
        assertFalse(overview.contains("pk "), "Homepage disk tiles must not show peak stats");
        assertTrue(overview.contains("+1 more"));
        String detail = Files.readString(
                Path.of("target", "ui-snapshots", "disk-detail-120x35.txt"));
        assertTrue(detail.contains("Disk I/O  ·  /  ·  Esc close"));
        assertTrue(detail.contains("I/O: [Both] Read Write (Tab)"));
        assertTrue(detail.contains("/ · read / write"));
        assertTrue(detail.contains("▲ read") && detail.contains("▼ write"));
        assertFalse(detail.contains("(↑↓)"), "a single-mount drill-in has no disk selector");
        String readDetail = Files.readString(
                Path.of("target", "ui-snapshots", "disk-detail-read-120x35.txt"));
        assertTrue(readDetail.contains("I/O: Both [Read] Write (Tab)"));
        assertTrue(readDetail.contains("/ · read"));
        String writeDetail = Files.readString(
                Path.of("target", "ui-snapshots", "disk-detail-write-120x35.txt"));
        assertTrue(writeDetail.contains("I/O: Both Read [Write] (Tab)"));
        assertTrue(writeDetail.contains("/ · write"));
    }

    @Test
    void writesTwoFilesystemOverviewOtherDisksAndNetworkSnapshots() throws IOException {
        RDashboardSnapshot snapshot = snapshotWithFilesystems();
        List<RFilesystemSeries> filesystems = filesystemSeries(snapshot);
        TimeSeriesBuffer swap = history(5, 900);
        RDiskSnapshot twoDisks = new RDiskSnapshot(List.of(),
                snapshot.disk().filesystems().subList(0, 2));
        RDashboardSnapshot twoSnapshot = new RDashboardSnapshot(snapshot.sampledAt(), snapshot.cpu(),
                snapshot.memory(), null, twoDisks, List.of(), Map.of(), host());
        for (TerminalSize size : SIZES) {
            writeSnapshot("two-filesystems", size, (graphics, terminalSize) ->
                    DashboardOverviewRenderer.draw(graphics, terminalSize,
                            TelemetryView.builder(twoSnapshot)
                                    .cpuHistory(history(42, 900)).memoryHistory(history(68, 900))
                                    .swapHistory(swap).networkRxHistory(history(2, 900))
                                    .networkTxHistory(history(1, 900)).gpuHistory(history(12, 900))
                                    .diskIoHistory(history(3.5, 900)).filesystemSeries(filesystems).build(),
                            DashboardViewState.builder().selectedFilesystem(-1).build()));
            writeSnapshot("many-filesystems", size, (graphics, terminalSize) ->
                    DashboardOverviewRenderer.draw(graphics, terminalSize,
                            TelemetryView.builder(snapshot)
                                    .cpuHistory(history(42, 900)).memoryHistory(history(68, 900))
                                    .swapHistory(swap).networkRxHistory(history(2, 900))
                                    .networkTxHistory(history(1, 900)).gpuHistory(history(12, 900))
                                    .diskIoHistory(history(3.5, 900)).filesystemSeries(filesystems).build(),
                            DashboardViewState.builder().selectedCard(6).selectedFilesystem(-1).build()));
        }
        TerminalSize wide = new TerminalSize(120, 35);
        TelemetryView richFsView = TelemetryView.builder(snapshot)
                .cpuHistory(history(42, 900)).memoryHistory(history(68, 900))
                .swapHistory(swap).networkRxHistory(history(2, 900))
                .networkTxHistory(history(1, 900)).gpuHistory(history(12, 900))
                .diskIoHistory(history(3.5, 900)).filesystemSeries(filesystems).build();
        writeSnapshot("other-disks-detail", wide, (graphics, terminalSize) ->
                DashboardOverviewRenderer.draw(graphics, terminalSize, richFsView,
                        DashboardViewState.builder()
                                .selectedCard(6).details(true).cursor(898).explainer(true).build()));
        writeSnapshot("network-detail", wide, (graphics, terminalSize) ->
                DashboardOverviewRenderer.draw(graphics, terminalSize, richFsView,
                        DashboardViewState.builder()
                                .selectedCard(2).details(true).cursor(898).explainer(true)
                                .selectedFilesystem(-1).build()));

        String two = Files.readString(Path.of("target", "ui-snapshots", "two-filesystems-120x35.txt"));
        assertTrue(two.contains("/ · ▲ 1.2 MB/s") && two.contains("/home · ▲ 2.4 MB/s"));
        assertTrue(two.contains("▼ 0.8 MB/s") && two.contains("▼ 0.4 MB/s"));
        assertTrue(two.contains("120/480G") && two.contains("210/720G"));
        assertFalse(two.contains("more ›"));
        String many = Files.readString(Path.of("target", "ui-snapshots", "many-filesystems-120x35.txt"));
        assertTrue(many.contains("+1 more"));
        String other = Files.readString(Path.of("target", "ui-snapshots", "other-disks-detail-120x35.txt"));
        assertTrue(other.contains("Other disks  ·  /media/usb"));
        String network = Files.readString(Path.of("target", "ui-snapshots", "network-detail-120x35.txt"));
        assertTrue(network.contains("Down  ") && network.contains("Up  "));
        assertTrue(network.contains(" Mbps"));
        assertTrue(network.contains("▲ up   ▼ down"));
    }

    @Test
    void keepsSingleDiskTotalCardWhenNoFilesystemsExist() throws IOException {
        TerminalSize size = new TerminalSize(120, 35);
        writeSnapshot("disk-total-fallback", size, (graphics, terminalSize) ->
                DashboardOverviewRenderer.draw(graphics, terminalSize,
                        TelemetryView.builder(snapshot())
                                .cpuHistory(history(42, 900)).memoryHistory(history(68, 900))
                                .networkRxHistory(history(54, 900)).gpuHistory(history(12, 900))
                                .diskIoHistory(history(3.5, 900)).build(),
                        DashboardViewState.initial()));
        String text = Files.readString(
                Path.of("target", "ui-snapshots", "disk-total-fallback-120x35.txt"));
        assertTrue(text.contains("Disk I/O"));
        assertEquals(1, occurrences(text, "Disk I/O"));
    }

    private static RDashboardSnapshot snapshot() {
        RCpuSnapshot cpu = new RCpuSnapshot("fixture cpu", "x86_64", 1, 42.0, 54.0,
                List.of(new RCpuSnapshot.Core(0, 42.0, 2_000_000_000L)));
        return new RDashboardSnapshot(Instant.parse("2026-01-01T12:00:00Z"), cpu,
                new RMemorySnapshot(68L * 1024 * 1024 * 1024, 16L * 1024 * 1024 * 1024,
                        1L * 1024 * 1024 * 1024, 0), null, null, List.of(), Map.of(),
                host());
    }

    private static RHostSnapshot host() {
        return new RHostSnapshot("myserver", 12L * 86400 + 4 * 3600);
    }

    private static RDashboardSnapshot snapshotWithFilesystems() {
        List<RDiskSnapshot.Filesystem> filesystems = List.of(
                filesystem("/", "ext4", "/dev/nvme0n1p2", 120, 480, 1.2, 0.8, 12.0),
                filesystem("/home", "ext4", "/dev/nvme0n1p3", 210, 720, 2.4, 0.4, 18.0),
                filesystem("/media/usb", "vfat", "/dev/sda1", 8, 32, 0.1, 0.2, 1.0));
        RDiskSnapshot disk = new RDiskSnapshot(
                List.of(new RDiskSnapshot.Device("nvme0n1", 1_000L * 1024 * 1024 * 1024,
                        3.7 * 1024 * 1024, 1.4 * 1024 * 1024, 10.0, 20.0, 24.0, 0.2, 0.4)),
                filesystems);
        RCpuSnapshot cpu = new RCpuSnapshot("fixture cpu", "x86_64", 1, 42.0, 54.0,
                List.of(new RCpuSnapshot.Core(0, 42.0, 2_000_000_000L)));
        return new RDashboardSnapshot(Instant.parse("2026-01-01T12:00:00Z"), cpu,
                new RMemorySnapshot(68L * 1024 * 1024 * 1024, 16L * 1024 * 1024 * 1024,
                        1L * 1024 * 1024 * 1024, 0), null, disk, List.of(), Map.of(), host());
    }

    private static RDiskSnapshot.Filesystem filesystem(String mountPoint, String type, String source,
            long usedGib, long totalGib, double readMib, double writeMib, double utilization) {
        long total = totalGib * 1024 * 1024 * 1024;
        long used = usedGib * 1024 * 1024 * 1024;
        return new RDiskSnapshot.Filesystem(source, mountPoint, type, total, total - used, used,
                List.of(source.replace("/dev/", "")), readMib * 1024 * 1024,
                writeMib * 1024 * 1024, utilization, 0.2, 0.3);
    }

    private static List<RFilesystemSeries> filesystemSeries(RDashboardSnapshot snapshot) {
        List<RFilesystemSeries> series = new java.util.ArrayList<>();
        for (RDiskSnapshot.Filesystem filesystem : snapshot.disk().filesystems())
            series.add(RFilesystemSeries.from(filesystem,
                    history(filesystem.readBytesPerSecond() / (1024 * 1024), 900),
                    history(filesystem.writeBytesPerSecond() / (1024 * 1024), 900)));
        return List.copyOf(series);
    }

    private static boolean hasBraille(String text) {
        return text.chars().anyMatch(ch -> ch >= 0x2800 && ch <= 0x28FF);
    }

    private static int occurrences(String text, String value) {
        int count = 0;
        int offset = 0;
        int next = text.indexOf(value, offset);
        while (next >= 0) {
            count++;
            offset = next + value.length();
            next = text.indexOf(value, offset);
        }
        return count;
    }

    private static RDashboardSnapshot snapshotWithCores() {
        RCpuSnapshot cpu = new RCpuSnapshot("fixture cpu", "x86_64", 4, 25.0, 54.0,
                List.of(new RCpuSnapshot.Core(0, 10.0, 2_000_000_000L),
                        new RCpuSnapshot.Core(1, 20.0, 2_000_000_000L),
                        new RCpuSnapshot.Core(2, 30.0, 2_000_000_000L),
                        new RCpuSnapshot.Core(3, 40.0, 2_000_000_000L)));
        return new RDashboardSnapshot(Instant.parse("2026-01-01T12:00:00Z"), cpu,
                new RMemorySnapshot(68L * 1024 * 1024 * 1024, 16L * 1024 * 1024 * 1024,
                        1L * 1024 * 1024 * 1024, 0), null, null, List.of(), Map.of(), host());
    }

    private static TimeSeriesBuffer history(double value, int count) {
        TimeSeriesBuffer history = new TimeSeriesBuffer();
        for (int i = 0; i < count; i++)
            history.append(i % 37 == 0 ? Double.NaN : value + (i % 5));
        return history;
    }

    private static void writeSnapshot(String name, TerminalSize size, Drawer drawer) throws IOException {
        DefaultVirtualTerminal terminal = new DefaultVirtualTerminal(size);
        String text;
        try (Screen screen = new TerminalScreen(terminal)) {
            screen.startScreen();
            drawer.draw(screen.newTextGraphics(), size);
            screen.refresh();
            StringBuilder rendered = new StringBuilder();
            for (int row = 0; row < size.getRows(); row++) {
                for (int column = 0; column < size.getColumns(); column++)
                    rendered.append(terminal.getCharacter(column, row).getCharacter());
                rendered.append(System.lineSeparator());
            }
            text = rendered.toString();
        }
        Path directory = Path.of("target", "ui-snapshots");
        Files.createDirectories(directory);
        Files.writeString(directory.resolve(name + "-" + size.getColumns() + "x" + size.getRows() + ".txt"), text);
    }

    @FunctionalInterface
    private interface Drawer {
        void draw(com.googlecode.lanterna.graphics.TextGraphics graphics, TerminalSize size);
    }
}
