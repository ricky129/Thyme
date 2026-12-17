package com.ricky.thyme.feature.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import com.googlecode.lanterna.input.MouseAction;
import com.googlecode.lanterna.input.MouseActionType;
import com.googlecode.lanterna.screen.Screen;
import com.googlecode.lanterna.screen.TerminalScreen;
import com.googlecode.lanterna.terminal.virtual.DefaultVirtualTerminal;
import com.ricky.thyme.exec.ICommandRunner;
import com.ricky.thyme.feature.disk.RDiskSnapshot;
import com.ricky.thyme.feature.gpu.RGpuSnapshot;
import com.ricky.thyme.feature.network.RNetworkSnapshot;
import com.ricky.thyme.feature.services.ServiceProvider;
import com.ricky.thyme.feature.telemetry.EventLogBuffer;
import com.ricky.thyme.ui.PageChrome;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class DashboardPageTest {
    @Test
    void directionalKeysMoveAcrossCollageInTwoDimensionsWithoutChangingPage() {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);

        page.handleKey(new KeyStroke(KeyType.ArrowRight));
        assertEquals(1, page.viewState().selectedCard());
        page.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(3, page.viewState().selectedCard());
        page.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(4, page.viewState().selectedCard());
        page.handleKey(new KeyStroke(KeyType.ArrowUp));
        assertEquals(3, page.viewState().selectedCard());
        page.handleKey(new KeyStroke(KeyType.ArrowLeft));
        assertEquals(2, page.viewState().selectedCard());
        page.handleKey(new KeyStroke(KeyType.ArrowUp));
        assertEquals(0, page.viewState().selectedCard());

        page.handleKey(new KeyStroke('j', false, false));
        assertEquals(2, page.viewState().selectedCard());
        page.handleKey(new KeyStroke('j', false, false));
        assertEquals(4, page.viewState().selectedCard());
        page.handleKey(new KeyStroke('k', false, false));
        assertEquals(2, page.viewState().selectedCard());
        page.handleKey(new KeyStroke('l', false, false));
        assertEquals(3, page.viewState().selectedCard());
        page.handleKey(new KeyStroke('h', false, false));
        assertEquals(2, page.viewState().selectedCard());
        page.handleKey(new KeyStroke('k', false, false));
        assertEquals(0, page.viewState().selectedCard());
    }

    @Test
    void enterOpensAndEscapeClosesCardDetails() {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);

        page.handleKey(new KeyStroke(KeyType.Enter));
        assertEquals(true, page.viewState().details());
        page.handleKey(new KeyStroke(KeyType.Escape));
        assertEquals(false, page.viewState().details());
    }

    @Test
    void detailKeysChangeRangeAndSelectorWithoutLeavingTheOverlay() {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        page.handleKey(new KeyStroke(KeyType.Enter));
        page.handleKey(new KeyStroke(']', false, false));
        assertEquals(com.ricky.thyme.feature.telemetry.TimeSeriesBuffer.Range.ONE_HOUR, page.viewState().range());
        page.handleKey(new KeyStroke(KeyType.Tab));
        assertEquals(true, page.viewState().perCore());
        page.handleKey(new KeyStroke(KeyType.Escape));
        assertEquals(false, page.viewState().details());
    }

    @Test
    void cursorStaysHiddenAtNewestUntilMovingLeft() {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        page.handleKey(new KeyStroke(KeyType.Enter));
        page.handleKey(new KeyStroke('l', false, false));
        assertEquals(-1, page.detailCursor());
        page.handleKey(new KeyStroke('h', false, false));
        assertEquals(-1, page.detailCursor());
    }

    @Test
    void arrowsMoveBetweenDrillInsWhileOpen() {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        page.handleKey(new KeyStroke(KeyType.Enter));
        assertEquals(true, page.viewState().details());

        page.handleKey(new KeyStroke(KeyType.ArrowRight));
        assertEquals(1, page.viewState().selectedCard());
        page.handleKey(new KeyStroke(KeyType.ArrowLeft));
        assertEquals(0, page.viewState().selectedCard());

        // Clamped at the first drill-in.
        page.handleKey(new KeyStroke(KeyType.ArrowLeft));
        assertEquals(0, page.viewState().selectedCard());
    }

    @Test
    void detailCapturesTabBeforeRootPageNavigation() {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        assertEquals(false, page.capturesGlobalNavigation());
        page.handleKey(new KeyStroke(KeyType.Enter));
        assertEquals(true, page.capturesGlobalNavigation());
    }

    @Test
    void filesystemDrillInIsScopedToItsOwnMount() {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        page.telemetry().updateSnapshot(null, null, null, new RDiskSnapshot(List.of(), List.of(
                filesystem("/home"), filesystem("/"), filesystem("/media/usb"))), null, Map.of());

        page.handleKey(new KeyStroke(KeyType.ArrowDown));
        page.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(4, page.viewState().selectedCard());

        page.handleKey(new KeyStroke(KeyType.Enter));
        assertTrue(page.viewState().details());
        assertEquals(0, page.viewState().selectedFilesystem());

        // Tab cycles Both -> Read -> Write -> Both inside the disk drill-in.
        assertEquals(DashboardOverviewRenderer.FilesystemIoMode.BOTH, page.viewState().filesystemIoMode());
        assertFalse((page.viewState().filesystemIoMode() == DashboardOverviewRenderer.FilesystemIoMode.WRITE));
        page.handleKey(new KeyStroke(KeyType.Tab));
        assertEquals(DashboardOverviewRenderer.FilesystemIoMode.READ, page.viewState().filesystemIoMode());
        assertFalse((page.viewState().filesystemIoMode() == DashboardOverviewRenderer.FilesystemIoMode.WRITE));
        page.handleKey(new KeyStroke(KeyType.Tab));
        assertEquals(DashboardOverviewRenderer.FilesystemIoMode.WRITE, page.viewState().filesystemIoMode());
        assertTrue((page.viewState().filesystemIoMode() == DashboardOverviewRenderer.FilesystemIoMode.WRITE));
        page.handleKey(new KeyStroke(KeyType.Tab));
        assertEquals(DashboardOverviewRenderer.FilesystemIoMode.BOTH, page.viewState().filesystemIoMode());
        assertFalse((page.viewState().filesystemIoMode() == DashboardOverviewRenderer.FilesystemIoMode.WRITE));

        // ↑/↓ do not switch filesystems in a single-mount drill-in.
        page.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(0, page.viewState().selectedFilesystem());

        // ←/→ move to the previous/next drill-in.
        page.handleKey(new KeyStroke(KeyType.ArrowLeft));
        assertEquals(3, page.viewState().selectedCard());
        page.handleKey(new KeyStroke(KeyType.ArrowRight));
        page.handleKey(new KeyStroke(KeyType.ArrowRight));
        assertEquals(5, page.viewState().selectedCard());

        page.handleKey(new KeyStroke(KeyType.Escape));
        assertFalse(page.viewState().details());
        assertEquals(5, page.viewState().selectedCard());
    }

    @Test
    void moreFilesystemsDrillInCyclesTheOverflowMounts() {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        page.telemetry().updateSnapshot(null, null, null, new RDiskSnapshot(List.of(), List.of(
                filesystem("/"), filesystem("/home"), filesystem("/media/usb"),
                filesystem("/mnt/a"))), null, Map.of());

        for (int index = 0; index < 6; index++)
            page.handleKey(new KeyStroke(KeyType.ArrowRight));
        assertEquals(6, page.viewState().selectedCard());
        page.handleKey(new KeyStroke(KeyType.Enter));
        assertTrue(page.viewState().details());
        assertEquals(0, page.viewState().selectedFilesystem());

        page.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(1, page.viewState().selectedFilesystem());
        page.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(1, page.viewState().selectedFilesystem());
        page.handleKey(new KeyStroke('k', false, false));
        assertEquals(0, page.viewState().selectedFilesystem());

        page.handleKey(new KeyStroke(KeyType.Tab));
        assertEquals(DashboardOverviewRenderer.FilesystemIoMode.READ, page.viewState().filesystemIoMode());
        page.handleKey(new KeyStroke(KeyType.Tab));
        assertTrue((page.viewState().filesystemIoMode() == DashboardOverviewRenderer.FilesystemIoMode.WRITE));
    }

    @Test
    void navigatesTheSixAndSevenTileCollages() {
        DashboardPage seven = DashboardPage.testCreate(null, null, null, null, null, null);
        seven.telemetry().updateSnapshot(null, null, null, diskWithFilesystems(), null, Map.of());
        seven.handleKey(new KeyStroke(KeyType.ArrowDown));
        seven.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(4, seven.viewState().selectedCard());
        seven.handleKey(new KeyStroke(KeyType.ArrowRight));
        seven.handleKey(new KeyStroke(KeyType.ArrowRight));
        assertEquals(6, seven.viewState().selectedCard());
        seven.handleKey(new KeyStroke(KeyType.ArrowUp));
        assertEquals(3, seven.viewState().selectedCard());
        seven.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(5, seven.viewState().selectedCard());
        seven.handleKey(new KeyStroke(KeyType.ArrowUp));
        seven.handleKey(new KeyStroke(KeyType.ArrowLeft));
        assertEquals(2, seven.viewState().selectedCard());
        seven.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(4, seven.viewState().selectedCard());
        seven.handleKey(new KeyStroke(KeyType.ArrowUp));
        assertEquals(2, seven.viewState().selectedCard());

        DashboardPage six = DashboardPage.testCreate(null, null, null, null, null, null);
        six.telemetry().updateSnapshot(null, null, null, new RDiskSnapshot(List.of(), List.of(
                filesystem("/"), filesystem("/home"))), null, Map.of());
        six.handleKey(new KeyStroke(KeyType.ArrowRight));
        six.handleKey(new KeyStroke(KeyType.ArrowDown));
        six.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(5, six.viewState().selectedCard());
        six.handleKey(new KeyStroke(KeyType.ArrowUp));
        assertEquals(3, six.viewState().selectedCard());
    }

    @Test
    void rendersNetworkRatesFromTheSnapshot() throws IOException {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        page.telemetry().updateSnapshot(null, null, null, null, null, Map.of(), null,
                new RNetworkSnapshot(1024.0 * 1024, 512.0 * 1024, List.of()));
        TerminalSize size = new TerminalSize(120, 35);
        DefaultVirtualTerminal terminal = new DefaultVirtualTerminal(size);
        try (Screen screen = new TerminalScreen(terminal)) {
            screen.startScreen();
            page.render(screen.newTextGraphics(), size);
            screen.refresh();
            StringBuilder text = new StringBuilder();
            for (int row = 0; row < size.getRows(); row++) {
                for (int column = 0; column < size.getColumns(); column++)
                    text.append(terminal.getCharacter(column, row).getCharacter());
            }
            assertTrue(text.toString().contains("↓ 8.4 Mbps"));
            assertTrue(text.toString().contains("↑ 4.2 Mbps"));
        }
    }

    @Test
    void clampsCardSelectionToSevenCollageTilesWithManyFilesystems() {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        page.telemetry().updateSnapshot(null, null, null, diskWithFilesystems(), null, Map.of());

        for (int index = 0; index < 20; index++)
            page.handleKey(new KeyStroke(KeyType.ArrowRight));

        assertEquals(6, page.viewState().selectedCard());
    }

    @Test
    void mouseClickOpensTileDrillInAndClickOutsideOrOnBorderCloses() throws IOException {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        page.telemetry().updateSnapshot(null, null, null, diskWithFilesystems(), null, Map.of());
        TerminalSize size = new TerminalSize(120, 35);
        DefaultVirtualTerminal terminal = new DefaultVirtualTerminal(size);
        try (Screen screen = new TerminalScreen(terminal)) {
            screen.startScreen();
            page.render(screen.newTextGraphics(), size);
        }

        for (DashboardOverviewRenderer.TileRect tile : DashboardOverviewRenderer.computeTiles(size, 7, false)) {
            page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1,
                    new TerminalPosition(tile.x() + 2, tile.y() + 2)));
            assertTrue(page.viewState().details());
            assertEquals(tile.cardIndex(), page.viewState().selectedCard());

            PageChrome.OverlayRect overlay =
                    PageChrome.computeOverlayRect(size);
            page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1,
                    new TerminalPosition(overlay.x() + 2, overlay.y())));
            assertFalse(page.viewState().details());
        }

        // Clicking a tile, then clicking outside the overlay closes it.
        DashboardOverviewRenderer.TileRect first = DashboardOverviewRenderer.computeTiles(size, 7).get(0);
        page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1,
                new TerminalPosition(first.x() + 2, first.y() + 2)));
        assertTrue(page.viewState().details());
        page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1, new TerminalPosition(0, 0)));
        assertFalse(page.viewState().details());

        // Clicking outside tiles (header), right-click, or release does not open a KPI drill-in.
        page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1, new TerminalPosition(10, 0)));
        page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 3,
                new TerminalPosition(first.x() + 2, first.y() + 2)));
        page.handleKey(new MouseAction(MouseActionType.CLICK_RELEASE, 1,
                new TerminalPosition(first.x() + 2, first.y() + 2)));
        assertFalse(page.viewState().details());
    }

    @Test
    void filtersEventsInteractively() {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        assertFalse(page.capturesGlobalNavigation());

        // Press '/' to start filtering events
        page.handleKey(new KeyStroke('/', false, false));
        assertTrue(page.capturesGlobalNavigation());

        // Type 'service'
        page.handleKey(new KeyStroke('s', false, false));
        page.handleKey(new KeyStroke('e', false, false));

        // Enter confirms query and exits capture
        page.handleKey(new KeyStroke(KeyType.Enter));
        assertFalse(page.capturesGlobalNavigation());

        // Esc clears the query
        page.handleKey(new KeyStroke(KeyType.Escape));
        assertFalse(page.capturesGlobalNavigation());
    }

    @Test
    void sampleServicesLogsOnlyFailuresAndRecoveries() {
        AtomicReference<ICommandRunner.Result> nextResult = new AtomicReference<>(new ICommandRunner.Result(
                0,
                """
                [
                  {"unit":"nginx.service","load":"loaded","active":"active","sub":"running","description":"Web"},
                  {"unit":"alsa-state.service","load":"loaded","active":"inactive","sub":"dead","description":"Audio"}
                ]
                """,
                ""));
        DashboardPage page = DashboardPage.testCreate(null, null, null, null,
                new ServiceProvider((command, timeout) -> nextResult.get()), null);

        page.telemetry().sampleServices();
        assertEquals(0, page.testEventLog().size());

        nextResult.set(new ICommandRunner.Result(
                0,
                """
                [
                  {"unit":"nginx.service","load":"loaded","active":"failed","sub":"failed","description":"Web"},
                  {"unit":"alsa-state.service","load":"loaded","active":"inactive","sub":"dead","description":"Audio"}
                ]
                """,
                ""));
        page.telemetry().sampleServices();
        assertEquals(1, page.testEventLog().size());
        assertEquals(EventLogBuffer.Severity.CRITICAL, page.testEventLog().snapshot().get(0).severity());
        assertEquals("Service nginx.service failed", page.testEventLog().snapshot().get(0).message());

        nextResult.set(new ICommandRunner.Result(
                0,
                """
                [{"unit":"nginx.service","load":"loaded","active":"active","sub":"running","description":"Web"}]
                """,
                ""));
        page.telemetry().sampleServices();
        assertEquals(2, page.testEventLog().size());
        assertEquals(EventLogBuffer.Severity.GOOD, page.testEventLog().snapshot().get(1).severity());
        assertEquals("Service nginx.service recovered", page.testEventLog().snapshot().get(1).message());

        nextResult.set(new ICommandRunner.Result(
                0,
                """
                [{"unit":"foo.service","load":"loaded","active":"failed","sub":"failed","description":"Foo"}]
                """,
                ""));
        page.telemetry().sampleServices();
        assertEquals(3, page.testEventLog().size());
        assertEquals(EventLogBuffer.Severity.CRITICAL, page.testEventLog().snapshot().get(2).severity());
        assertEquals("Service foo.service failed", page.testEventLog().snapshot().get(2).message());

        nextResult.set(new ICommandRunner.Result(0, "[]", ""));
        page.telemetry().sampleServices();
        assertEquals(4, page.testEventLog().size());
        assertEquals(EventLogBuffer.Severity.GOOD, page.testEventLog().snapshot().get(3).severity());
        assertEquals("Service foo.service recovered", page.testEventLog().snapshot().get(3).message());
    }

    @Test
    void sampleServicesLogsProviderErrorAndRecovery() {
        AtomicReference<ICommandRunner.Result> nextResult = new AtomicReference<>(
                new ICommandRunner.Result(1, "", "systemctl failed"));
        DashboardPage page = DashboardPage.testCreate(null, null, null, null,
                new ServiceProvider((command, timeout) -> nextResult.get()), null);

        page.telemetry().sampleServices();
        assertEquals(1, page.testEventLog().size());
        assertEquals(EventLogBuffer.Severity.CRITICAL, page.testEventLog().snapshot().get(0).severity());
        assertEquals("Services provider error: systemctl: systemctl failed",
                page.testEventLog().snapshot().get(0).message());

        nextResult.set(new ICommandRunner.Result(0, "[]", ""));
        page.telemetry().sampleServices();
        assertEquals(2, page.testEventLog().size());
        assertEquals(EventLogBuffer.Severity.GOOD, page.testEventLog().snapshot().get(1).severity());
        assertEquals("Services provider recovered", page.testEventLog().snapshot().get(1).message());
    }

    @Test
    void thresholdEventsStaySilentWhenHealthyAndRecoverWhenDroppingBelowThreshold() {
        AtomicReference<Double> gpuTemp = new AtomicReference<>(65.0);
        DashboardPage page = DashboardPage.testCreate(
                null,
                null,
                () -> List.of(new RGpuSnapshot("NVIDIA", "RTX 4090", "0000:01:00.0",
                        10.0, null, null, gpuTemp.get(), null, null, null, null)),
                null,
                null,
                null);

        page.telemetry().sampleGpu();
        page.telemetry().filesystemEvent(filesystem("/", 50.0));
        assertEquals(0, page.testEventLog().size());

        gpuTemp.set(82.0);
        page.telemetry().sampleGpu();
        gpuTemp.set(92.0);
        page.telemetry().sampleGpu();
        gpuTemp.set(70.0);
        page.telemetry().sampleGpu();

        page.telemetry().filesystemEvent(filesystem("/", 86.0));
        page.telemetry().filesystemEvent(filesystem("/", 96.0));
        page.telemetry().filesystemEvent(filesystem("/", 60.0));

        List<EventLogBuffer.Event> events = page.testEventLog().snapshot();
        assertEquals(6, events.size());
        assertEquals(EventLogBuffer.Severity.WARM, events.get(0).severity());
        assertEquals("GPU temperature above threshold (warning)", events.get(0).message());
        assertEquals(EventLogBuffer.Severity.CRITICAL, events.get(1).severity());
        assertEquals("GPU temperature above threshold (critical)", events.get(1).message());
        assertEquals(EventLogBuffer.Severity.GOOD, events.get(2).severity());
        assertEquals("GPU temperature back to normal", events.get(2).message());
        assertEquals(EventLogBuffer.Severity.WARM, events.get(3).severity());
        assertEquals("Filesystem / above threshold (warning)", events.get(3).message());
        assertEquals(EventLogBuffer.Severity.CRITICAL, events.get(4).severity());
        assertEquals("Filesystem / above threshold (critical)", events.get(4).message());
        assertEquals(EventLogBuffer.Severity.GOOD, events.get(5).severity());
        assertEquals("Filesystem / back to normal", events.get(5).message());
    }

    @Test
    void keyboardAndMouseNavigateFocusAndDrillIntoEventsOverlay() throws IOException {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        page.testEventLog().add(new EventLogBuffer.Event(
                java.time.Instant.parse("2026-01-01T12:00:00Z"),
                EventLogBuffer.Severity.GOOD, "Service docker.service recovered"));
        page.testEventLog().add(new EventLogBuffer.Event(
                java.time.Instant.parse("2026-01-01T12:05:00Z"),
                EventLogBuffer.Severity.CRITICAL, "Service postgresql@16.service failed: disk full"));

        TerminalSize wide = new TerminalSize(120, 35);
        DefaultVirtualTerminal terminal = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(terminal)) {
            screen.startScreen();
            page.render(screen.newTextGraphics(), wide);
        }

        // Move from CPU (0) -> RAM (1) -> Events sidebar
        page.handleKey(new KeyStroke(KeyType.ArrowRight));
        assertEquals(1, page.viewState().selectedCard());
        assertFalse(page.viewState().eventsFocused());

        page.handleKey(new KeyStroke(KeyType.ArrowRight));
        assertTrue(page.viewState().eventsFocused());

        // Left returns focus to RAM tile
        page.handleKey(new KeyStroke(KeyType.ArrowLeft));
        assertFalse(page.viewState().eventsFocused());
        assertEquals(1, page.viewState().selectedCard());

        // Focus Events again and open with Enter
        page.handleKey(new KeyStroke('l', false, false));
        assertTrue(page.viewState().eventsFocused());
        page.handleKey(new KeyStroke(KeyType.Enter));
        assertTrue(page.viewState().eventsOpen());
        assertTrue(page.capturesGlobalNavigation());
        assertEquals(0, page.viewState().selectedEventIndex());

        // Scroll down and up inside overlay
        page.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(1, page.viewState().selectedEventIndex());
        page.handleKey(new KeyStroke('k', false, false));
        assertEquals(0, page.viewState().selectedEventIndex());

        // Filter inside overlay with '/'
        page.handleKey(new KeyStroke('/', false, false));
        page.handleKey(new KeyStroke('p', false, false));
        page.handleKey(new KeyStroke('g', false, false));
        page.handleKey(new KeyStroke(KeyType.Enter));
        assertTrue(page.viewState().eventsOpen());

        // First Escape clears filter; second Escape closes overlay
        page.handleKey(new KeyStroke(KeyType.Escape));
        assertTrue(page.viewState().eventsOpen());
        page.handleKey(new KeyStroke(KeyType.Escape));
        assertFalse(page.viewState().eventsOpen());

        // Clicking Events sidebar opens overlay; clicking outside closes it
        DashboardOverviewRenderer.EventsRect eventsRect = DashboardOverviewRenderer.computeEventsRect(wide);
        page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1,
                new TerminalPosition(eventsRect.x() + 2, eventsRect.y() + 2)));
        assertTrue(page.viewState().eventsFocused());
        assertTrue(page.viewState().eventsOpen());

        page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1, new TerminalPosition(0, 0)));
        assertFalse(page.viewState().eventsOpen());
    }

    @Test
    void eventsShortcutOpensOverlayOnNarrowTerminalsWhereSidebarIsHidden() throws IOException {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        TerminalSize narrow = new TerminalSize(80, 24);
        DefaultVirtualTerminal terminal = new DefaultVirtualTerminal(narrow);
        try (Screen screen = new TerminalScreen(terminal)) {
            screen.startScreen();
            page.render(screen.newTextGraphics(), narrow);
        }

        // Right from RAM (1) on narrow terminal must move to tile 2, not hidden Events sidebar
        page.handleKey(new KeyStroke(KeyType.ArrowRight));
        assertEquals(1, page.viewState().selectedCard());
        page.handleKey(new KeyStroke(KeyType.ArrowRight));
        assertFalse(page.viewState().eventsFocused());
        assertEquals(2, page.viewState().selectedCard());

        // 'e' still opens Events overlay cleanly
        page.handleKey(new KeyStroke('e', false, false));
        assertTrue(page.viewState().eventsOpen());
        page.handleKey(new KeyStroke(KeyType.Escape));
        assertFalse(page.viewState().eventsOpen());
    }

    @Test
    void sampleGpuPopulatesAllExtendedGpuTimeSeriesBuffers() {
        RGpuSnapshot gpu = new RGpuSnapshot(
                "NVIDIA", "GeForce GTX 1050", "0000:01:00.0", 25.0,
                2_000_000_000L, 500_000_000L, 42.0, 30.0, 75.0, 139L, 405L,
                18.0, 14.0, 6.0, 244L * 1024, 585L * 1024);
        DashboardPage page = DashboardPage.testCreate(
                null, null, () -> List.of(gpu), null, null, null);

        page.telemetry().sampleGpu();
        RGpuSeries series = page.telemetry().gpuSeries();
        com.ricky.thyme.feature.telemetry.TimeSeriesBuffer.Range range =
                com.ricky.thyme.feature.telemetry.TimeSeriesBuffer.Range.FIFTEEN_MINUTES;

        assertEquals(25.0, series.utilization().current(range), 0.01);
        assertEquals(25.0, series.vramPercent().current(range), 0.01);
        assertEquals(14.0, series.encoder().current(range), 0.01);
        assertEquals(6.0, series.decoder().current(range), 0.01);
        assertEquals(244.0, series.pcieTxKib().current(range), 0.01);
        assertEquals(585.0, series.pcieRxKib().current(range), 0.01);
    }

    @Test
    void xKeyTogglesFailedEventsSidebarVisibilityAndClearsFocus() throws IOException {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        page.testEventLog().add(new EventLogBuffer.Event(
                java.time.Instant.parse("2026-01-01T12:00:00Z"),
                EventLogBuffer.Severity.CRITICAL, "Service docker.service failed"));
        TerminalSize wide = new TerminalSize(120, 35);
        DefaultVirtualTerminal terminal = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(terminal)) {
            screen.startScreen();
            page.render(screen.newTextGraphics(), wide);
            assertFalse(page.viewState().eventsSidebarHidden());

            page.handleKey(new KeyStroke(KeyType.ArrowRight));
            page.handleKey(new KeyStroke(KeyType.ArrowRight));
            assertTrue(page.viewState().eventsFocused());

            page.handleKey(new KeyStroke('x', false, false));
            assertTrue(page.viewState().eventsSidebarHidden());
            assertFalse(page.viewState().eventsFocused());

            page.handleKey(new KeyStroke('x', false, false));
            assertFalse(page.viewState().eventsSidebarHidden());
        }

        // With 0 events (or narrow terminal), 'x' toggles the Events overlay instead of doing nothing.
        DashboardPage emptyPage = DashboardPage.testCreate(null, null, null, null, null, null);
        DefaultVirtualTerminal emptyTerm = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(emptyTerm)) {
            screen.startScreen();
            emptyPage.render(screen.newTextGraphics(), wide);
        }
        emptyPage.handleKey(new KeyStroke('x', false, false));
        assertTrue(emptyPage.viewState().eventsOpen());
        emptyPage.handleKey(new KeyStroke('x', false, false));
        assertFalse(emptyPage.viewState().eventsOpen());
    }

    @Test
    void clickingHideButtonInsideEventsSidebarHidesSidebarWithoutOpeningOverlay() throws IOException {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        page.testEventLog().add(new EventLogBuffer.Event(java.time.Instant.now(), EventLogBuffer.Severity.CRITICAL,
                "Service nginx.service entered failed state"));
        TerminalSize wide = new TerminalSize(120, 35);
        DefaultVirtualTerminal term = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(term)) {
            screen.startScreen();
            page.render(screen.newTextGraphics(), wide);
        }

        assertFalse(page.viewState().eventsSidebarHidden());
        DashboardOverviewRenderer.EventsRect rect = DashboardOverviewRenderer.computeEventsRect(wide, true);
        int btnX = rect.x() + rect.width() - 5;
        int btnY = rect.y();
        page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1, new TerminalPosition(btnX, btnY)));

        assertTrue(page.viewState().eventsSidebarHidden());
        assertFalse(page.viewState().eventsOpen());
    }

    @Test
    void touchModeFilterClickEmitsControlSequenceThroughUiContextAdapter() throws IOException {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        java.util.List<String> emitted = new java.util.ArrayList<>();
        page.setUiContext(com.ricky.thyme.ui.UiContext.touch(emitted::add));

        TerminalSize wide = new TerminalSize(120, 35);
        DefaultVirtualTerminal term = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(term)) {
            screen.startScreen();
            page.render(screen.newTextGraphics(), wide);
        }

        page.handleKey(new KeyStroke('e', false, false));
        assertTrue(page.viewState().eventsOpen());

        PageChrome.OverlayRect rect = PageChrome.computeOverlayRect(wide);
        int fx = EventsOverlayRenderer.filterStartX(rect.x() + 2, rect.width() - 4, false);
        page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1, new TerminalPosition(fx + 1, rect.y() + 2)));

        assertEquals(List.of("\u001b]99;filter\u0007"), emitted);
    }

    private static RDiskSnapshot diskWithFilesystems() {
        return new RDiskSnapshot(List.of(), List.of(
                filesystem("/"), filesystem("/home"), filesystem("/media/usb")));
    }

    private static RDiskSnapshot.Filesystem filesystem(String mountPoint) {
        return filesystem(mountPoint, 0.0);
    }

    private static RDiskSnapshot.Filesystem filesystem(String mountPoint, Double utilizationPercent) {
        return new RDiskSnapshot.Filesystem("/dev/sda1", mountPoint, "ext4",
                100, 60, 40, List.of("sda1"), 0.0, 0.0, utilizationPercent, 0.0, 0.0);
    }
}
