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
import com.ricky.thyme.feature.gpu.RGpuSnapshot;
import com.ricky.thyme.feature.memory.RMemorySnapshot;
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
    void keepsZeroToHundredScaleOnOverviewTilesWhileDetailZoomsAdaptively() throws IOException {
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
            assertTrue(detailText.contains("10%"));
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
            // CPU Variant A details
            assertTrue(text.contains("2.6 GHz"), "CPU tile must show highest current frequency");
            assertTrue(text.contains("2.4 GHz") && text.contains("2.2 GHz") && text.contains("2.5 GHz"),
                    "CPU tile must show per-core frequencies");
            assertTrue(text.contains("7.13W"), "CPU tile must show package power");
            assertTrue(text.contains("C0") && text.contains("C3"), "CPU tile must show per-core stats");
            assertTrue(text.contains("Load avg: 0.39 0.63 0.61"), "CPU tile must show load averages");
            assertFalse(text.contains("Core 0"), "Homepage CPU must use C0.. labels, not Core 0");
            // RAM bar-free details
            assertTrue(text.contains("Avail") && text.contains("Swap"),
                    "RAM tile must show available and swap");
            // GPU clean name + ENC/DEC bar + VRAM/PCIe details
            assertTrue(text.contains("GeForce GTX 1050"), "GPU tile must show bracketed marketing name");
            assertFalse(text.contains("GP107 ["), "GPU tile should strip raw PCI codename prefix");
            assertTrue(text.contains("139 MHz"), "GPU tile must show core clock");
            assertTrue(text.contains("405MHz"), "GPU tile must show memory clock");
            assertTrue(text.contains("ENC") && text.contains("DEC"), "GPU tile must show ENC/DEC");
            assertTrue(text.contains("TX") && text.contains("RX"), "GPU tile must show PCIe TX/RX");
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

        // Compact homepage (80x24) shows compact per-core frequencies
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
            assertTrue(text.contains("2.4G") && text.contains("2.6G")
                    && text.contains("2.2G") && text.contains("2.5G"),
                    "Compact homepage CPU tile must show compact per-core frequencies");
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
}
