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
        assertEquals(1, page.testSelectedCard());
        page.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(3, page.testSelectedCard());
        page.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(4, page.testSelectedCard());
        page.handleKey(new KeyStroke(KeyType.ArrowUp));
        assertEquals(3, page.testSelectedCard());
        page.handleKey(new KeyStroke(KeyType.ArrowLeft));
        assertEquals(2, page.testSelectedCard());
        page.handleKey(new KeyStroke(KeyType.ArrowUp));
        assertEquals(0, page.testSelectedCard());

        page.handleKey(new KeyStroke('j', false, false));
        assertEquals(2, page.testSelectedCard());
        page.handleKey(new KeyStroke('j', false, false));
        assertEquals(4, page.testSelectedCard());
        page.handleKey(new KeyStroke('k', false, false));
        assertEquals(2, page.testSelectedCard());
        page.handleKey(new KeyStroke('l', false, false));
        assertEquals(3, page.testSelectedCard());
        page.handleKey(new KeyStroke('h', false, false));
        assertEquals(2, page.testSelectedCard());
        page.handleKey(new KeyStroke('k', false, false));
        assertEquals(0, page.testSelectedCard());
    }

    @Test
    void enterOpensAndEscapeClosesCardDetails() {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);

        page.handleKey(new KeyStroke(KeyType.Enter));
        assertEquals(true, page.testShowingDetails());
        page.handleKey(new KeyStroke(KeyType.Escape));
        assertEquals(false, page.testShowingDetails());
    }

    @Test
    void detailKeysChangeRangeAndSelectorWithoutLeavingTheOverlay() {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        page.handleKey(new KeyStroke(KeyType.Enter));
        page.handleKey(new KeyStroke(']', false, false));
        assertEquals(com.ricky.thyme.feature.telemetry.TimeSeriesBuffer.Range.ONE_HOUR, page.testDetailRange());
        page.handleKey(new KeyStroke(KeyType.Tab));
        assertEquals(true, page.testPerCoreSelected());
        page.handleKey(new KeyStroke(KeyType.Escape));
        assertEquals(false, page.testShowingDetails());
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
        assertEquals(true, page.testShowingDetails());

        page.handleKey(new KeyStroke(KeyType.ArrowRight));
        assertEquals(1, page.testSelectedCard());
        page.handleKey(new KeyStroke(KeyType.ArrowLeft));
        assertEquals(0, page.testSelectedCard());

        // Clamped at the first drill-in.
        page.handleKey(new KeyStroke(KeyType.ArrowLeft));
        assertEquals(0, page.testSelectedCard());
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
        page.updateSnapshot(null, null, null, new RDiskSnapshot(List.of(), List.of(
                filesystem("/home"), filesystem("/"), filesystem("/media/usb"))), null, Map.of());

        page.handleKey(new KeyStroke(KeyType.ArrowDown));
        page.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(4, page.testSelectedCard());

        page.handleKey(new KeyStroke(KeyType.Enter));
        assertTrue(page.testShowingDetails());
        assertEquals(0, page.testSelectedFilesystem());

        // Tab cycles Both -> Read -> Write -> Both inside the disk drill-in.
        assertEquals(DashboardOverviewRenderer.FilesystemIoMode.BOTH, page.testFilesystemIoMode());
        assertFalse(page.testFilesystemWriteSelected());
        page.handleKey(new KeyStroke(KeyType.Tab));
        assertEquals(DashboardOverviewRenderer.FilesystemIoMode.READ, page.testFilesystemIoMode());
        assertFalse(page.testFilesystemWriteSelected());
        page.handleKey(new KeyStroke(KeyType.Tab));
        assertEquals(DashboardOverviewRenderer.FilesystemIoMode.WRITE, page.testFilesystemIoMode());
        assertTrue(page.testFilesystemWriteSelected());
        page.handleKey(new KeyStroke(KeyType.Tab));
        assertEquals(DashboardOverviewRenderer.FilesystemIoMode.BOTH, page.testFilesystemIoMode());
        assertFalse(page.testFilesystemWriteSelected());

        // ↑/↓ do not switch filesystems in a single-mount drill-in.
        page.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(0, page.testSelectedFilesystem());

        // ←/→ move to the previous/next drill-in.
        page.handleKey(new KeyStroke(KeyType.ArrowLeft));
        assertEquals(3, page.testSelectedCard());
        page.handleKey(new KeyStroke(KeyType.ArrowRight));
        page.handleKey(new KeyStroke(KeyType.ArrowRight));
        assertEquals(5, page.testSelectedCard());

        page.handleKey(new KeyStroke(KeyType.Escape));
        assertFalse(page.testShowingDetails());
        assertEquals(5, page.testSelectedCard());
    }

    @Test
    void moreFilesystemsDrillInCyclesTheOverflowMounts() {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        page.updateSnapshot(null, null, null, new RDiskSnapshot(List.of(), List.of(
                filesystem("/"), filesystem("/home"), filesystem("/media/usb"),
                filesystem("/mnt/a"))), null, Map.of());

        for (int index = 0; index < 6; index++)
            page.handleKey(new KeyStroke(KeyType.ArrowRight));
        assertEquals(6, page.testSelectedCard());
        page.handleKey(new KeyStroke(KeyType.Enter));
        assertTrue(page.testShowingDetails());
        assertEquals(0, page.testSelectedFilesystem());

        page.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(1, page.testSelectedFilesystem());
        page.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(1, page.testSelectedFilesystem());
        page.handleKey(new KeyStroke('k', false, false));
        assertEquals(0, page.testSelectedFilesystem());

        page.handleKey(new KeyStroke(KeyType.Tab));
        assertEquals(DashboardOverviewRenderer.FilesystemIoMode.READ, page.testFilesystemIoMode());
        page.handleKey(new KeyStroke(KeyType.Tab));
        assertTrue(page.testFilesystemWriteSelected());
    }

    @Test
    void navigatesTheSixAndSevenTileCollages() {
        DashboardPage seven = DashboardPage.testCreate(null, null, null, null, null, null);
        seven.updateSnapshot(null, null, null, diskWithFilesystems(), null, Map.of());
        seven.handleKey(new KeyStroke(KeyType.ArrowDown));
        seven.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(4, seven.testSelectedCard());
        seven.handleKey(new KeyStroke(KeyType.ArrowRight));
        seven.handleKey(new KeyStroke(KeyType.ArrowRight));
        assertEquals(6, seven.testSelectedCard());
        seven.handleKey(new KeyStroke(KeyType.ArrowUp));
        assertEquals(3, seven.testSelectedCard());
        seven.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(5, seven.testSelectedCard());
        seven.handleKey(new KeyStroke(KeyType.ArrowUp));
        seven.handleKey(new KeyStroke(KeyType.ArrowLeft));
        assertEquals(2, seven.testSelectedCard());
        seven.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(4, seven.testSelectedCard());
        seven.handleKey(new KeyStroke(KeyType.ArrowUp));
        assertEquals(2, seven.testSelectedCard());

        DashboardPage six = DashboardPage.testCreate(null, null, null, null, null, null);
        six.updateSnapshot(null, null, null, new RDiskSnapshot(List.of(), List.of(
                filesystem("/"), filesystem("/home"))), null, Map.of());
        six.handleKey(new KeyStroke(KeyType.ArrowRight));
        six.handleKey(new KeyStroke(KeyType.ArrowDown));
        six.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(5, six.testSelectedCard());
        six.handleKey(new KeyStroke(KeyType.ArrowUp));
        assertEquals(3, six.testSelectedCard());
    }

    @Test
    void rendersNetworkRatesFromTheSnapshot() throws IOException {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        page.updateSnapshot(null, null, null, null, null, Map.of(), null,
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
        page.updateSnapshot(null, null, null, diskWithFilesystems(), null, Map.of());

        for (int index = 0; index < 20; index++)
            page.handleKey(new KeyStroke(KeyType.ArrowRight));

        assertEquals(6, page.testSelectedCard());
    }

    @Test
    void mouseClickOpensTileDrillInAndClickOutsideOrOnBorderCloses() throws IOException {
        DashboardPage page = DashboardPage.testCreate(null, null, null, null, null, null);
        page.updateSnapshot(null, null, null, diskWithFilesystems(), null, Map.of());
        TerminalSize size = new TerminalSize(120, 35);
        DefaultVirtualTerminal terminal = new DefaultVirtualTerminal(size);
        try (Screen screen = new TerminalScreen(terminal)) {
            screen.startScreen();
            page.render(screen.newTextGraphics(), size);
        }

        for (DashboardOverviewRenderer.TileRect tile : DashboardOverviewRenderer.computeTiles(size, 7, false)) {
            page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1,
                    new TerminalPosition(tile.x() + 2, tile.y() + 2)));
            assertTrue(page.testShowingDetails());
            assertEquals(tile.cardIndex(), page.testSelectedCard());

            DashboardOverviewRenderer.OverlayRect overlay =
                    DashboardOverviewRenderer.computeOverlayRect(size);
            page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1,
                    new TerminalPosition(overlay.x() + 2, overlay.y())));
            assertFalse(page.testShowingDetails());
        }

        // Clicking a tile, then clicking outside the overlay closes it.
        DashboardOverviewRenderer.TileRect first = DashboardOverviewRenderer.computeTiles(size, 7).get(0);
        page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1,
                new TerminalPosition(first.x() + 2, first.y() + 2)));
        assertTrue(page.testShowingDetails());
        page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1, new TerminalPosition(0, 0)));
        assertFalse(page.testShowingDetails());

        // Clicking outside tiles (header), right-click, or release does not open a KPI drill-in.
        page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1, new TerminalPosition(10, 0)));
        page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 3,
                new TerminalPosition(first.x() + 2, first.y() + 2)));
        page.handleKey(new MouseAction(MouseActionType.CLICK_RELEASE, 1,
                new TerminalPosition(first.x() + 2, first.y() + 2)));
        assertFalse(page.testShowingDetails());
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

        page.sampleServices();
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
        page.sampleServices();
        assertEquals(1, page.testEventLog().size());
        assertEquals(EventLogBuffer.Severity.CRITICAL, page.testEventLog().snapshot().get(0).severity());
        assertEquals("Service nginx.service failed", page.testEventLog().snapshot().get(0).message());

        nextResult.set(new ICommandRunner.Result(
                0,
                """
                [{"unit":"nginx.service","load":"loaded","active":"active","sub":"running","description":"Web"}]
                """,
                ""));
        page.sampleServices();
        assertEquals(2, page.testEventLog().size());
        assertEquals(EventLogBuffer.Severity.GOOD, page.testEventLog().snapshot().get(1).severity());
        assertEquals("Service nginx.service recovered", page.testEventLog().snapshot().get(1).message());

        nextResult.set(new ICommandRunner.Result(
                0,
                """
                [{"unit":"foo.service","load":"loaded","active":"failed","sub":"failed","description":"Foo"}]
                """,
                ""));
        page.sampleServices();
        assertEquals(3, page.testEventLog().size());
        assertEquals(EventLogBuffer.Severity.CRITICAL, page.testEventLog().snapshot().get(2).severity());
        assertEquals("Service foo.service failed", page.testEventLog().snapshot().get(2).message());

        nextResult.set(new ICommandRunner.Result(0, "[]", ""));
        page.sampleServices();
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

        page.sampleServices();
        assertEquals(1, page.testEventLog().size());
        assertEquals(EventLogBuffer.Severity.CRITICAL, page.testEventLog().snapshot().get(0).severity());
        assertEquals("Services provider error: systemctl: systemctl failed",
                page.testEventLog().snapshot().get(0).message());

        nextResult.set(new ICommandRunner.Result(0, "[]", ""));
        page.sampleServices();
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

        page.sampleGpu();
        page.filesystemEvent(filesystem("/", 50.0));
        assertEquals(0, page.testEventLog().size());

        gpuTemp.set(82.0);
        page.sampleGpu();
        gpuTemp.set(92.0);
        page.sampleGpu();
        gpuTemp.set(70.0);
        page.sampleGpu();

        page.filesystemEvent(filesystem("/", 86.0));
        page.filesystemEvent(filesystem("/", 96.0));
        page.filesystemEvent(filesystem("/", 60.0));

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
        assertEquals(1, page.testSelectedCard());
        assertFalse(page.testEventsFocused());

        page.handleKey(new KeyStroke(KeyType.ArrowRight));
        assertTrue(page.testEventsFocused());

        // Left returns focus to RAM tile
        page.handleKey(new KeyStroke(KeyType.ArrowLeft));
        assertFalse(page.testEventsFocused());
        assertEquals(1, page.testSelectedCard());

        // Focus Events again and open with Enter
        page.handleKey(new KeyStroke('l', false, false));
        assertTrue(page.testEventsFocused());
        page.handleKey(new KeyStroke(KeyType.Enter));
        assertTrue(page.testEventsOpen());
        assertTrue(page.capturesGlobalNavigation());
        assertEquals(0, page.testSelectedEventIndex());

        // Scroll down and up inside overlay
        page.handleKey(new KeyStroke(KeyType.ArrowDown));
        assertEquals(1, page.testSelectedEventIndex());
        page.handleKey(new KeyStroke('k', false, false));
        assertEquals(0, page.testSelectedEventIndex());

        // Filter inside overlay with '/'
        page.handleKey(new KeyStroke('/', false, false));
        page.handleKey(new KeyStroke('p', false, false));
        page.handleKey(new KeyStroke('g', false, false));
        page.handleKey(new KeyStroke(KeyType.Enter));
        assertTrue(page.testEventsOpen());

        // First Escape clears filter; second Escape closes overlay
        page.handleKey(new KeyStroke(KeyType.Escape));
        assertTrue(page.testEventsOpen());
        page.handleKey(new KeyStroke(KeyType.Escape));
        assertFalse(page.testEventsOpen());

        // Clicking Events sidebar opens overlay; clicking outside closes it
        DashboardOverviewRenderer.EventsRect eventsRect = DashboardOverviewRenderer.computeEventsRect(wide);
        page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1,
                new TerminalPosition(eventsRect.x() + 2, eventsRect.y() + 2)));
        assertTrue(page.testEventsFocused());
        assertTrue(page.testEventsOpen());

        page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1, new TerminalPosition(0, 0)));
        assertFalse(page.testEventsOpen());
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
        assertEquals(1, page.testSelectedCard());
        page.handleKey(new KeyStroke(KeyType.ArrowRight));
        assertFalse(page.testEventsFocused());
        assertEquals(2, page.testSelectedCard());

        // 'e' still opens Events overlay cleanly
        page.handleKey(new KeyStroke('e', false, false));
        assertTrue(page.testEventsOpen());
        page.handleKey(new KeyStroke(KeyType.Escape));
        assertFalse(page.testEventsOpen());
    }

    @Test
    void sampleGpuPopulatesAllExtendedGpuTimeSeriesBuffers() {
        RGpuSnapshot gpu = new RGpuSnapshot(
                "NVIDIA", "GeForce GTX 1050", "0000:01:00.0", 25.0,
                2_000_000_000L, 500_000_000L, 42.0, 30.0, 75.0, 139L, 405L,
                18.0, 14.0, 6.0, 244L * 1024, 585L * 1024);
        DashboardPage page = DashboardPage.testCreate(
                null, null, () -> List.of(gpu), null, null, null);

        page.sampleGpu();
        RGpuSeries series = page.testGpuSeries();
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
            assertFalse(page.testEventsSidebarHidden());

            page.handleKey(new KeyStroke(KeyType.ArrowRight));
            page.handleKey(new KeyStroke(KeyType.ArrowRight));
            assertTrue(page.testEventsFocused());

            page.handleKey(new KeyStroke('x', false, false));
            assertTrue(page.testEventsSidebarHidden());
            assertFalse(page.testEventsFocused());

            page.handleKey(new KeyStroke('x', false, false));
            assertFalse(page.testEventsSidebarHidden());
        }

        // With 0 events (or narrow terminal), 'x' toggles the Events overlay instead of doing nothing.
        DashboardPage emptyPage = DashboardPage.testCreate(null, null, null, null, null, null);
        DefaultVirtualTerminal emptyTerm = new DefaultVirtualTerminal(wide);
        try (Screen screen = new TerminalScreen(emptyTerm)) {
            screen.startScreen();
            emptyPage.render(screen.newTextGraphics(), wide);
        }
        emptyPage.handleKey(new KeyStroke('x', false, false));
        assertTrue(emptyPage.testEventsOpen());
        emptyPage.handleKey(new KeyStroke('x', false, false));
        assertFalse(emptyPage.testEventsOpen());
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

        assertFalse(page.testEventsSidebarHidden());
        DashboardOverviewRenderer.EventsRect rect = DashboardOverviewRenderer.computeEventsRect(wide, true);
        int btnX = rect.x() + rect.width() - 5;
        int btnY = rect.y();
        page.handleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1, new TerminalPosition(btnX, btnY)));

        assertTrue(page.testEventsSidebarHidden());
        assertFalse(page.testEventsOpen());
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
