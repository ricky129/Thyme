package com.ricky.thyme.feature.dashboard;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.screen.Screen;
import com.googlecode.lanterna.screen.TerminalScreen;
import com.googlecode.lanterna.terminal.virtual.DefaultVirtualTerminal;
import com.ricky.thyme.feature.cpu.RCpuSnapshot;
import com.ricky.thyme.feature.disk.RDiskSnapshot;
import com.ricky.thyme.feature.gpu.RGpuSnapshot;
import com.ricky.thyme.feature.memory.RMemorySnapshot;
import com.ricky.thyme.feature.network.RNetworkSnapshot;
import com.ricky.thyme.feature.telemetry.EventLogBuffer;
import com.ricky.thyme.feature.telemetry.TimeSeriesBuffer;
import java.time.Instant;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DashboardOverviewRendererTest {
    @Test
    void rendersAllSupportedBreakpoints() throws IOException {
        RDashboardSnapshot snapshot = snapshot();
        TimeSeriesBuffer cpu = history(42);
        TimeSeriesBuffer memory = history(68);
        EventLogBuffer events = new EventLogBuffer();
        events.add(new EventLogBuffer.Event(Instant.now(), EventLogBuffer.Severity.WARM, "CPU threshold"));

        for (TerminalSize size : List.of(
                new TerminalSize(48, 15), new TerminalSize(80, 24),
                new TerminalSize(120, 35), new TerminalSize(200, 60))) {
            DefaultVirtualTerminal terminal = new DefaultVirtualTerminal(size);
            try (Screen screen = new TerminalScreen(terminal)) {
                screen.startScreen();
                assertDoesNotThrow(() -> DashboardOverviewRenderer.testDraw(screen.newTextGraphics(), size,
                        snapshot, cpu, memory, events, null));
                screen.refresh();
                String text = terminalText(terminal);
                assertTrue(text.contains("THYME"));
                assertTrue(text.contains("CPU"));
                assertTrue(text.contains("RAM"));
                assertTrue(text.contains("Network"));
                assertFalse(text.contains("Temp ·"));
                assertTrue(text.contains("54°C"), "CPU tile must show the temperature counter");
                assertTrue(text.contains("GPU"));
                assertTrue(text.contains("Disk I/O"));
            }
        }
    }

    @Test
    void computesNonOverlappingCollageTilesAndHitTestingAcrossBreakpoints() {
        for (int cardCount : List.of(5, 6, 7)) {
            for (TerminalSize size : List.of(
                    new TerminalSize(48, 15), new TerminalSize(80, 24),
                    new TerminalSize(120, 35), new TerminalSize(200, 60))) {
                List<DashboardOverviewRenderer.TileRect> tiles =
                        DashboardOverviewRenderer.computeTiles(size, cardCount);
                assertEquals(cardCount, tiles.size());
                for (int i = 0; i < tiles.size(); i++) {
                    DashboardOverviewRenderer.TileRect tile = tiles.get(i);
                    assertEquals(i, tile.cardIndex());
                    assertTrue(tile.x() >= 0 && tile.y() >= 2);
                    assertTrue(tile.width() >= 8);
                    assertTrue(tile.x() + tile.width() <= size.getColumns());
                    assertTrue(tile.y() + tile.height() <= size.getRows() - 1);
                    assertEquals(i, DashboardOverviewRenderer.hitTestTile(
                            size, cardCount, tile.x(), tile.y()));
                    assertEquals(i, DashboardOverviewRenderer.hitTestTile(size, cardCount,
                            tile.x() + tile.width() - 1, tile.y() + tile.height() - 1));
                    for (int j = i + 1; j < tiles.size(); j++) {
                        DashboardOverviewRenderer.TileRect other = tiles.get(j);
                        boolean separated = tile.x() + tile.width() <= other.x()
                                || other.x() + other.width() <= tile.x()
                                || tile.y() + tile.height() <= other.y()
                                || other.y() + other.height() <= tile.y();
                        assertTrue(separated, "tiles " + i + " and " + j + " must not overlap at "
                                + size + " with " + cardCount + " cards");
                    }
                }
                assertEquals(-1, DashboardOverviewRenderer.hitTestTile(size, cardCount, 0, 0));
                assertEquals(-1, DashboardOverviewRenderer.hitTestTile(
                        size, cardCount, 0, size.getRows() - 1));
            }
        }
    }

    @Test
    void showsTheCpuTemperatureInBothCpuDrillInModes() throws IOException {
        TerminalSize size = new TerminalSize(120, 35);
        for (boolean perCore : List.of(false, true)) {
            DefaultVirtualTerminal terminal = new DefaultVirtualTerminal(size);
            try (Screen screen = new TerminalScreen(terminal)) {
                screen.startScreen();
                DashboardOverviewRenderer.testDraw(screen.newTextGraphics(), size, snapshot(),
                        history(42), history(68), new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                        new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                        new EventLogBuffer(), null, 0, true,
                        TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1, perCore, false,
                        List.of(history(10)), 0, new int[]{-1});
                screen.refresh();
                assertTrue(terminalText(terminal).contains("Temp  54°C"),
                        "per-core=" + perCore);
            }
        }
    }

    @Test
    void explainsUnsupportedTerminalSize() throws IOException {
        TerminalSize size = new TerminalSize(47, 14);
        DefaultVirtualTerminal terminal = new DefaultVirtualTerminal(size);
        try (Screen screen = new TerminalScreen(terminal)) {
            screen.startScreen();
            DashboardOverviewRenderer.testDraw(screen.newTextGraphics(), size, null,
                    new TimeSeriesBuffer(), new TimeSeriesBuffer(), new EventLogBuffer(), null);
            screen.refresh();
            assertTrue(terminalText(terminal).contains("at least 48x15"));
        }
    }

    @Test
    void doesNotUseCpuHistoryForMetricsWithoutTheirOwnHistory() throws IOException {
        TerminalSize size = new TerminalSize(120, 35);
        DefaultVirtualTerminal terminal = new DefaultVirtualTerminal(size);
        try (Screen screen = new TerminalScreen(terminal)) {
            screen.startScreen();
            DashboardOverviewRenderer.testDraw(screen.newTextGraphics(), size, snapshot(), history(42),
                    history(68), null, null, null, new EventLogBuffer(), null, 4, true);
            screen.refresh();
            assertTrue(terminalText(terminal).contains("history unavailable for this metric"));
        }
    }

    @Test
    void rendersOneActiveRangeAndExplainsTheCpuSelector() throws IOException {
        TerminalSize size = new TerminalSize(120, 35);
        DefaultVirtualTerminal terminal = new DefaultVirtualTerminal(size);
        try (Screen screen = new TerminalScreen(terminal)) {
            screen.startScreen();
            DashboardOverviewRenderer.testDraw(screen.newTextGraphics(), size, snapshot(), history(42),
                    history(68), history(54), new TimeSeriesBuffer(), history(3),
                    new EventLogBuffer(), null, 0, true,
                    com.ricky.thyme.feature.telemetry.TimeSeriesBuffer.Range.ONE_HOUR,
                    -1, false, true);
            screen.refresh();
            String text = terminalText(terminal);
            assertEquals(1, occurrences(text, "[1H]"));
            assertTrue(text.contains("CPU: [Total]  Per-core  (Tab)"));
        }
    }

    @Test
    void keepsZeroToHundredScaleOnBothOverviewTilesAndDetail() throws IOException {
        TerminalSize size = new TerminalSize(120, 35);
        RCpuSnapshot lowCpu = new RCpuSnapshot("test cpu", "x86_64", 1, 5.0, 54.0,
                List.of(new RCpuSnapshot.Core(0, 5.0, 2_000_000_000L)));
        RDashboardSnapshot lowSnapshot = new RDashboardSnapshot(Instant.now(), lowCpu,
                new RMemorySnapshot(100, 5, 0, 0), null, null, List.of(), Map.of());
        TimeSeriesBuffer lowHistory = history(5);

        DefaultVirtualTerminal overviewTerminal = new DefaultVirtualTerminal(size);
        try (Screen screen = new TerminalScreen(overviewTerminal)) {
            screen.startScreen();
            DashboardOverviewRenderer.testDraw(screen.newTextGraphics(), size, lowSnapshot,
                    lowHistory, lowHistory, new EventLogBuffer(), null, 0, false);
            screen.refresh();
            String overviewText = terminalText(overviewTerminal);
            assertTrue(overviewText.contains("100%"));
            assertTrue(overviewText.contains("50%"));
        }

        DefaultVirtualTerminal detailTerminal = new DefaultVirtualTerminal(size);
        try (Screen screen = new TerminalScreen(detailTerminal)) {
            screen.startScreen();
            DashboardOverviewRenderer.testDraw(screen.newTextGraphics(), size, lowSnapshot,
                    lowHistory, lowHistory, new EventLogBuffer(), null, 0, true);
            screen.refresh();
            String detailText = terminalText(detailTerminal);
            assertTrue(detailText.contains("100%"));
            assertTrue(detailText.contains("50%"));
            assertFalse(detailText.contains("10%"));
        }
    }

    @Test
    void rendersVariantACpuGpuAndRamDetailsOnHomepageAndDrillIns() throws IOException {
        RCpuSnapshot cpu = new RCpuSnapshot(
                "Intel(R) Core(TM) i3-9100F CPU @ 3.60GHz", "amd64", 4, 8.0, 26.0,
                List.of(
                        new RCpuSnapshot.Core(0, 11.0, 2_400_000_000L, 25.0),
                        new RCpuSnapshot.Core(1, 8.0, 2_600_000_000L, 26.0),
                        new RCpuSnapshot.Core(2, 5.0, 2_200_000_000L, 26.0),
                        new RCpuSnapshot.Core(3, 8.0, 2_500_000_000L, 26.0)),
                7.13,
                new RCpuSnapshot.LoadAverage(0.39, 0.63, 0.61));
        RMemorySnapshot memory = new RMemorySnapshot(
                16L * 1024 * 1024 * 1024,
                11L * 1024 * 1024 * 1024,
                4L * 1024 * 1024 * 1024,
                512L * 1024 * 1024);
        RGpuSnapshot gpu = new RGpuSnapshot(
                "NVIDIA", "GP107 [GeForce GTX 1050]", "0000:01:00.0", 12.0,
                2L * 1024 * 1024 * 1024, 159L * 1024 * 1024, 24.0, 28.4, 75.0, 139L, 405L,
                18.0, 14.0, 6.0, 244L * 1024, 585L * 1024);
        RDashboardSnapshot rich = new RDashboardSnapshot(
                Instant.now(), cpu, memory, List.of(gpu),
                null, List.of(), Map.of());
        List<TimeSeriesBuffer> coreHistories = List.of(history(11), history(8), history(5), history(8));
        RGpuSeries gpuSeries = new RGpuSeries(
                history(12), history(8), history(14), history(6), history(244), history(585));

        TerminalSize size = new TerminalSize(120, 35);
        DefaultVirtualTerminal terminal = new DefaultVirtualTerminal(size);
        try (Screen screen = new TerminalScreen(terminal)) {
            screen.startScreen();
            DashboardOverviewRenderer.draw(screen.newTextGraphics(), size, rich,
                    history(8), history(69), history(12), new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                    gpuSeries, new TimeSeriesBuffer(), new EventLogBuffer(), null, 0, false,
                    TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1, false, false,
                    coreHistories, 0, new int[]{-1, -1, -1, -1}, List.of(), false, false, "", -1,
                    false, false, 0);
            screen.refresh();
            String text = terminalText(terminal);
            // CPU total-mode homepage details
            assertTrue(text.contains("2.6 GHz"), "CPU tile must show highest current frequency");
            assertFalse(text.contains("2.4 GHz") || text.contains("2.2 GHz") || text.contains("2.5 GHz"),
                    "Homepage CPU tile must show total mode, not per-core frequencies");
            assertFalse(text.contains("C0") || text.contains("C3"), "Homepage CPU tile must not show per-core stats");
            assertFalse(text.contains("Load avg:"), "Homepage CPU tile must not show per-core load average footer");
            assertFalse(text.contains("Core 0"), "Homepage CPU must not show Core 0");
            // RAM single-row title (no interior Avail/Swap row on homepage)
            assertTrue(text.contains("11.0/16.0 GiB"), "RAM tile must show used/total GiB in title");
            assertFalse(text.contains("Avail") || text.contains("Swap"),
                    "Homepage RAM tile must stay single-row without Avail/Swap");
            // GPU single-row title (no interior VRAM row, no ENC/DEC or PCIe TX/RX on homepage)
            assertTrue(text.contains("GeForce GTX 1050"), "GPU tile must show bracketed marketing name");
            assertFalse(text.contains("GP107 ["), "GPU tile should strip raw PCI codename prefix");
            assertTrue(text.contains("139 MHz"), "GPU tile must show core clock");
            assertFalse(text.contains("VRAM"), "Homepage GPU tile must omit VRAM label");
            assertFalse(text.contains("405MHz"), "Homepage GPU tile must omit VRAM frequency");
            assertFalse(text.contains("ENC") || text.contains("DEC"), "Homepage GPU tile must stay clean without ENC/DEC");
            assertFalse(text.contains("KiB/s") || text.contains(" RX "), "Homepage GPU tile must stay clean without PCIe TX/RX");
        }

        // Rich multi-panel GPU drill-in
        DefaultVirtualTerminal gpuDetail = new DefaultVirtualTerminal(size);
        try (Screen screen = new TerminalScreen(gpuDetail)) {
            screen.startScreen();
            DashboardOverviewRenderer.draw(screen.newTextGraphics(), size, rich,
                    history(8), history(69), history(12), new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                    gpuSeries, new TimeSeriesBuffer(), new EventLogBuffer(), null, 3, true,
                    TimeSeriesBuffer.Range.FIFTEEN_MINUTES, 0, false, false,
                    coreHistories, 0, new int[]{-1, -1, -1, -1}, List.of(), false, false, "", -1,
                    false, false, 0);
            screen.refresh();
            String text = terminalText(gpuDetail);
            assertTrue(text.contains("GeForce GTX 1050"));
            assertTrue(text.contains("Video Engines & Clocks"), "GPU drill-in must show engines/clocks panel");
            assertTrue(text.contains("VRAM & PCIe"), "GPU drill-in must show VRAM/PCIe panel");
            assertTrue(text.contains("● gpu") && text.contains("○ vram"), "GPU drill-in must chart both GPU and VRAM");
            assertTrue(text.contains("139 MHz") && text.contains("405 MHz"));
            assertTrue(text.contains("PCIe TX") && text.contains("PCIe RX"));
            assertTrue(text.contains("▸ cursor GPU"), "GPU drill-in must show cursor readout");
        }
    }

    @Test
    void computesEventsRectAndRendersFocusedSidebarAndExpandedEventsOverlay() throws IOException {
        assertEquals(null, DashboardOverviewRenderer.computeEventsRect(new TerminalSize(80, 24)));
        TerminalSize wide = new TerminalSize(120, 35);
        DashboardOverviewRenderer.EventsRect rect = DashboardOverviewRenderer.computeEventsRect(wide);
        assertTrue(rect != null && rect.width() >= 22 && rect.width() <= 26 && rect.height() >= 10);
        assertTrue(DashboardOverviewRenderer.hitTestEvents(wide, rect.x() + 1, rect.y() + 1));
        assertFalse(DashboardOverviewRenderer.hitTestEvents(wide, 1, 3));

        EventLogBuffer events = new EventLogBuffer();
        events.add(new EventLogBuffer.Event(Instant.parse("2026-01-01T12:00:00Z"),
                EventLogBuffer.Severity.GOOD, "Service docker.service recovered"));
        events.add(new EventLogBuffer.Event(Instant.parse("2026-01-01T12:05:00Z"),
                EventLogBuffer.Severity.CRITICAL,
                "Service postgresql@16.service failed with a very long diagnostic message that wraps across multiple lines inside the events drill-in overlay"));

        DefaultVirtualTerminal focusedTerm = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(focusedTerm)) {
            screen.startScreen();
            DashboardOverviewRenderer.draw(screen.newTextGraphics(), wide, snapshot(),
                    history(42), history(68), new TimeSeriesBuffer(),
                    new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                    new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                    events, null, 0, false, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                    false, false, List.of(), 0, new int[0], List.of(), false, false, "", -1,
                    true, false, 0);
            screen.refresh();
            String focusedText = terminalText(focusedTerm);
            assertTrue(focusedText.contains("▸ Failed events"));
            assertTrue(focusedText.contains("postgresql@16"), "Slim sidebar must show compact event name");
            assertFalse(focusedText.contains("12:05:00"), "Slim sidebar should omit timestamp clutter");
        }

        DefaultVirtualTerminal overlayTerm = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(overlayTerm)) {
            screen.startScreen();
            DashboardOverviewRenderer.draw(screen.newTextGraphics(), wide, snapshot(),
                    history(42), history(68), new TimeSeriesBuffer(),
                    new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                    new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                    events, null, 0, false, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                    false, false, List.of(), 0, new int[0], List.of(), false, false, "", -1,
                    true, true, 0);
            screen.refresh();
            String text = terminalText(overlayTerm);
            assertTrue(text.contains("Events  ·  Esc close"));
            assertTrue(text.contains("1 critical"));
            assertTrue(text.contains("1 good"));
            assertTrue(text.contains("› "));
            assertTrue(text.contains("multiple lines inside the events drill-in overlay"));
        }
    }

    @Test
    void rendersPerCoreFrequenciesOnHomepageAndPerCoreDrillIn() throws IOException {
        RCpuSnapshot cpu = new RCpuSnapshot(
                "Intel(R) Core(TM) i3-9100F CPU @ 3.60GHz", "amd64", 4, 8.0, 26.0,
                List.of(
                        new RCpuSnapshot.Core(0, 11.0, 2_400_000_000L, 25.0),
                        new RCpuSnapshot.Core(1, 8.0, 2_600_000_000L, 26.0),
                        new RCpuSnapshot.Core(2, 5.0, 2_200_000_000L, 26.0),
                        new RCpuSnapshot.Core(3, 8.0, 2_500_000_000L, 26.0)),
                7.13,
                new RCpuSnapshot.LoadAverage(0.39, 0.63, 0.61));
        RDashboardSnapshot snap = new RDashboardSnapshot(Instant.now(), cpu,
                new RMemorySnapshot(16L * 1024 * 1024 * 1024, 11L * 1024 * 1024 * 1024, 0, 0),
                null, null, List.of(), Map.of());
        List<TimeSeriesBuffer> coreHistories = List.of(history(11), history(8), history(5), history(8));

        // Compact homepage (80x24) shows total CPU mode, not per-core frequencies
        TerminalSize compactHome = new TerminalSize(80, 24);
        DefaultVirtualTerminal homeTerm = new DefaultVirtualTerminal(compactHome);
        try (Screen screen = new TerminalScreen(homeTerm)) {
            screen.startScreen();
            DashboardOverviewRenderer.draw(screen.newTextGraphics(), compactHome, snap,
                    history(8), history(69), new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                    new TimeSeriesBuffer(), RGpuSeries.empty(), new TimeSeriesBuffer(),
                    new EventLogBuffer(), null, 0, false, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                    false, false, coreHistories, 0, new int[]{-1, -1, -1, -1}, List.of(), false,
                    false, "", -1, false, false, 0);
            screen.refresh();
            String text = terminalText(homeTerm);
            assertTrue(text.contains("CPU") && text.contains("2.6 GHz"),
                    "Compact homepage CPU tile must show total CPU header");
            assertFalse(text.contains("C0") || text.contains("2.4G")
                    || text.contains("2.2G") || text.contains("2.5G"),
                    "Compact homepage CPU tile must show total mode, not per-core frequencies");
        }

        // Per-core drill-in at 120x35 (full LineChart branch)
        TerminalSize wide = new TerminalSize(120, 35);
        DefaultVirtualTerminal drillTerm = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(drillTerm)) {
            screen.startScreen();
            DashboardOverviewRenderer.draw(screen.newTextGraphics(), wide, snap,
                    history(8), history(69), new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                    new TimeSeriesBuffer(), RGpuSeries.empty(), new TimeSeriesBuffer(),
                    new EventLogBuffer(), null, 0, true, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                    true, false, coreHistories, 2, new int[]{-1, -1, -1, -1}, List.of(), false,
                    false, "", -1, false, false, 0);
            screen.refresh();
            String text = terminalText(drillTerm);
            assertTrue(text.contains("2.4 GHz") && text.contains("2.6 GHz")
                    && text.contains("2.2 GHz") && text.contains("2.5 GHz"),
                    "Per-core drill-in must show each core's frequency");
            assertTrue(text.contains("active core 2 (2.2 GHz)"),
                    "Per-core drill-in summary must show active core frequency");
        }

        // Per-core drill-in at compact heights (Panel+Sparkline and 1-row fallback branches)
        for (TerminalSize compactSize : List.of(new TerminalSize(80, 24), new TerminalSize(80, 16))) {
            DefaultVirtualTerminal compactDrill = new DefaultVirtualTerminal(compactSize);
            try (Screen screen = new TerminalScreen(compactDrill)) {
                screen.startScreen();
                assertDoesNotThrow(() -> DashboardOverviewRenderer.draw(screen.newTextGraphics(), compactSize, snap,
                        history(8), history(69), new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                        new TimeSeriesBuffer(), RGpuSeries.empty(), new TimeSeriesBuffer(),
                        new EventLogBuffer(), null, 0, true, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                        true, false, coreHistories, 1, new int[]{-1, -1, -1, -1}, List.of(), false,
                        false, "", -1, false, false, 0));
                screen.refresh();
                String text = terminalText(compactDrill);
                assertTrue(text.contains("2.4 GHz") || text.contains("2.4G"),
                        "Compact per-core drill-in at " + compactSize + " must show per-core frequency");
            }
        }

        // Missing per-core frequencies must not render 0 MHz or n/a on core labels
        RCpuSnapshot noFreqCpu = new RCpuSnapshot("test cpu", "x86_64", 2, 10.0, 40.0,
                List.of(new RCpuSnapshot.Core(0, 10.0, null, 40.0),
                        new RCpuSnapshot.Core(1, 10.0, null, 40.0)));
        RDashboardSnapshot noFreqSnap = new RDashboardSnapshot(Instant.now(), noFreqCpu,
                new RMemorySnapshot(100, 50, 0, 0), null, null, List.of(), Map.of());
        DefaultVirtualTerminal noFreqTerm = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(noFreqTerm)) {
            screen.startScreen();
            DashboardOverviewRenderer.draw(screen.newTextGraphics(), wide, noFreqSnap,
                    history(10), history(50), new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                    new TimeSeriesBuffer(), RGpuSeries.empty(), new TimeSeriesBuffer(),
                    new EventLogBuffer(), null, 0, true, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                    true, false, List.of(history(10), history(10)), 0, new int[]{-1, -1}, List.of(),
                    false, false, "", -1, false, false, 0);
            screen.refresh();
            String text = terminalText(noFreqTerm);
            assertFalse(text.contains("0 MHz"));
            assertFalse(text.contains("active core 0 ("));
        }
    }

    @Test
    void rendersSplitReadWriteDiskStatsAndHandlesMissingDataHonestly() throws IOException {
        long gib = 1024L * 1024 * 1024;
        long mib = 1024L * 1024;
        RDiskSnapshot.Filesystem root = new RDiskSnapshot.Filesystem(
                "/dev/nvme0n1p2", "/", "ext4", 480 * gib, 360 * gib, 120 * gib,
                List.of("nvme0n1p2"), 1.2 * mib, 0.8 * mib, 12.0, 0.2, 0.3);
        RDashboardSnapshot oneDiskSnap = new RDashboardSnapshot(
                Instant.now(), snapshot().cpu(), snapshot().memory(), null,
                new RDiskSnapshot(List.of(), List.of(root)), List.of(), Map.of(), null,
                new RNetworkSnapshot(12_500_000.0, 1_250_000.0, List.of()));
        List<RFilesystemSeries> oneSeries = List.of(
                RFilesystemSeries.from(root, history(1.2), history(0.8)));

        // Wide single-filesystem tile shows split R/W rates, storage badge, avg/pk, latency, and Act %
        TerminalSize wide = new TerminalSize(120, 35);
        DefaultVirtualTerminal wideTerm = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(wideTerm)) {
            screen.startScreen();
            DashboardOverviewRenderer.draw(screen.newTextGraphics(), wide, oneDiskSnap,
                    history(42), history(68), new TimeSeriesBuffer(), history(100.0),
                    history(10.0), RGpuSeries.empty(), new TimeSeriesBuffer(),
                    new EventLogBuffer(), null, 0, false, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                    false, false, List.of(), 0, new int[0], oneSeries, false, false, "", -1,
                    false, false, 0);
            screen.refresh();
            String text = terminalText(wideTerm);
            assertTrue(text.contains("↓ 100 Mbps") && text.contains("↑10.0 Mbps"),
                    "Network tile must convert bytes/s to Mbps");
            assertTrue(text.contains("Disk / · ▲ 1.2 MB/s · ▼ 0.8 MB/s · Lat  0.3ms"),
                    "Wide disk tile must show split R/W with max latency in place of Act %");
            assertTrue(text.contains("120/480G"), "Wide disk tile must show storage badge");
            assertFalse(text.contains("Act "), "Homepage disk tile must not show Act %");
            assertFalse(text.contains("R avg ") || text.contains("W avg "), "Homepage disk tile must not show avg stats");
            assertFalse(text.contains("pk "), "Homepage disk tile must not show peak stats");
        }

        // Compact breakpoints (80x24 and 48x15) render cleanly without exceptions
        for (TerminalSize compact : List.of(new TerminalSize(80, 24), new TerminalSize(48, 15))) {
            DefaultVirtualTerminal compactTerm = new DefaultVirtualTerminal(compact);
            try (Screen screen = new TerminalScreen(compactTerm)) {
                screen.startScreen();
                assertDoesNotThrow(() -> DashboardOverviewRenderer.draw(screen.newTextGraphics(), compact, oneDiskSnap,
                        history(42), history(68), new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                        new TimeSeriesBuffer(), RGpuSeries.empty(), new TimeSeriesBuffer(),
                        new EventLogBuffer(), null, 0, false, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                        false, false, List.of(), 0, new int[0], oneSeries, false, false, "", -1,
                        false, false, 0));
                screen.refresh();
                String text = terminalText(compactTerm);
                assertTrue(text.contains("Disk /"), "Compact disk tile at " + compact + " must keep mount label");
            }
        }

        // Missing read rate with present write rate must show n/a for read, never 0.0M/s
        RDiskSnapshot.Filesystem writeOnly = new RDiskSnapshot.Filesystem(
                "/dev/sda1", "/data", "ext4", 200 * gib, 150 * gib, 50 * gib,
                List.of("sda1"), null, 3.5 * mib, null, null, null);
        RDashboardSnapshot writeOnlySnap = new RDashboardSnapshot(
                Instant.now(), snapshot().cpu(), snapshot().memory(), null,
                new RDiskSnapshot(List.of(), List.of(writeOnly)), List.of(), Map.of());
        List<RFilesystemSeries> writeOnlySeries = List.of(
                RFilesystemSeries.from(writeOnly, new TimeSeriesBuffer(), history(3.5)));
        DefaultVirtualTerminal partialTerm = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(partialTerm)) {
            screen.startScreen();
            DashboardOverviewRenderer.draw(screen.newTextGraphics(), wide, writeOnlySnap,
                    history(42), history(68), new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                    new TimeSeriesBuffer(), RGpuSeries.empty(), new TimeSeriesBuffer(),
                    new EventLogBuffer(), null, 0, false, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                    false, false, List.of(), 0, new int[0], writeOnlySeries, false, false, "", -1,
                    false, false, 0);
            screen.refresh();
            String text = terminalText(partialTerm);
            assertTrue(text.contains("▲n/a") && text.contains("▼ 3.5 MB/s · Lat  0.0ms"),
                    "Missing read rate must render as n/a while write rate renders normally with 0.0ms latency");
            assertFalse(text.contains("▲ 0.0 MB/s"), "Missing read rate must never render as 0.0 MB/s");
        }

        // Missing both read and write with empty histories must show n/a and no I/O data
        RDiskSnapshot.Filesystem noIo = new RDiskSnapshot.Filesystem(
                "/dev/sdb1", "/empty", "ext4", 200 * gib, 150 * gib, 50 * gib);
        RDashboardSnapshot noIoSnap = new RDashboardSnapshot(
                Instant.now(), snapshot().cpu(), snapshot().memory(), null,
                new RDiskSnapshot(List.of(), List.of(noIo)), List.of(), Map.of());
        List<RFilesystemSeries> noIoSeries = List.of(
                RFilesystemSeries.from(noIo, new TimeSeriesBuffer(), new TimeSeriesBuffer()));
        DefaultVirtualTerminal noIoTerm = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(noIoTerm)) {
            screen.startScreen();
            DashboardOverviewRenderer.draw(screen.newTextGraphics(), wide, noIoSnap,
                    history(42), history(68), new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                    new TimeSeriesBuffer(), RGpuSeries.empty(), new TimeSeriesBuffer(),
                    new EventLogBuffer(), null, 0, false, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                    false, false, List.of(), 0, new int[0], noIoSeries, false, false, "", -1,
                    false, false, 0);
            screen.refresh();
            String text = terminalText(noIoTerm);
            assertTrue(text.contains("Disk /empty · n/a"));
            assertTrue(text.contains("no I/O data"));
        }
    }

    @Test
    void promotesGbpsAndGbPerSecondInLiveCounters() throws IOException {
        TerminalSize wide = new TerminalSize(120, 35);
        long gib = 1024L * 1024 * 1024;
        double mib = 1024.0 * 1024.0;
        RNetworkSnapshot network = new RNetworkSnapshot(
                125_000_000.0, 250_000_000.0,
                List.of(new RNetworkSnapshot.Interface("eth0", 125_000_000.0, 250_000_000.0)));
        RDiskSnapshot.Filesystem rootFs = new RDiskSnapshot.Filesystem(
                "/dev/nvme0n1p1", "/", "ext4", 100 * gib, 50 * gib, 50 * gib,
                List.of("nvme0n1"), 1500.0 * mib, 500.0 * mib, null, null, 1.0);
        RDiskSnapshot disk = new RDiskSnapshot(List.of(), List.of(rootFs));
        RDashboardSnapshot snap = new RDashboardSnapshot(Instant.now(),
                snapshot().cpu(), snapshot().memory(), null, disk, List.of(), Map.of(), null, network);
        List<RFilesystemSeries> fsSeries = List.of(
                RFilesystemSeries.from(rootFs, history(1500.0), history(500.0)));

        DefaultVirtualTerminal term = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(term)) {
            screen.startScreen();
            DashboardOverviewRenderer.draw(screen.newTextGraphics(), wide, snap,
                    history(20), history(50), new TimeSeriesBuffer(),
                    history(1000.0), history(2000.0), RGpuSeries.empty(), history(1500.0),
                    new EventLogBuffer(), null, 0, false, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                    false, false, List.of(), 0, new int[0], fsSeries,
                    DashboardOverviewRenderer.FilesystemIoMode.BOTH, false, "", -1, false, false, 0);
            screen.refresh();
            String text = terminalText(term);
            assertTrue(text.contains("1.0 Gbps"), "125 MB/s network must display as 1.0 Gbps");
            assertTrue(text.contains("2.0 Gbps"), "250 MB/s network must display as 2.0 Gbps");
            assertTrue(text.contains("1.5 GB/s"), "1500 MB/s disk read must display as 1.5 GB/s");
            assertFalse(text.contains("kMbps") || text.contains("kMB/s"));
        }
    }

    @Test
    void usesPredefinedScaleLaddersForNetworkAndDisks() throws IOException {
        assertEquals(10.0, DashboardOverviewRenderer.networkScaleOver(new double[]{0.0, 0.4}, null, 10));
        assertEquals(10.0, DashboardOverviewRenderer.networkScaleOver(new double[]{10.0}, null, 10));
        assertEquals(20.0, DashboardOverviewRenderer.networkScaleOver(new double[]{10.1}, null, 10));
        assertEquals(40.0, DashboardOverviewRenderer.networkScaleOver(new double[]{25.0}, null, 10));
        assertEquals(100.0, DashboardOverviewRenderer.networkScaleOver(new double[]{100.0}, null, 10));
        assertEquals(200.0, DashboardOverviewRenderer.networkScaleOver(new double[]{112.0}, null, 10));
        assertEquals(400.0, DashboardOverviewRenderer.networkScaleOver(new double[]{250.0}, null, 10));
        assertEquals(1_000.0, DashboardOverviewRenderer.networkScaleOver(new double[]{999.7}, null, 10));
        assertEquals(1_000.0, DashboardOverviewRenderer.networkScaleOver(new double[]{1_000.0}, null, 10));
        assertEquals(2_000.0, DashboardOverviewRenderer.networkScaleOver(new double[]{1_000.1}, null, 10));
        assertEquals(4_000.0, DashboardOverviewRenderer.networkScaleOver(new double[]{2_500.0}, null, 10));
        assertEquals(10_000.0, DashboardOverviewRenderer.networkScaleOver(new double[]{4_500.0}, null, 10));
        assertEquals(1_000.0, DashboardOverviewRenderer.networkScaleOver(
                new double[]{5.0}, new double[]{999.7}, 10));

        assertEquals(10.0, DashboardOverviewRenderer.diskScaleOver(new double[]{0.0, 0.4}, 10));
        assertEquals(10.0, DashboardOverviewRenderer.diskScaleOver(new double[]{10.0}, 10));
        assertEquals(20.0, DashboardOverviewRenderer.diskScaleOver(new double[]{10.1}, 10));
        assertEquals(200.0, DashboardOverviewRenderer.diskScaleOver(new double[]{112.0}, 10));
        assertEquals(400.0, DashboardOverviewRenderer.diskScaleOver(new double[]{250.0}, 10));
        assertEquals(1_000.0, DashboardOverviewRenderer.diskScaleOver(new double[]{999.7}, 10));
        assertEquals(2_000.0, DashboardOverviewRenderer.diskScaleOver(new double[]{1_000.1}, 10));
        assertEquals(4_000.0, DashboardOverviewRenderer.diskScaleOver(new double[]{2_500.0}, 10));
        assertEquals(8_000.0, DashboardOverviewRenderer.diskScaleOver(new double[]{4_500.0}, 10));

        // Network drill-in with 999.7 Mbps peak must stay on 1 Gbps scale with clean quarter ticks
        TerminalSize wide = new TerminalSize(120, 35);
        RNetworkSnapshot network = new RNetworkSnapshot(
                0.0, 0.0, List.of(new RNetworkSnapshot.Interface("br0", 0.0, 0.0)));
        RDashboardSnapshot snap = new RDashboardSnapshot(Instant.now(),
                snapshot().cpu(), snapshot().memory(), null, null, List.of(), Map.of(), null, network);
        DefaultVirtualTerminal term = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(term)) {
            screen.startScreen();
            DashboardOverviewRenderer.draw(screen.newTextGraphics(), wide, snap,
                    history(20), history(50), new TimeSeriesBuffer(),
                    history(999.7), history(0.0), RGpuSeries.empty(), new TimeSeriesBuffer(),
                    new EventLogBuffer(), null, 2, true, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                    false, false, List.of(), 0, new int[0], List.of(),
                    DashboardOverviewRenderer.FilesystemIoMode.BOTH, false, "", -1, false, false, 0);
            screen.refresh();
            String text = terminalText(term);
            assertTrue(text.contains("1 Gbps"), "999.7 Mbps peak must use 1 Gbps scale");
            assertTrue(text.contains("750 Mbps") && text.contains("500 Mbps")
                    && text.contains("250 Mbps") && text.contains("0 Mbps"),
                    "1 Gbps drill-in must show clean 750/500/250/0 Mbps quarter ticks");
            assertFalse(text.contains("1.5 Gbps") || text.contains("1.1 Gbps"),
                    "999.7 Mbps peak must not jump to 1.5 Gbps");
        }

        // Disk drill-in with 112 MB/s write peak must use 200 MB/s scale with 150/100/50 MB/s ticks
        long gib = 1024L * 1024 * 1024;
        double mib = 1024.0 * 1024.0;
        RDiskSnapshot.Filesystem rootFs = new RDiskSnapshot.Filesystem(
                "/dev/nvme0n1p2", "/", "ext4", 232 * gib, 154 * gib, 78 * gib,
                List.of("nvme0n1p2"), 0.0, 112.0 * mib, null, null, 11.0);
        RDashboardSnapshot diskSnap = new RDashboardSnapshot(Instant.now(),
                snapshot().cpu(), snapshot().memory(), null,
                new RDiskSnapshot(List.of(), List.of(rootFs)), List.of(), Map.of(), null, null);
        List<RFilesystemSeries> fsSeries = List.of(
                RFilesystemSeries.from(rootFs, history(0.0), history(112.0)));
        DefaultVirtualTerminal diskTerm = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(diskTerm)) {
            screen.startScreen();
            DashboardOverviewRenderer.draw(screen.newTextGraphics(), wide, diskSnap,
                    history(20), history(50), new TimeSeriesBuffer(),
                    new TimeSeriesBuffer(), new TimeSeriesBuffer(), RGpuSeries.empty(), new TimeSeriesBuffer(),
                    new EventLogBuffer(), null, 4, true, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                    false, false, List.of(), 0, new int[0], fsSeries,
                    DashboardOverviewRenderer.FilesystemIoMode.BOTH, false, "", 0, false, false, 0);
            screen.refresh();
            String text = terminalText(diskTerm);
            assertTrue(text.contains("200 MB/s") && text.contains("150 MB/s")
                    && text.contains("100 MB/s") && text.contains("50 MB/s"),
                    "112 MB/s disk drill-in must show round 200/150/100/50 MB/s ticks");
            assertFalse(text.contains("63 MB/s") || text.contains("188 MB/s"),
                    "disk drill-in must never show awkward rounded ticks like 63 or 188 MB/s");
        }
    }

    @Test
    void keepsHomeCounterUnitsPinnedAtFixedColumnsAcrossValueRanges() throws IOException {
        TerminalSize wide = new TerminalSize(120, 35);
        long gib = 1024L * 1024 * 1024;
        double mib = 1024.0 * 1024.0;
        double[][] cases = {
            // {cpuPct, cpuTemp, watts, netRxBytes, netTxBytes, diskReadMib, diskWriteMib, readLat, writeLat, actPct}
            {5.0, 35.0, 7.13, 0.0, 62_500.0, 0.0, 0.4, 0.0, 0.1, 0.0},
            {42.0, 54.0, 12.34, 1_537_500.0, 12_500_000.0, 12.3, 45.6, 12.3, 15.0, 42.0},
            {100.0, 85.0, 105.0, 18_750_000.0, 125_000_000.0, 150.0, 1500.0, 100.0, 50.0, 100.0}
        };

        int netRxUnitCol = -1;
        int netTxUnitCol = -1;
        int diskReadUnitCol = -1;
        int diskWriteUnitCol = -1;
        int diskLatCol = -1;
        int diskLatMsCol = -1;
        int cpuTempUnitCol = -1;

        for (double[] c : cases) {
            RCpuSnapshot cpu = new RCpuSnapshot(
                    "Intel(R) Core(TM) i3-9100F CPU @ 3.60GHz", "amd64", 2, c[0], c[1],
                    List.of(new RCpuSnapshot.Core(0, c[0], 2_400_000_000L, c[1]),
                            new RCpuSnapshot.Core(1, c[0], 2_400_000_000L, c[1])),
                    c[2], new RCpuSnapshot.LoadAverage(0.39, 0.63, 0.61));
            RDiskSnapshot.Filesystem root = new RDiskSnapshot.Filesystem(
                    "/dev/nvme0n1p2", "/", "ext4", 480 * gib, 360 * gib, 120 * gib,
                    List.of("nvme0n1p2"), c[5] * mib, c[6] * mib, c[9], c[7], c[8]);
            RNetworkSnapshot net = new RNetworkSnapshot(c[3], c[4], List.of());
            RDashboardSnapshot snap = new RDashboardSnapshot(
                    Instant.now(), cpu,
                    new RMemorySnapshot(16 * gib, 8 * gib, 0, 0),
                    null, new RDiskSnapshot(List.of(), List.of(root)),
                    List.of(), Map.of(), null, net);
            List<RFilesystemSeries> fsSeries = List.of(
                    RFilesystemSeries.from(root, history(c[5]), history(c[6])));

            DefaultVirtualTerminal term = new DefaultVirtualTerminal(wide);
            try (Screen screen = new TerminalScreen(term)) {
                screen.startScreen();
                DashboardOverviewRenderer.draw(screen.newTextGraphics(), wide, snap,
                        history(c[0]), history(50), new TimeSeriesBuffer(),
                        history(c[3] * 8 / 1_000_000.0), history(c[4] * 8 / 1_000_000.0),
                        RGpuSeries.empty(), history(c[5] + c[6]),
                        new EventLogBuffer(), null, 0, false, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                        false, false, List.of(history(c[0]), history(c[0])), 0, new int[]{-1, -1},
                        fsSeries, DashboardOverviewRenderer.FilesystemIoMode.BOTH, false, "", -1,
                        false, false, 0);
                screen.refresh();

                String cpuRow = rowText(term, 2);
                int curCpuTempUnit = cpuRow.indexOf("°C");
                assertTrue(curCpuTempUnit > 0, "CPU title row must contain °C: " + cpuRow);
                if (cpuTempUnitCol < 0)
                    cpuTempUnitCol = curCpuTempUnit;
                else
                    assertEquals(cpuTempUnitCol, curCpuTempUnit, "CPU °C column must stay fixed: " + cpuRow);

                String netRow = findRowContaining(term, "Network");
                int curRxUnit = firstOf(netRow, "Mbps", "Gbps");
                int curTxUnit = lastOf(netRow, "Mbps", "Gbps");
                assertTrue(curRxUnit > 0 && curTxUnit > curRxUnit, "Network row must show RX/TX units: " + netRow);
                if (netRxUnitCol < 0) {
                    netRxUnitCol = curRxUnit;
                    netTxUnitCol = curTxUnit;
                } else {
                    assertEquals(netRxUnitCol, curRxUnit, "Network RX unit must not shift: " + netRow);
                    assertEquals(netTxUnitCol, curTxUnit, "Network TX unit must not shift: " + netRow);
                }

                String diskRow = findRowContaining(term, "Disk /");
                int curReadUnit = firstOf(diskRow, "MB/s", "GB/s");
                int curWriteUnit = lastOf(diskRow, "MB/s", "GB/s");
                int curLat = diskRow.indexOf("Lat");
                int curLatMs = diskRow.indexOf("ms");
                assertTrue(curReadUnit > 0 && curWriteUnit > curReadUnit
                        && curLat > curWriteUnit && curLatMs > curLat,
                        "Disk row must show read/write units and Lat counter: " + diskRow);
                if (diskReadUnitCol < 0) {
                    diskReadUnitCol = curReadUnit;
                    diskWriteUnitCol = curWriteUnit;
                    diskLatCol = curLat;
                    diskLatMsCol = curLatMs;
                } else {
                    assertEquals(diskReadUnitCol, curReadUnit, "Disk read unit must not shift: " + diskRow);
                    assertEquals(diskWriteUnitCol, curWriteUnit, "Disk write unit must not shift: " + diskRow);
                    assertEquals(diskLatCol, curLat, "Disk Lat must not shift: " + diskRow);
                    assertEquals(diskLatMsCol, curLatMs, "Disk Lat ms must not shift: " + diskRow);
                }
            }
        }
    }

    @Test
    void alwaysShowsDiskLatencyAndColorsLatencyAndComponentTemperatures() throws IOException {
        TerminalSize wide = new TerminalSize(158, 38);
        long gib = 1024L * 1024 * 1024;
        double mib = 1024.0 * 1024.0;

        // Idle disk with null latencies must still display ( 0.0ms) in good() color
        RDiskSnapshot.Filesystem idleFs = new RDiskSnapshot.Filesystem(
                "/dev/nvme0n1p2", "/", "ext4", 480 * gib, 360 * gib, 120 * gib,
                List.of("nvme0n1p2"), 0.0, 0.0, 0.0, null, null);
        RCpuSnapshot coolCpu = new RCpuSnapshot(
                "Intel(R) Core(TM) i3-9100F CPU @ 3.60GHz", "amd64", 2, 10.0, 35.0,
                List.of(new RCpuSnapshot.Core(0, 10.0, 2_400_000_000L, 35.0),
                        new RCpuSnapshot.Core(1, 10.0, 2_400_000_000L, 35.0)));
        RGpuSnapshot coolGpu = new RGpuSnapshot(
                "NVIDIA", "GP107 [GeForce GTX 1050]", "0000:01:00.0", 12.0,
                2 * gib, 159 * (long) mib, 35.0, 20.0, 75.0, 139L, 405L,
                10.0, 0.0, 0.0, 0L, 0L);
        RDashboardSnapshot idleSnap = new RDashboardSnapshot(
                Instant.now(), coolCpu, new RMemorySnapshot(16 * gib, 8 * gib, 0, 0),
                List.of(coolGpu), new RDiskSnapshot(List.of(), List.of(idleFs)),
                List.of(), Map.of());
        List<RFilesystemSeries> idleSeries = List.of(
                RFilesystemSeries.from(idleFs, history(0.0), history(0.0)));

        DefaultVirtualTerminal idleTerm = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(idleTerm)) {
            screen.startScreen();
            DashboardOverviewRenderer.draw(screen.newTextGraphics(), wide, idleSnap,
                    history(10), history(50), new TimeSeriesBuffer(),
                    new TimeSeriesBuffer(), new TimeSeriesBuffer(), RGpuSeries.empty(), new TimeSeriesBuffer(),
                    new EventLogBuffer(), null, 0, false, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                    false, false, List.of(history(10), history(10)), 0, new int[]{-1, -1},
                    idleSeries, DashboardOverviewRenderer.FilesystemIoMode.BOTH, false, "", -1,
                    false, false, 0);
            screen.refresh();

            int diskRowIdx = findRowIndexContaining(idleTerm, "Disk /");
            String diskRow = rowText(idleTerm, diskRowIdx);
            assertTrue(diskRow.contains("▲ 0.0 MB/s · ▼ 0.0 MB/s · Lat  0.0ms"),
                    "Idle disk must always display Lat  0.0ms: " + diskRow);
            int firstMs = diskRow.indexOf("0.0ms");
            assertEquals(com.ricky.thyme.ui.Theme.latencyColor(0.0),
                    idleTerm.getCharacter(firstMs, diskRowIdx).getForegroundColor(),
                    "0.0ms latency must use Theme.latencyColor(0.0)");
            int badgeCol = diskRow.indexOf("120/480G");
            assertEquals(com.ricky.thyme.ui.Theme.good(),
                    idleTerm.getCharacter(badgeCol, diskRowIdx).getForegroundColor(),
                    "25% used disk space badge must render in good() color");

            int cpuRowIdx = findRowIndexContaining(idleTerm, "CPU");
            int cpuTempCol = rowText(idleTerm, cpuRowIdx).indexOf("35°C");
            assertEquals(com.ricky.thyme.ui.Theme.temperatureColor(35.0),
                    idleTerm.getCharacter(cpuTempCol, cpuRowIdx).getForegroundColor(),
                    "CPU header temperature must use Theme.temperatureColor");

            int gpuRowIdx = findRowIndexContaining(idleTerm, "GPU");
            String gpuRow = rowText(idleTerm, gpuRowIdx);
            int gpuTempCol = gpuRow.indexOf("35°C");
            assertEquals(com.ricky.thyme.ui.Theme.temperatureColor(35.0),
                    idleTerm.getCharacter(gpuTempCol, gpuRowIdx).getForegroundColor(),
                    "GPU header temperature must use Theme.temperatureColor");

            int vramCol = gpuRow.indexOf("159M/2.0G");
            assertTrue(vramCol > 0, "GPU title row must show inline VRAM usage without 'VRAM' label: " + gpuRow);
            assertFalse(terminalText(idleTerm).contains("VRAM"), "Homepage GPU tile must not show 'VRAM' label");
            assertEquals(com.ricky.thyme.ui.Theme.good(),
                    idleTerm.getCharacter(vramCol, gpuRowIdx).getForegroundColor(),
                    "Low VRAM usage (8%) must render in good() color");
        }

        // High latency (50ms crit), nearly full disk (95% used -> crit), high VRAM (95% -> crit), and hot CPU/GPU (80°C warn, 95°C crit)
        RDiskSnapshot.Filesystem busyFs = new RDiskSnapshot.Filesystem(
                "/dev/nvme0n1p2", "/", "ext4", 480 * gib, 24 * gib, 456 * gib,
                List.of("nvme0n1p2"), 20.0 * mib, 40.0 * mib, 90.0, 15.0, 50.0);
        RCpuSnapshot hotCpu = new RCpuSnapshot(
                "Intel(R) Core(TM) i3-9100F CPU @ 3.60GHz", "amd64", 2, 10.0, 80.0,
                List.of(new RCpuSnapshot.Core(0, 10.0, 2_400_000_000L, 80.0),
                        new RCpuSnapshot.Core(1, 10.0, 2_400_000_000L, 80.0)));
        RGpuSnapshot hotGpu = new RGpuSnapshot(
                "NVIDIA", "GP107 [GeForce GTX 1050]", "0000:01:00.0", 12.0,
                2 * gib, (long) (1.9 * gib), 95.0, 60.0, 75.0, 139L, 405L,
                10.0, 0.0, 0.0, 0L, 0L);
        RDashboardSnapshot hotSnap = new RDashboardSnapshot(
                Instant.now(), hotCpu, new RMemorySnapshot(16 * gib, 8 * gib, 0, 0),
                List.of(hotGpu), new RDiskSnapshot(List.of(), List.of(busyFs)),
                List.of(), Map.of());
        List<RFilesystemSeries> hotSeries = List.of(
                RFilesystemSeries.from(busyFs, history(20.0), history(40.0)));

        DefaultVirtualTerminal hotTerm = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(hotTerm)) {
            screen.startScreen();
            DashboardOverviewRenderer.draw(screen.newTextGraphics(), wide, hotSnap,
                    history(10), history(50), new TimeSeriesBuffer(),
                    new TimeSeriesBuffer(), new TimeSeriesBuffer(), RGpuSeries.empty(), new TimeSeriesBuffer(),
                    new EventLogBuffer(), null, 0, false, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                    false, false, List.of(history(10), history(10)), 0, new int[]{-1, -1},
                    hotSeries, DashboardOverviewRenderer.FilesystemIoMode.BOTH, false, "", -1,
                    false, false, 0);
            screen.refresh();

            int diskRowIdx = findRowIndexContaining(hotTerm, "Disk /");
            String diskRow = rowText(hotTerm, diskRowIdx);
            assertTrue(diskRow.contains("Lat 50.0ms"), "Disk Lat must show max(15.0, 50.0) = 50.0ms: " + diskRow);
            int critLatCol = diskRow.indexOf("50.0ms");
            assertEquals(com.ricky.thyme.ui.Theme.critical(),
                    hotTerm.getCharacter(critLatCol, diskRowIdx).getForegroundColor(),
                    "50.0ms latency must render in critical() color");
            int fullBadgeCol = diskRow.indexOf("456/480G");
            assertEquals(com.ricky.thyme.ui.Theme.critical(),
                    hotTerm.getCharacter(fullBadgeCol, diskRowIdx).getForegroundColor(),
                    "95% used disk space badge must render in critical() color");

            int cpuRowIdx = findRowIndexContaining(hotTerm, "CPU");
            int cpuTempCol = rowText(hotTerm, cpuRowIdx).indexOf("80°C");
            assertEquals(com.ricky.thyme.ui.Theme.warm(),
                    hotTerm.getCharacter(cpuTempCol, cpuRowIdx).getForegroundColor(),
                    "80°C CPU header temperature must render in warm() color");

            int gpuRowIdx = findRowIndexContaining(hotTerm, "GPU");
            String gpuRow = rowText(hotTerm, gpuRowIdx);
            int gpuTempCol = gpuRow.indexOf("95°C");
            assertEquals(com.ricky.thyme.ui.Theme.critical(),
                    hotTerm.getCharacter(gpuTempCol, gpuRowIdx).getForegroundColor(),
                    "95°C GPU header temperature must render in critical() color");

            int hotVramCol = gpuRow.indexOf("1.9G/2.0G");
            assertTrue(hotVramCol > 0, "GPU title row must show inline 1.9G/2.0G: " + gpuRow);
            assertEquals(com.ricky.thyme.ui.Theme.critical(),
                    hotTerm.getCharacter(hotVramCol, gpuRowIdx).getForegroundColor(),
                    "95% VRAM usage must render in critical() color");
        }
    }

    @Test
    void adaptsTileDetailsWithoutClippingCountersAcrossSizes() throws IOException {
        long gib = 1024L * 1024 * 1024;
        long mib = 1024L * 1024;
        RCpuSnapshot cpu = new RCpuSnapshot(
                "Intel(R) Core(TM) i3-9100F CPU @ 3.60GHz", "amd64", 4, 14.0, 28.0,
                List.of(
                        new RCpuSnapshot.Core(0, 16.0, 800_000_000L, 28.0),
                        new RCpuSnapshot.Core(1, 9.0, 800_000_000L, 28.0),
                        new RCpuSnapshot.Core(2, 20.0, 800_000_000L, 28.0),
                        new RCpuSnapshot.Core(3, 10.0, 800_000_000L, 28.0)),
                7.13, new RCpuSnapshot.LoadAverage(0.59, 0.61, 0.56));
        RMemorySnapshot memory = new RMemorySnapshot(
                15L * gib, (long) (7.5 * gib), 4L * gib, 1L * gib);
        RGpuSnapshot gpu = new RGpuSnapshot(
                "NVIDIA", "GP107 [GeForce GTX 1050]", "0000:01:00.0", 0.0,
                2L * gib, 159L * mib, 26.0, 20.0, 75.0, 139L, 405L,
                18.0, 0.0, 0.0, 0L, 0L);
        RDiskSnapshot.Filesystem rootFs = new RDiskSnapshot.Filesystem(
                "/dev/nvme0n1p2", "/", "ext4", 233 * gib, 76 * gib, 157 * gib,
                List.of("nvme0n1p2"), 0.0, 0.0, 0.0, null, null);
        RDiskSnapshot.Filesystem mediaFs = new RDiskSnapshot.Filesystem(
                "/dev/sda1", "/mnt/media_drive", "btrfs", 4608 * gib, 2662 * gib, 1946 * gib,
                List.of("sda1"), 0.0, 0.0, 0.0, null, null);
        RNetworkSnapshot network = new RNetworkSnapshot(0.0, 0.0, List.of());
        RDashboardSnapshot snap = new RDashboardSnapshot(
                Instant.now(), cpu, memory, List.of(gpu),
                new RDiskSnapshot(List.of(), List.of(rootFs, mediaFs)),
                List.of(), Map.of(), null, network);
        List<TimeSeriesBuffer> coreHist = List.of(history(16), history(9), history(20), history(10));
        List<RFilesystemSeries> fsSeries = List.of(
                RFilesystemSeries.from(rootFs, history(0.0), history(0.0)),
                RFilesystemSeries.from(mediaFs, history(0.0), history(0.0)));

        for (TerminalSize size : List.of(
                new TerminalSize(48, 15),
                new TerminalSize(80, 24),
                new TerminalSize(120, 20),
                new TerminalSize(120, 35),
                new TerminalSize(158, 38))) {
            DefaultVirtualTerminal term = new DefaultVirtualTerminal(size);
            try (Screen screen = new TerminalScreen(term)) {
                screen.startScreen();
                DashboardOverviewRenderer.draw(screen.newTextGraphics(), size, snap,
                        history(14), history(50), history(25),
                        history(0.0), history(0.0), RGpuSeries.empty(), history(0.0),
                        new EventLogBuffer(), null, 0, false, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                        false, false, coreHist, 0, new int[]{-1, -1, -1, -1},
                        fsSeries, DashboardOverviewRenderer.FilesystemIoMode.BOTH, false, "", -1,
                        false, false, 0);
                screen.refresh();

                String fullText = terminalText(term);
                assertFalse(fullText.contains("159M/ 2.0G"),
                        "VRAM total must not have leading space after '/' at " + size);
                assertFalse(fullText.contains("VRAM") || fullText.contains("Avail ") || fullText.contains("Swap "),
                        "Homepage RAM and GPU tiles must stay single-row without VRAM/Avail/Swap labels at " + size);
                assertFalse(fullText.contains("ENC") || fullText.contains("KiB/s") || fullText.contains(" RX "),
                        "Homepage GPU tile must stay clean without ENC/DEC or PCIe TX/RX at " + size);
                if (size.getColumns() == 158 && size.getRows() == 38) {
                    String gpuRow = findRowContaining(term, "GPU");
                    assertTrue(gpuRow.contains("159M/2.0G"), "GPU title row must show inline VRAM at 158x38: " + gpuRow);
                    assertFalse(fullText.contains("405MHz"), "Homepage GPU tile must omit VRAM frequency");
                    assertFalse(fullText.contains("159M/2.0G ("), "Homepage GPU tile must omit VRAM percentage");
                    String diskRow = findRowContaining(term, "Disk /");
                    assertEquals(2, occurrences(diskRow, "Lat  0.0ms"),
                            "Both disks including /mnt/media_drive must show Lat at 158x38: " + diskRow);
                    assertTrue(diskRow.contains("1.9/4.5T"),
                            "/mnt/media_drive must keep its storage badge at 158x38: " + diskRow);
                }
            }
        }
    }

    private static String rowText(DefaultVirtualTerminal terminal, int row) {
        StringBuilder sb = new StringBuilder();
        int cols = terminal.getTerminalSize().getColumns();
        for (int c = 0; c < cols; c++)
            sb.append(terminal.getCharacter(c, row).getCharacter());
        return sb.toString();
    }

    private static int findRowIndexContaining(DefaultVirtualTerminal terminal, String needle) {
        int rows = terminal.getTerminalSize().getRows();
        for (int r = 0; r < rows; r++) {
            if (rowText(terminal, r).contains(needle))
                return r;
        }
        return -1;
    }

    private static String findRowContaining(DefaultVirtualTerminal terminal, String needle) {
        int idx = findRowIndexContaining(terminal, needle);
        assertTrue(idx >= 0, "Expected row containing: " + needle);
        return rowText(terminal, idx);
    }

    private static int firstOf(String text, String a, String b) {
        int ia = text.indexOf(a);
        int ib = text.indexOf(b);
        if (ia < 0) return ib;
        if (ib < 0) return ia;
        return Math.min(ia, ib);
    }

    private static int lastOf(String text, String a, String b) {
        return Math.max(text.lastIndexOf(a), text.lastIndexOf(b));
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

    private static RDashboardSnapshot snapshot() {
        RCpuSnapshot cpu = new RCpuSnapshot("test cpu", "x86_64", 1, 42.0, 54.0,
                List.of(new RCpuSnapshot.Core(0, 42.0, 2_000_000_000L)));
        return new RDashboardSnapshot(Instant.now(), cpu, new RMemorySnapshot(100, 68, 0, 0),
                null, null, List.of(), Map.of());
    }

    private static TimeSeriesBuffer history(double value) {
        TimeSeriesBuffer history = new TimeSeriesBuffer();
        history.append(value);
        return history;
    }

    private static String terminalText(DefaultVirtualTerminal terminal) {
        StringBuilder text = new StringBuilder();
        TerminalSize size = terminal.getTerminalSize();
        for (int row = 0; row < size.getRows(); row++) {
            for (int column = 0; column < size.getColumns(); column++)
                text.append(terminal.getCharacter(column, row).getCharacter());
        }
        return text.toString();
    }

    @Test
    void hitTestDrillInControlDetectsRangePillsAndCpuAndDiskModeTabs() {
        TerminalSize size = new TerminalSize(120, 40);
        DashboardOverviewRenderer.OverlayRect rect = DashboardOverviewRenderer.computeOverlayRect(size);
        int innerX = rect.x() + 2;
        int innerW = rect.width() - 4;
        int row = rect.y() + 3;

        ROverviewCard cpuCard = ROverviewCard.CPU;
        assertEquals(new DashboardOverviewRenderer.RangeHit(TimeSeriesBuffer.Range.FIFTEEN_MINUTES),
                DashboardOverviewRenderer.hitTestDrillInControl(size, cpuCard, innerX + 1, row));
        assertEquals(new DashboardOverviewRenderer.RangeHit(TimeSeriesBuffer.Range.ONE_HOUR),
                DashboardOverviewRenderer.hitTestDrillInControl(size, cpuCard, innerX + 7, row));
        assertEquals(new DashboardOverviewRenderer.RangeHit(TimeSeriesBuffer.Range.SIX_HOURS),
                DashboardOverviewRenderer.hitTestDrillInControl(size, cpuCard, innerX + 12, row));

        int cpuTx = DashboardOverviewRenderer.cpuTabsStartX(innerX, innerW, false);
        assertEquals(new DashboardOverviewRenderer.CpuModeHit(false),
                DashboardOverviewRenderer.hitTestDrillInControl(size, cpuCard, cpuTx + 6, row));
        assertEquals(new DashboardOverviewRenderer.CpuModeHit(true),
                DashboardOverviewRenderer.hitTestDrillInControl(size, cpuCard, cpuTx + 16, row));

        ROverviewCard diskCard = new ROverviewCard(ROverviewCard.Kind.FILESYSTEM, "/");
        int diskTx = DashboardOverviewRenderer.diskTabsStartX(innerX, innerW, false);
        assertEquals(new DashboardOverviewRenderer.DiskModeHit(DashboardOverviewRenderer.FilesystemIoMode.BOTH),
                DashboardOverviewRenderer.hitTestDrillInControl(size, diskCard, diskTx + 6, row));
        assertEquals(new DashboardOverviewRenderer.DiskModeHit(DashboardOverviewRenderer.FilesystemIoMode.READ),
                DashboardOverviewRenderer.hitTestDrillInControl(size, diskCard, diskTx + 13, row));
        assertEquals(new DashboardOverviewRenderer.DiskModeHit(DashboardOverviewRenderer.FilesystemIoMode.WRITE),
                DashboardOverviewRenderer.hitTestDrillInControl(size, diskCard, diskTx + 19, row));
    }

    @Test
    void hidesFailedEventsSidebarWhenEmptyOrToggledHidden() throws IOException {
        TerminalSize wide = new TerminalSize(120, 35);
        DefaultVirtualTerminal emptyTerm = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(emptyTerm)) {
            screen.startScreen();
            DashboardOverviewRenderer.draw(screen.newTextGraphics(), wide, snapshot(),
                    history(42), history(68), new TimeSeriesBuffer(),
                    new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                    RGpuSeries.empty(), new TimeSeriesBuffer(),
                    new EventLogBuffer(), null, 0, false, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                    false, false, List.of(), 0, new int[0], List.of(),
                    DashboardOverviewRenderer.FilesystemIoMode.BOTH, false, "", -1,
                    false, false, 0, false);
            screen.refresh();
            assertFalse(terminalText(emptyTerm).contains("Failed events"));
        }

        EventLogBuffer events = new EventLogBuffer();
        events.add(new EventLogBuffer.Event(Instant.parse("2026-01-01T12:00:00Z"),
                EventLogBuffer.Severity.CRITICAL, "Service docker.service failed"));
        DefaultVirtualTerminal hiddenTerm = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(hiddenTerm)) {
            screen.startScreen();
            DashboardOverviewRenderer.draw(screen.newTextGraphics(), wide, snapshot(),
                    history(42), history(68), new TimeSeriesBuffer(),
                    new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                    RGpuSeries.empty(), new TimeSeriesBuffer(),
                    events, null, 0, false, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                    false, false, List.of(), 0, new int[0], List.of(),
                    DashboardOverviewRenderer.FilesystemIoMode.BOTH, false, "", -1,
                    false, false, 0, true);
            screen.refresh();
            assertFalse(terminalText(hiddenTerm).contains("Failed events"));
        }
    }

    @Test
    void eventsOverlayHitTestDetectsFilterAndClearButtons() {
        TerminalSize size = new TerminalSize(120, 35);
        DashboardOverviewRenderer.OverlayRect rect = DashboardOverviewRenderer.computeOverlayRect(size);
        int ix = rect.x() + 2;
        int iw = rect.width() - 4;
        int row = rect.y() + 2;

        int fxNoFilter = EventsOverlayRenderer.filterStartX(ix, iw, false);
        assertEquals(EventsOverlayRenderer.ControlHit.FILTER,
                EventsOverlayRenderer.hitTestControl(size, false, fxNoFilter + 1, row));
        assertEquals(null, EventsOverlayRenderer.hitTestControl(size, false, ix, row));

        int fxWithFilter = EventsOverlayRenderer.filterStartX(ix, iw, true);
        assertEquals(EventsOverlayRenderer.ControlHit.FILTER,
                EventsOverlayRenderer.hitTestControl(size, true, fxWithFilter + 2, row));
        assertEquals(EventsOverlayRenderer.ControlHit.CLEAR,
                EventsOverlayRenderer.hitTestControl(size, true, fxWithFilter + 10, row));
    }

    @Test
    void eventsSidebarRendersHideButtonAndSupportsHitTesting() throws IOException {
        TerminalSize wide = new TerminalSize(120, 35);
        EventLogBuffer events = new EventLogBuffer();
        events.add(new EventLogBuffer.Event(Instant.now(), EventLogBuffer.Severity.CRITICAL,
                "Service nginx.service entered failed state"));

        DefaultVirtualTerminal term = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(term)) {
            screen.startScreen();
            DashboardOverviewRenderer.draw(screen.newTextGraphics(), wide, snapshot(),
                    history(42), history(68), new TimeSeriesBuffer(),
                    new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                    RGpuSeries.empty(), new TimeSeriesBuffer(),
                    events, null, 0, false, TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1,
                    false, false, List.of(), 0, new int[0], List.of(),
                    DashboardOverviewRenderer.FilesystemIoMode.BOTH, false, "", -1,
                    false, false, 0, false);
            screen.refresh();
            String text = terminalText(term);
            assertTrue(text.contains("[x]"));
            assertFalse(text.contains("Failed events ·"));
        }

        DashboardOverviewRenderer.EventsRect rect = DashboardOverviewRenderer.computeEventsRect(wide, true);
        int btnX = rect.x() + rect.width() - 5;
        int btnY = rect.y();
        assertTrue(DashboardOverviewRenderer.hitTestEventsHide(wide, btnX, btnY, true));
        assertFalse(DashboardOverviewRenderer.hitTestEventsHide(wide, rect.x() + 1, rect.y() + 2, true));
        assertFalse(DashboardOverviewRenderer.hitTestEventsHide(wide, btnX, btnY, false));
    }
}
