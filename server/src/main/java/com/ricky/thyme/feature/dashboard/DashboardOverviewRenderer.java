package com.ricky.thyme.feature.dashboard;

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.graphics.TextGraphics;
import com.ricky.thyme.feature.cpu.RCpuSnapshot;
import com.ricky.thyme.feature.disk.RDiskSnapshot;
import com.ricky.thyme.feature.gpu.RGpuSnapshot;
import com.ricky.thyme.feature.network.RNetworkSnapshot;
import com.ricky.thyme.feature.telemetry.EventLogBuffer;
import com.ricky.thyme.feature.telemetry.TimeSeriesBuffer;
import com.ricky.thyme.ui.Shell;
import com.ricky.thyme.ui.Theme;
import com.ricky.thyme.ui.widgets.Dock;
import com.ricky.thyme.ui.widgets.LineChart;
import com.ricky.thyme.ui.widgets.Panel;
import com.ricky.thyme.ui.widgets.Sparkline;
import com.ricky.thyme.ui.widgets.StatusPill;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Render-only responsive composition for the system overview.
 */
public final class DashboardOverviewRenderer {

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private static final String[] DOCK_LABELS = {"Home", "Containers"};

    private DashboardOverviewRenderer() {
        // Utility class.
    }

    /**
     * Draws the overview with the first KPI selected.
     */
    public static void testDraw(TextGraphics graphics, TerminalSize size, RDashboardSnapshot snapshot,
            TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory,
            EventLogBuffer eventLog, String error) {
        testDraw(graphics, size, snapshot, cpuHistory, memoryHistory,
                new TimeSeriesBuffer(), new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                eventLog, error, 0, false);
    }

    /**
     * Draws the overview at one of the supported terminal breakpoints.
     */
    public static void testDraw(TextGraphics graphics, TerminalSize size, RDashboardSnapshot snapshot,
            TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory,
            EventLogBuffer eventLog, String error, int selectedCard) {
        testDraw(graphics, size, snapshot, cpuHistory, memoryHistory,
                new TimeSeriesBuffer(), new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                eventLog, error, selectedCard, false);
    }

    /**
     * Compatibility overload for callers that only provide CPU and RAM histories.
     */
    public static void testDraw(TextGraphics graphics, TerminalSize size, RDashboardSnapshot snapshot,
            TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory,
            EventLogBuffer eventLog, String error, int selectedCard, boolean details) {
        cpuHistory = safeHistory(cpuHistory);
        memoryHistory = safeHistory(memoryHistory);
        eventLog = eventLog == null ? new EventLogBuffer() : eventLog;
        testDraw(graphics, size, snapshot, cpuHistory, memoryHistory,
                new TimeSeriesBuffer(), new TimeSeriesBuffer(), new TimeSeriesBuffer(),
                eventLog, error, selectedCard, details);
    }

    /**
     * Draws the overview or the selected KPI detail overlay.
     */
    public static void testDraw(TextGraphics graphics, TerminalSize size, RDashboardSnapshot snapshot,
            TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory,
            TimeSeriesBuffer networkRxHistory, TimeSeriesBuffer gpuHistory,
            TimeSeriesBuffer diskIoHistory,
            EventLogBuffer eventLog, String error, int selectedCard, boolean details) {
        testDraw(graphics, size, snapshot, cpuHistory, memoryHistory, new TimeSeriesBuffer(),
                networkRxHistory, gpuHistory, diskIoHistory, eventLog, error, selectedCard, details);
    }

    /**
     * Bounds of one collage tile in terminal coordinates.
     */
    record TileRect(int cardIndex, int x, int y, int width, int height) {

        boolean contains(int col, int row) {
            return col >= x && col < x + width && row >= y && row < y + height;
        }
    }

    /**
     * Bounds of the centered/full-width drill-in overlay.
     */
    record OverlayRect(int x, int y, int width, int height) {

        boolean contains(int col, int row) {
            return col >= x && col < x + width && row >= y && row < y + height;
        }
    }

    /**
     * Bounds of the Events sidebar panel in terminal coordinates.
     */
    record EventsRect(int x, int y, int width, int height) {

        boolean contains(int col, int row) {
            return col >= x && col < x + width && row >= y && row < y + height;
        }
    }

    static EventsRect computeEventsRect(TerminalSize size) {
        return computeEventsRect(size, true);
    }

    static EventsRect computeEventsRect(TerminalSize size, boolean showEvents) {
        if (!showEvents || size == null || size.getColumns() < 120 || size.getRows() < 15)
            return null;
        int width = size.getColumns();
        int height = size.getRows();
        int eventsWidth = slimEventsWidth(width);
        return new EventsRect(width - eventsWidth, 2, eventsWidth, height - 3);
    }

    private static int slimEventsWidth(int terminalWidth) {
        return Math.max(22, Math.min(26, terminalWidth / 5));
    }

    private static final String EVENTS_HIDE_LABEL = "[x]";

    static boolean hitTestEvents(TerminalSize size, int col, int row) {
        return hitTestEvents(size, col, row, true);
    }

    static boolean hitTestEvents(TerminalSize size, int col, int row, boolean showEvents) {
        EventsRect rect = computeEventsRect(size, showEvents);
        return rect != null && rect.contains(col, row);
    }

    static boolean hitTestEventsHide(TerminalSize size, int col, int row, boolean showEvents) {
        EventsRect rect = computeEventsRect(size, showEvents);
        if (rect == null || rect.width() < EVENTS_HIDE_LABEL.length() + 6)
            return false;
        int btnX = rect.x() + rect.width() - 5;
        int btnY = rect.y();
        if (Shell.isTouchMode())
            return col >= btnX - 1 && col <= btnX + EVENTS_HIDE_LABEL.length()
                    && row >= btnY - 1 && row <= btnY + 1;
        return row == btnY && col >= btnX && col < btnX + EVENTS_HIDE_LABEL.length();
    }

    static List<TileRect> testComputeTiles(TerminalSize size) {
        return computeTiles(size, 5);
    }

    static List<TileRect> computeTiles(TerminalSize size, int cardCount) {
        return computeTiles(size, cardCount, true);
    }

    static List<TileRect> computeTiles(TerminalSize size, int cardCount, boolean showEvents) {
        if (size == null || size.getColumns() < 48 || size.getRows() < 15)
            return List.of();
        int width = size.getColumns();
        int height = size.getRows();
        int contentY = 2;
        int footerY = height - 1;
        int contentHeight = footerY - contentY;
        boolean eventsVisible = showEvents && width >= 120;
        int eventsWidth = eventsVisible ? slimEventsWidth(width) : 0;
        int collageWidth = eventsVisible ? width - eventsWidth - 1 : width;
        int colGap = 1;
        int leftWidth = (collageWidth - colGap) / 2;
        int rightX = leftWidth + colGap;
        int rightWidth = collageWidth - rightX;
        int rowGap = contentHeight >= 26 ? 1 : 0;
        int usableHeight = contentHeight - rowGap * 2;
        int row0Height = usableHeight / 3;
        int row1Height = (usableHeight - row0Height) / 2;
        int row2Height = usableHeight - row0Height - row1Height;
        int row0Y = contentY;
        int row1Y = row0Y + row0Height + rowGap;
        int row2Y = row1Y + row1Height + rowGap;
        List<TileRect> tiles = new ArrayList<>(List.of(
                new TileRect(0, 0, row0Y, leftWidth, row0Height),
                new TileRect(1, rightX, row0Y, rightWidth, row0Height),
                new TileRect(2, 0, row1Y, leftWidth, row1Height),
                new TileRect(3, rightX, row1Y, rightWidth, row1Height)));
        if (cardCount <= 5)
            tiles.add(new TileRect(4, 0, row2Y, collageWidth, row2Height));
        else if (cardCount == 6) {
            tiles.add(new TileRect(4, 0, row2Y, leftWidth, row2Height));
            tiles.add(new TileRect(5, rightX, row2Y, rightWidth, row2Height));
        } else {
            int moreWidth = Math.max(8, Math.min(18, collageWidth / 4));
            int disksWidth = collageWidth - moreWidth - colGap;
            int fs1Width = (disksWidth - colGap) / 2;
            int fs2X = fs1Width + colGap;
            int fs2Width = disksWidth - fs2X;
            int moreX = disksWidth + colGap;
            tiles.add(new TileRect(4, 0, row2Y, fs1Width, row2Height));
            tiles.add(new TileRect(5, fs2X, row2Y, fs2Width, row2Height));
            tiles.add(new TileRect(6, moreX, row2Y, moreWidth, row2Height));
        }
        return List.copyOf(tiles);
    }

    static int testHitTestTile(TerminalSize size, int col, int row) {
        return hitTestTile(size, 5, col, row);
    }

    static int hitTestTile(TerminalSize size, int cardCount, int col, int row) {
        return hitTestTile(size, cardCount, col, row, true);
    }

    static int hitTestTile(TerminalSize size, int cardCount, int col, int row, boolean showEvents) {
        for (TileRect tile : computeTiles(size, cardCount, showEvents)) {
            if (tile.contains(col, row))
                return tile.cardIndex();
        }
        return -1;
    }

    static OverlayRect computeOverlayRect(TerminalSize size) {
        if (size == null || size.getColumns() < 48 || size.getRows() < 15)
            return null;
        return computeOverlayRect(size.getColumns(), size.getRows() - 1);
    }

    private static OverlayRect computeOverlayRect(int width, int height) {
        boolean fullWidth = width < 100;
        int overlayWidth = fullWidth ? width
                : Math.max(44, Math.min(width - 4, (int) Math.round(width * 0.85)));
        int overlayHeight = Math.max(11, Math.min(height - 1, (int) Math.round(height * 0.90)));
        int x = fullWidth ? 0 : (width - overlayWidth) / 2;
        int y = Math.max(2, (height - overlayHeight) / 2 + 1);
        return new OverlayRect(x, y, overlayWidth, overlayHeight);
    }

    /**
     * Draws the overview/detail with an explicit swap history.
     */
    public static void testDraw(TextGraphics graphics, TerminalSize size, RDashboardSnapshot snapshot,
            TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory, TimeSeriesBuffer swapHistory,
            TimeSeriesBuffer networkRxHistory, TimeSeriesBuffer gpuHistory,
            TimeSeriesBuffer diskIoHistory,
            EventLogBuffer eventLog, String error, int selectedCard, boolean details) {
        int width = size.getColumns();
        int height = size.getRows();
        graphics.setBackgroundColor(Theme.page());
        graphics.setForegroundColor(Theme.ink());
        graphics.fill(' ');
        if (width < 48 || height < 15) {
            Theme.put(graphics, 1, 1, Math.max(0, width - 2),
                    "Thyme requires a terminal of at least 48x15.", Theme.warm());
            return;
        }

        drawHeader(graphics, width, snapshot);
        int footerY = height - 1;
        drawFooter(graphics, width, footerY, false, "");
        drawOverview(graphics, size, snapshot, cpuHistory, memoryHistory, swapHistory,
                networkRxHistory, new TimeSeriesBuffer(), RGpuSeries.ofUtilization(gpuHistory),
                diskIoHistory, eventLog, error,
                selectedCard, List.of(), "", false, false);
        if (details) {
            drawDetail(graphics, width, footerY, snapshot, cpuHistory, memoryHistory,
                    networkRxHistory, new TimeSeriesBuffer(),
                    RGpuSeries.ofUtilization(gpuHistory), diskIoHistory, selectedCard,
                    TimeSeriesBuffer.Range.FIFTEEN_MINUTES, -1, false, true, List.of(), 0,
                    new int[0], List.of(), FilesystemIoMode.BOTH, -1);
        }
    }

    private static void drawOverview(TextGraphics graphics, TerminalSize size, RDashboardSnapshot snapshot,
            TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory, TimeSeriesBuffer swapHistory,
            TimeSeriesBuffer networkRxHistory, TimeSeriesBuffer networkTxHistory,
            RGpuSeries gpuSeries, TimeSeriesBuffer diskIoHistory,
            EventLogBuffer eventLog, String error, int selectedCard,
            List<RFilesystemSeries> filesystems, String eventFilter, boolean eventsFocused,
            boolean eventsSidebarHidden) {
        cpuHistory = safeHistory(cpuHistory);
        memoryHistory = safeHistory(memoryHistory);
        swapHistory = safeHistory(swapHistory);
        networkRxHistory = safeHistory(networkRxHistory);
        networkTxHistory = safeHistory(networkTxHistory);
        gpuSeries = gpuSeries == null ? RGpuSeries.empty() : gpuSeries;
        diskIoHistory = safeHistory(diskIoHistory);
        filesystems = filesystems == null ? List.of() : filesystems;
        eventLog = eventLog == null ? new EventLogBuffer() : eventLog;
        boolean showEvents = !eventsSidebarHidden && eventLog.size() > 0;
        List<ROverviewCard> cards = ROverviewCard.cards(snapshot);
        int clampedSelected = Math.max(0, Math.min(selectedCard, cards.size() - 1));
        for (TileRect tile : computeTiles(size, cards.size(), showEvents)) {
            ROverviewCard card = cards.get(tile.cardIndex());
            drawCollageTile(graphics, tile, card, snapshot, cpuHistory, memoryHistory, swapHistory,
                    networkRxHistory, networkTxHistory, gpuSeries, diskIoHistory,
                    filesystems, error, !eventsFocused && tile.cardIndex() == clampedSelected);
        }
        EventsRect eventsRect = computeEventsRect(size, showEvents);
        if (eventsRect != null)
            drawEvents(graphics, eventsRect.x(), eventsRect.y(), eventsRect.width(), eventsRect.height(),
                    eventLog, eventFilter, eventsFocused);
    }

    /**
     * Draws the overview and a detail overlay using the current interaction state.
     */
    public static void testDraw(TextGraphics graphics, TerminalSize size, RDashboardSnapshot snapshot,
            TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory,
            TimeSeriesBuffer networkRxHistory, TimeSeriesBuffer gpuHistory,
            TimeSeriesBuffer diskIoHistory,
            EventLogBuffer eventLog, String error, int selectedCard, boolean details,
            TimeSeriesBuffer.Range range, int cursor, boolean perCore, boolean explainer) {
        testDraw(graphics, size, snapshot, cpuHistory, memoryHistory, new TimeSeriesBuffer(), networkRxHistory, gpuHistory,
                diskIoHistory, eventLog, error, selectedCard, details, range, cursor, perCore,
                explainer, List.of(), 0, new int[0]);
    }

    /**
     * Draws the overview and detail overlay with per-core CPU histories.
     */
    public static void testDraw(TextGraphics graphics, TerminalSize size, RDashboardSnapshot snapshot,
            TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory, TimeSeriesBuffer swapHistory,
            TimeSeriesBuffer networkRxHistory, TimeSeriesBuffer gpuHistory,
            TimeSeriesBuffer diskIoHistory, EventLogBuffer eventLog, String error,
            int selectedCard, boolean details, TimeSeriesBuffer.Range range, int cursor,
            boolean perCore, boolean explainer, List<TimeSeriesBuffer> coreHistories,
            int selectedCore, int[] coreCursors) {
        testDraw(graphics, size, snapshot, cpuHistory, memoryHistory, swapHistory,
                networkRxHistory, gpuHistory, diskIoHistory, eventLog, error,
                selectedCard, details, range, cursor, perCore, explainer,
                coreHistories, selectedCore, coreCursors, List.of(), false);
    }

    /**
     * Draws the overview and detail overlay with per-filesystem I/O tiles.
     */
    public static void testDraw(TextGraphics graphics, TerminalSize size, RDashboardSnapshot snapshot,
            TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory, TimeSeriesBuffer swapHistory,
            TimeSeriesBuffer networkRxHistory, TimeSeriesBuffer gpuHistory,
            TimeSeriesBuffer diskIoHistory, EventLogBuffer eventLog, String error,
            int selectedCard, boolean details, TimeSeriesBuffer.Range range, int cursor,
            boolean perCore, boolean explainer, List<TimeSeriesBuffer> coreHistories,
            int selectedCore, int[] coreCursors, List<RFilesystemSeries> filesystems,
            boolean filesystemWrite) {
        testDraw(graphics, size, snapshot, cpuHistory, memoryHistory, swapHistory,
                networkRxHistory, gpuHistory, diskIoHistory, eventLog, error,
                selectedCard, details, range, cursor, perCore, explainer,
                coreHistories, selectedCore, coreCursors, filesystems,
                filesystemWrite, false, "");
    }

    /**
     * Draws the overview and detail overlay with support for event log filtering.
     */
    public static void testDraw(TextGraphics graphics, TerminalSize size, RDashboardSnapshot snapshot,
            TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory, TimeSeriesBuffer swapHistory,
            TimeSeriesBuffer networkRxHistory, TimeSeriesBuffer gpuHistory,
            TimeSeriesBuffer diskIoHistory, EventLogBuffer eventLog, String error,
            int selectedCard, boolean details, TimeSeriesBuffer.Range range, int cursor,
            boolean perCore, boolean explainer, List<TimeSeriesBuffer> coreHistories,
            int selectedCore, int[] coreCursors, List<RFilesystemSeries> filesystems,
            boolean filesystemWrite, boolean filteringEvents, String eventFilter) {
        testDraw(graphics, size, snapshot, cpuHistory, memoryHistory, swapHistory,
                networkRxHistory, gpuHistory, diskIoHistory, eventLog, error,
                selectedCard, details, range, cursor, perCore, explainer,
                coreHistories, selectedCore, coreCursors, filesystems,
                filesystemWrite, filteringEvents, eventFilter, -1);
    }

    /**
     * Draws the overview and detail overlay without network history.
     */
    public static void testDraw(TextGraphics graphics, TerminalSize size, RDashboardSnapshot snapshot,
            TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory, TimeSeriesBuffer swapHistory,
            TimeSeriesBuffer networkRxHistory, TimeSeriesBuffer gpuHistory,
            TimeSeriesBuffer diskIoHistory, EventLogBuffer eventLog, String error,
            int selectedCard, boolean details, TimeSeriesBuffer.Range range, int cursor,
            boolean perCore, boolean explainer, List<TimeSeriesBuffer> coreHistories,
            int selectedCore, int[] coreCursors, List<RFilesystemSeries> filesystems,
            boolean filesystemWrite, boolean filteringEvents, String eventFilter,
            int selectedFilesystem) {
        draw(graphics, size, snapshot, cpuHistory, memoryHistory, swapHistory,
                networkRxHistory, new TimeSeriesBuffer(), gpuHistory, diskIoHistory, eventLog, error,
                selectedCard, details, range, cursor, perCore, explainer, coreHistories,
                selectedCore, coreCursors, filesystems, filesystemWrite, filteringEvents,
                eventFilter, selectedFilesystem);
    }

    /**
     * Draws the overview and detail overlay with an explicit selected filesystem index.
     */
    public static void draw(TextGraphics graphics, TerminalSize size, RDashboardSnapshot snapshot,
            TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory, TimeSeriesBuffer swapHistory,
            TimeSeriesBuffer networkRxHistory, TimeSeriesBuffer networkTxHistory,
            TimeSeriesBuffer gpuHistory,
            TimeSeriesBuffer diskIoHistory, EventLogBuffer eventLog, String error,
            int selectedCard, boolean details, TimeSeriesBuffer.Range range, int cursor,
            boolean perCore, boolean explainer, List<TimeSeriesBuffer> coreHistories,
            int selectedCore, int[] coreCursors, List<RFilesystemSeries> filesystems,
            boolean filesystemWrite, boolean filteringEvents, String eventFilter,
            int selectedFilesystem) {
        draw(graphics, size, snapshot, cpuHistory, memoryHistory, swapHistory,
                networkRxHistory, networkTxHistory, gpuHistory, diskIoHistory, eventLog, error,
                selectedCard, details, range, cursor, perCore, explainer, coreHistories,
                selectedCore, coreCursors, filesystems, filesystemWrite, filteringEvents,
                eventFilter, selectedFilesystem, false, false, 0);
    }

    /**
     * Draws the overview, optional KPI detail overlay, or Events drill-in overlay.
     */
    public static void draw(TextGraphics graphics, TerminalSize size, RDashboardSnapshot snapshot,
            TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory, TimeSeriesBuffer swapHistory,
            TimeSeriesBuffer networkRxHistory, TimeSeriesBuffer networkTxHistory,
            TimeSeriesBuffer gpuHistory,
            TimeSeriesBuffer diskIoHistory, EventLogBuffer eventLog, String error,
            int selectedCard, boolean details, TimeSeriesBuffer.Range range, int cursor,
            boolean perCore, boolean explainer, List<TimeSeriesBuffer> coreHistories,
            int selectedCore, int[] coreCursors, List<RFilesystemSeries> filesystems,
            boolean filesystemWrite, boolean filteringEvents, String eventFilter,
            int selectedFilesystem, boolean eventsFocused, boolean eventsOpen,
            int selectedEventIndex) {
        draw(graphics, size, snapshot, cpuHistory, memoryHistory, swapHistory,
                networkRxHistory, networkTxHistory, RGpuSeries.ofUtilization(gpuHistory),
                diskIoHistory, eventLog, error, selectedCard, details, range, cursor,
                perCore, explainer, coreHistories, selectedCore, coreCursors, filesystems,
                filesystemWrite, filteringEvents, eventFilter, selectedFilesystem,
                eventsFocused, eventsOpen, selectedEventIndex);
    }

    /** Display mode for the Disk I/O drill-in chart. */
    public enum FilesystemIoMode {
        BOTH, READ, WRITE;

        public FilesystemIoMode next() {
            return switch (this) {
                case BOTH -> READ;
                case READ -> WRITE;
                case WRITE -> BOTH;
            };
        }
    }

    /**
     * Draws the overview, optional KPI detail overlay, or Events drill-in overlay with full GPU series.
     */
    public static void draw(TextGraphics graphics, TerminalSize size, RDashboardSnapshot snapshot,
            TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory, TimeSeriesBuffer swapHistory,
            TimeSeriesBuffer networkRxHistory, TimeSeriesBuffer networkTxHistory,
            RGpuSeries gpuSeries,
            TimeSeriesBuffer diskIoHistory, EventLogBuffer eventLog, String error,
            int selectedCard, boolean details, TimeSeriesBuffer.Range range, int cursor,
            boolean perCore, boolean explainer, List<TimeSeriesBuffer> coreHistories,
            int selectedCore, int[] coreCursors, List<RFilesystemSeries> filesystems,
            boolean filesystemWrite, boolean filteringEvents, String eventFilter,
            int selectedFilesystem, boolean eventsFocused, boolean eventsOpen,
            int selectedEventIndex) {
        draw(graphics, size, snapshot, cpuHistory, memoryHistory, swapHistory, networkRxHistory,
                networkTxHistory, gpuSeries, diskIoHistory, eventLog, error, selectedCard, details,
                range, cursor, perCore, explainer, coreHistories, selectedCore, coreCursors,
                filesystems, filesystemWrite ? FilesystemIoMode.WRITE : FilesystemIoMode.BOTH,
                filteringEvents, eventFilter, selectedFilesystem, eventsFocused, eventsOpen,
                selectedEventIndex);
    }

    /**
     * Draws the overview, optional KPI detail overlay, or Events drill-in overlay with explicit Disk I/O mode.
     */
    public static void draw(TextGraphics graphics, TerminalSize size, RDashboardSnapshot snapshot,
            TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory, TimeSeriesBuffer swapHistory,
            TimeSeriesBuffer networkRxHistory, TimeSeriesBuffer networkTxHistory,
            RGpuSeries gpuSeries,
            TimeSeriesBuffer diskIoHistory, EventLogBuffer eventLog, String error,
            int selectedCard, boolean details, TimeSeriesBuffer.Range range, int cursor,
            boolean perCore, boolean explainer, List<TimeSeriesBuffer> coreHistories,
            int selectedCore, int[] coreCursors, List<RFilesystemSeries> filesystems,
            FilesystemIoMode filesystemIoMode, boolean filteringEvents, String eventFilter,
            int selectedFilesystem, boolean eventsFocused, boolean eventsOpen,
            int selectedEventIndex) {
        draw(graphics, size, snapshot, cpuHistory, memoryHistory, swapHistory, networkRxHistory,
                networkTxHistory, gpuSeries, diskIoHistory, eventLog, error, selectedCard, details,
                range, cursor, perCore, explainer, coreHistories, selectedCore, coreCursors,
                filesystems, filesystemIoMode, filteringEvents, eventFilter, selectedFilesystem,
                eventsFocused, eventsOpen, selectedEventIndex, false);
    }

    /**
     * Draws the overview, optional KPI detail overlay, or Events drill-in overlay with explicit sidebar toggle.
     */
    public static void draw(TextGraphics graphics, TerminalSize size, RDashboardSnapshot snapshot,
            TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory, TimeSeriesBuffer swapHistory,
            TimeSeriesBuffer networkRxHistory, TimeSeriesBuffer networkTxHistory,
            RGpuSeries gpuSeries,
            TimeSeriesBuffer diskIoHistory, EventLogBuffer eventLog, String error,
            int selectedCard, boolean details, TimeSeriesBuffer.Range range, int cursor,
            boolean perCore, boolean explainer, List<TimeSeriesBuffer> coreHistories,
            int selectedCore, int[] coreCursors, List<RFilesystemSeries> filesystems,
            FilesystemIoMode filesystemIoMode, boolean filteringEvents, String eventFilter,
            int selectedFilesystem, boolean eventsFocused, boolean eventsOpen,
            int selectedEventIndex, boolean eventsSidebarHidden) {
        filesystems = filesystems == null ? List.of() : filesystems;
        eventLog = eventLog == null ? new EventLogBuffer() : eventLog;
        gpuSeries = gpuSeries == null ? RGpuSeries.empty() : gpuSeries;
        filesystemIoMode = filesystemIoMode == null ? FilesystemIoMode.BOTH : filesystemIoMode;
        int width = size.getColumns();
        int height = size.getRows();
        graphics.setBackgroundColor(Theme.page());
        graphics.setForegroundColor(Theme.ink());
        graphics.fill(' ');
        if (width < 48 || height < 15) {
            Theme.put(graphics, 1, 1, Math.max(0, width - 2),
                    "Thyme requires a terminal of at least 48x15.", Theme.warm());
            return;
        }
        drawHeader(graphics, width, snapshot);
        drawFooter(graphics, width, height - 1, filteringEvents && !eventsOpen, eventFilter);
        drawOverview(graphics, size, snapshot, cpuHistory, memoryHistory, swapHistory,
                networkRxHistory, networkTxHistory, gpuSeries, diskIoHistory, eventLog, error,
                selectedCard, filesystems, eventFilter, eventsFocused, eventsSidebarHidden);
        if (eventsOpen)
            EventsOverlayRenderer.draw(graphics, width, height, eventLog, filteringEvents,
                    eventFilter, selectedEventIndex);
        else if (details) {
            drawDetail(graphics, width, height - 1, snapshot, cpuHistory, memoryHistory,
                    networkRxHistory, networkTxHistory, gpuSeries, diskIoHistory, selectedCard,
                    range, cursor, perCore, explainer, coreHistories, selectedCore, coreCursors,
                    filesystems, filesystemIoMode, selectedFilesystem);
        }
    }

    private static TimeSeriesBuffer safeHistory(TimeSeriesBuffer history) {
        return history == null ? new TimeSeriesBuffer() : history;
    }

    private static void drawDetail(TextGraphics graphics, int width, int height,
            RDashboardSnapshot snapshot, TimeSeriesBuffer cpuHistory,
            TimeSeriesBuffer memoryHistory,
            TimeSeriesBuffer networkRxHistory, TimeSeriesBuffer networkTxHistory,
            RGpuSeries gpuSeries,
            TimeSeriesBuffer diskIoHistory, int selectedCard,
            TimeSeriesBuffer.Range range, int cursor, boolean perCore, boolean explainer,
            List<TimeSeriesBuffer> coreHistories, int selectedCore, int[] coreCursors,
            List<RFilesystemSeries> filesystems, FilesystemIoMode filesystemIoMode, int selectedFilesystem) {
        ROverviewCard card = cardAt(snapshot, selectedCard);
        if (card.filesystem() || card.moreFilesystems()) {
            drawFilesystemDetail(graphics, width, height,
                    detailFilesystems(snapshot, filesystems, card), card,
                    range, cursor, explainer, filesystemIoMode,
                    card.filesystem() ? 0 : selectedFilesystem);
            return;
        }
        if (card.kind() == ROverviewCard.Kind.GPU) {
            DashboardTileDetails.drawGpuDetail(graphics, width, height, snapshot, gpuSeries,
                    range, cursor, explainer, rangeTabs(range), timeLabels(range));
            return;
        }
        TimeSeriesBuffer gpuHistory = gpuSeries == null ? null : gpuSeries.utilization();
        String label = card.detailLabel();
        OverlayRect rect = computeOverlayRect(width, height);
        boolean fullWidth = width < 100;
        int overlayWidth = rect.width();
        int overlayHeight = rect.height();
        int x = rect.x();
        int y = rect.y();
        graphics.setBackgroundColor(Theme.surface());
        // Full-width overlays clear the whole area below the header to avoid
        // overview residue (panel borders) showing outside the overlay rect.
        int fillHeight = fullWidth ? height - y : overlayHeight;
        graphics.fillRectangle(new TerminalPosition(x, y), new TerminalSize(overlayWidth, fillHeight), ' ');
        Panel.draw(graphics, x, y, overlayWidth, overlayHeight,
                Shell.isTouchMode() ? label : label + "  ·  Esc close");
        int innerX = x + 2;
        int innerW = overlayWidth - 4;
        TimeSeriesBuffer history = historyForCard(selectedCard, cpuHistory, memoryHistory,
                networkRxHistory, gpuHistory, diskIoHistory);
        drawStatsBar(graphics, innerX, y + 2, innerW, snapshot, card, history,
                networkTxHistory, selectedCard, range);
        boolean touchMode = Shell.isTouchMode();
        drawRangePills(graphics, innerX, y + 3, innerW, range);
        if (selectedCard == 0)
            drawCpuModeTabs(graphics, innerX, y + 3, innerW, perCore, touchMode);
        if (perCore && card.kind() == ROverviewCard.Kind.CPU) {
            int chartY = y + 4;
            boolean compact = overlayHeight < 20;
            int gridHeight = Math.max(3, overlayHeight - (explainer ? 13 : 10));
            if (compact)
                gridHeight = Math.max(1, overlayHeight - 5);
            String coverage = cpuHistory.coverageNote(range);
            if (coverage != null && innerW >= 58)
                Theme.put(graphics, innerX + 17, y + 3, Math.max(0, innerW - 44), coverage, Theme.inkMuted());
            List<RCpuSnapshot.Core> cores = snapshot == null || snapshot.cpu() == null
                    ? List.of() : snapshot.cpu().cores();
            drawPerCoreGrid(graphics, innerX, chartY, innerW, gridHeight,
                    cores, coreHistories, range, selectedCore, coreCursors);
            int detailY = chartY + gridHeight + 1;
            if (!compact && explainer && detailY < y + overlayHeight - 2) {
                Panel.draw(graphics, innerX, detailY, innerW, 3, "What is CPU?");
                Theme.put(graphics, innerX + 1, detailY + 1, innerW - 2,
                        explanation(0), Theme.inkSecondary());
                detailY += 4;
            }
            if (!compact)
                drawDetailSummary(graphics, snapshot, selectedCard, innerX, detailY, innerW, true, selectedCore);
            if (!touchMode)
                Theme.put(graphics, innerX, y + overlayHeight - 1, innerW,
                        footerHint(innerW,
                                "↑↓ core   ←/→ drill-in   h/l cursor   [ ] range   Tab total/per-core   Esc close",
                                "↑↓ core  ←/→ drill  [ ]  Tab  Esc"),
                        Theme.inkMuted());
            return;
        }
        boolean compact = overlayHeight < 20;
        double[] samples = history == null ? new double[0] : history.samples(range);
        int chartY = y + 4;
        int chartHeight = Math.max(4, overlayHeight - (explainer ? 13 : 10));
        boolean network = card.kind() == ROverviewCard.Kind.NETWORK;
        double[] txSamples = network && networkTxHistory != null
                ? networkTxHistory.samples(range) : new double[0];
        double max = network
                ? Math.max(axisMaximum(selectedCard, samples, overlayWidth - 2),
                        axisMaximum(selectedCard, txSamples, overlayWidth - 2))
                : axisMaximum(selectedCard, samples, overlayWidth - 2);
        int noteY = chartY + chartHeight;
        if (history == null)
            Theme.put(graphics, innerX, chartY, innerW, "history unavailable for this metric", Theme.inkMuted());
        else {
            String coverage = history.coverageNote(range);
            if (network) {
                LineChart.drawMirrored(graphics, x + 1, chartY, overlayWidth - 2, chartHeight, label,
                        chartUnit(selectedCard),
                        new LineChart.Series("up", txSamples, Theme.netTxSeries(), false),
                        new LineChart.Series("down", samples, Theme.netRxSeries(), false, Theme.netRxGradient()),
                        max, cursor, compact ? coverage : null, timeLabels(range), Theme.BRAILLE);
            } else {
                LineChart.draw(graphics, x + 1, chartY, overlayWidth - 2, chartHeight, label,
                        chartUnit(selectedCard), samples, max, seriesColor(selectedCard),
                        gradientFor(selectedCard), cursor,
                        compact ? coverage : null, timeLabels(range), Theme.BRAILLE);
            }
            if (!compact) {
                drawCardLegend(graphics, innerX, noteY, innerW, selectedCard, coverage);
                noteY++;
            }
            if (cursor >= 0 && cursor < samples.length && !Double.isNaN(samples[cursor])) {
                String readout = network
                        ? "▸ cursor ↓" + formatMetric(samples[cursor], selectedCard)
                        : "▸ cursor " + formatMetric(samples[cursor], selectedCard);
                if (network && cursor < txSamples.length && !Double.isNaN(txSamples[cursor]))
                    readout = readout + "   ↑" + formatMetric(txSamples[cursor], selectedCard);
                Theme.put(graphics, innerX, noteY, innerW, readout, Theme.accent());
                noteY++;
            }
        }
        int detailY = noteY;
        if (explainer && detailY < y + overlayHeight - 2) {
            Panel.draw(graphics, innerX, detailY, innerW, 3, "What is " + label + "?");
            Theme.put(graphics, innerX + 1, detailY + 1, innerW - 2, explanation(selectedCard), Theme.inkSecondary());
            detailY += 4;
        }
        drawDetailSummary(graphics, snapshot, selectedCard, innerX, detailY, innerW, perCore, selectedCore);
        if (!touchMode)
            Theme.put(graphics, innerX, y + overlayHeight - 1, innerW,
                    footerHint(innerW,
                            "←/→ drill-in   h/l cursor   [ ] range   e explain   Esc close",
                            "←/→ drill  h/l cur  [ ] range  e  Esc"),
                    Theme.inkMuted());
    }

    /**
     * Full key hint when it fits, otherwise a compact variant.
     */
    private static String footerHint(int width, String full, String compact) {
        return width >= full.length() ? full : compact;
    }

    private static ROverviewCard cardAt(RDashboardSnapshot snapshot, int index) {
        List<ROverviewCard> cards = ROverviewCard.cards(snapshot);
        return cards.get(Math.max(0, Math.min(index, cards.size() - 1)));
    }

    private static List<RFilesystemSeries> detailFilesystems(RDashboardSnapshot snapshot,
            List<RFilesystemSeries> filesystems, ROverviewCard card) {
        List<RFilesystemSeries> result = new ArrayList<>();
        if (card.filesystem()) {
            RFilesystemSeries match = findFilesystem(filesystems, card.mountPoint());
            if (match != null)
                result.add(match);
        } else {
            for (RDiskSnapshot.Filesystem overflow : ROverviewCard.overflowFilesystems(snapshot)) {
                RFilesystemSeries match = findFilesystem(filesystems, overflow.mountPoint());
                if (match != null)
                    result.add(match);
            }
        }
        return result;
    }

    private static void drawStatsBar(TextGraphics graphics, int x, int y, int width,
            RDashboardSnapshot snapshot, ROverviewCard card, TimeSeriesBuffer history,
            TimeSeriesBuffer networkTxHistory, int selectedCard, TimeSeriesBuffer.Range range) {
        if (card.kind() == ROverviewCard.Kind.NETWORK) {
            int col = x;
            int limit = x + width;
            col = putColored(graphics, col, y, limit, "Down  ", Theme.inkMuted(), false);
            col = putColored(graphics, col, y, limit, current(history, range, selectedCard), Theme.netRxSeries(), true);
            col = putColored(graphics, col, y, limit, "   Up  ", Theme.inkMuted(), false);
            col = putColored(graphics, col, y, limit, current(networkTxHistory, range, selectedCard), Theme.netTxSeries(), true);
            col = putColored(graphics, col, y, limit, "   Peak  ", Theme.inkMuted(), false);
            putColored(graphics, col, y, limit, networkPeak(history, networkTxHistory, range), Theme.ink(), false);
            return;
        }
        String current = current(history, range, selectedCard);
        String average = aggregate(history, selectedCard, range, false);
        String peak = aggregate(history, selectedCard, range, true);
        if (card.kind() == ROverviewCard.Kind.GPU) {
            RGpuSnapshot gpu = firstGpu(snapshot == null ? null : snapshot.gpu());
            StringBuilder bar = new StringBuilder("Current  ").append(current)
                    .append("   Average  ").append(average)
                    .append("   Peak  ").append(peak);
            if (gpu != null) {
                if (gpu.graphicsClockMhz() != null)
                    bar.append("   Core  ").append(gpu.graphicsClockMhz()).append(" MHz");
                if (gpu.memoryClockMhz() != null)
                    bar.append("   Mem  ").append(gpu.memoryClockMhz()).append(" MHz");
                if (gpu.temperatureCelsius() != null)
                    bar.append("   Temp  ").append(temperature(gpu.temperatureCelsius()));
                if (gpu.powerWatts() != null)
                    bar.append("   Power  ")
                            .append(DashboardTileDetails.formatPowerPair(gpu.powerWatts(), gpu.powerLimitWatts()));
            }
            Theme.put(graphics, x, y, width, bar.toString(), Theme.ink());
            return;
        }
        if (card.kind() != ROverviewCard.Kind.CPU) {
            Theme.put(graphics, x, y, width,
                    "Current  " + current + "   Average  " + average + "   Peak  " + peak,
                    Theme.ink());
            return;
        }
        RCpuSnapshot cpu = snapshot == null ? null : snapshot.cpu();
        Double celsius = cpu == null ? null : cpu.temperatureCelsius();
        String base = width >= 58
                ? "Current  " + current + "   Average  " + average + "   Peak  " + peak + "   Temp  "
                : "Cur " + current + "  Avg " + average + "  Peak " + peak + "  ";
        Theme.put(graphics, x, y, width, base, Theme.ink());
        int col = x + base.length();
        if (col < x + width) {
            String tempText = temperature(celsius);
            Theme.put(graphics, col, y, x + width - col, tempText, Theme.temperatureColor(celsius), true);
            col += tempText.length();
        }
        if (cpu != null && col < x + width) {
            String freq = DashboardTileDetails.formatFrequencyHz(cpu.highestFrequencyHz());
            StringBuilder extra = new StringBuilder();
            if (freq != null)
                extra.append("   Freq  ").append(freq);
            if (cpu.packagePowerWatts() != null)
                extra.append("   Power  ").append(DashboardTileDetails.formatWatts(cpu.packagePowerWatts()));
            if (!extra.isEmpty())
                Theme.put(graphics, col, y, x + width - col, extra.toString(), Theme.inkSecondary());
        }
    }

    private static String networkPeak(TimeSeriesBuffer rx, TimeSeriesBuffer tx,
            TimeSeriesBuffer.Range range) {
        double peak = Double.NaN;
        for (TimeSeriesBuffer history : new TimeSeriesBuffer[]{rx, tx}) {
            if (history == null)
                continue;
            double value = history.peak(range);
            if (!Double.isNaN(value) && (Double.isNaN(peak) || value > peak))
                peak = value;
        }
        return Double.isNaN(peak) ? "n/a" : formatMetric(peak, 2);
    }

    private static String networkSummary(RNetworkSnapshot network) {
        StringBuilder text = new StringBuilder("interfaces ").append(network.interfaces().size());
        for (RNetworkSnapshot.Interface item : network.interfaces())
            text.append("   ").append(item.name())
                    .append(" ↓").append(mbpsRate(mbps(item.rxBytesPerSecond())))
                    .append(" ↑").append(mbpsRate(mbps(item.txBytesPerSecond())));
        return text.toString();
    }

    /**
     * Draws the Disk I/O drill-in overlay; when multiple filesystems exist, {@code selectedFilesystem} chooses the active mount and {@code write} toggles Read/Write.
     */
    private static void drawFilesystemDetail(TextGraphics graphics, int width, int height,
            List<RFilesystemSeries> filesystems, ROverviewCard card,
            TimeSeriesBuffer.Range range, int cursor, boolean explainer,
            FilesystemIoMode mode, int selectedFilesystem) {
        OverlayRect rect = computeOverlayRect(width, height);
        String heading = card.moreFilesystems() ? "Other disks" : "Disk I/O";
        boolean fullWidth = width < 100;
        int overlayWidth = rect.width();
        int overlayHeight = rect.height();
        int x = rect.x();
        int y = rect.y();
        graphics.setBackgroundColor(Theme.surface());
        // Full-width overlays clear the whole area below the header to avoid
        // overview residue (panel borders) showing outside the overlay rect.
        int fillHeight = fullWidth ? height - y : overlayHeight;
        graphics.fillRectangle(new TerminalPosition(x, y), new TerminalSize(overlayWidth, fillHeight), ' ');
        int innerX = x + 2;
        int innerW = overlayWidth - 4;
        boolean touchMode = Shell.isTouchMode();
        if (filesystems == null || filesystems.isEmpty()) {
            Panel.draw(graphics, x, y, overlayWidth, overlayHeight,
                    heading + "  ·  " + card.detailLabel() + (touchMode ? "" : "  ·  Esc close"));
            Theme.put(graphics, innerX, y + 2, innerW,
                    "Filesystem " + card.detailLabel() + " is no longer available", Theme.inkMuted());
            if (!touchMode)
                Theme.put(graphics, innerX, y + overlayHeight - 1, innerW,
                        "Esc close", Theme.inkMuted());
            return;
        }
        int fsIndex = resolveFilesystemIndex(filesystems, card.mountPoint(), selectedFilesystem);
        RFilesystemSeries filesystem = filesystems.get(fsIndex);
        boolean multiFs = filesystems.size() > 1;
        String suffix = touchMode ? "" : "  ·  Esc close";
        String title = multiFs
                ? heading + "  ·  " + filesystem.mountPoint() + " (" + (fsIndex + 1) + "/" + filesystems.size() + ")" + suffix
                : heading + "  ·  " + filesystem.mountPoint() + suffix;
        Panel.draw(graphics, x, y, overlayWidth, overlayHeight, title);
        int statCol = innerX;
        int statLimit = innerX + innerW;
        statCol = putColored(graphics, statCol, y + 2, statLimit, "Read ", Theme.inkMuted(), false);
        statCol = putColored(graphics, statCol, y + 2, statLimit,
                mibRate(mib(filesystem.readBytesPerSecond())), Theme.ioSeries(), true);
        statCol = putColored(graphics, statCol, y + 2, statLimit, "   Write ", Theme.inkMuted(), false);
        statCol = putColored(graphics, statCol, y + 2, statLimit,
                mibRate(mib(filesystem.writeBytesPerSecond())), Theme.swapSeries(), true);
        statCol = putColored(graphics, statCol, y + 2, statLimit, "   Active ", Theme.inkMuted(), false);
        putColored(graphics, statCol, y + 2, statLimit,
                activeText(filesystem.utilizationPercent()),
                Theme.utilizationColor(filesystem.utilizationPercent()), false);
        TimeSeriesBuffer primaryHistory = mode == FilesystemIoMode.WRITE
                ? filesystem.writeHistory() : filesystem.readHistory();
        String coverage = primaryHistory.coverageNote(range);
        boolean compact = overlayHeight < 20;
        drawRangePills(graphics, innerX, y + 3, innerW, range);
        drawDiskModeTabs(graphics, innerX, y + 3, innerW, mode, touchMode);
        if (multiFs && innerW >= 68) {
            String selector = appendFilesystemSelector("", filesystems, fsIndex, Math.max(0, innerW - 48)).trim();
            if (!selector.isEmpty())
                Theme.put(graphics, innerX + 17, y + 3, Math.max(0, innerW - 48), selector, Theme.inkMuted());
        } else if (compact && coverage != null && innerW >= 58) {
            Theme.put(graphics, innerX + 17, y + 3, Math.max(0, innerW - 48), coverage, Theme.inkMuted());
        }
        int chartY = y + 4;
        int chartHeight = compact
                ? Math.max(3, overlayHeight - 5)
                : Math.max(4, overlayHeight - (explainer ? 13 : 10));
        double[] readSamples = filesystem.readHistory().samples(range);
        double[] writeSamples = filesystem.writeHistory().samples(range);
        if (mode == FilesystemIoMode.BOTH) {
            double max = diskScaleOver(readSamples, writeSamples,
                    LineChart.sampleCapacity(overlayWidth - 2, "MB/s", Theme.BRAILLE));
            LineChart.drawMirrored(graphics, x + 1, chartY, overlayWidth - 2, chartHeight,
                    filesystem.mountPoint() + " · read / write", "MB/s",
                    new LineChart.Series("read", readSamples, Theme.ioSeries(), false, Theme.ioGradient()),
                    new LineChart.Series("write", writeSamples, Theme.swapSeries(), false),
                    max, cursor, null, timeLabels(range), Theme.BRAILLE);
        } else {
            boolean write = mode == FilesystemIoMode.WRITE;
            double[] samples = write ? writeSamples : readSamples;
            String series = write ? "write" : "read";
            TextColor seriesColor = write ? Theme.swapSeries() : Theme.ioSeries();
            LineChart.draw(graphics, x + 1, chartY, overlayWidth - 2, chartHeight,
                    filesystem.mountPoint() + " · " + series, "MB/s", samples,
                    diskScaleOver(samples, LineChart.sampleCapacity(overlayWidth - 2, "MB/s", Theme.BRAILLE)),
                    seriesColor, write ? null : Theme.ioGradient(), cursor, null,
                    timeLabels(range), Theme.BRAILLE);
        }
        int noteY = chartY + chartHeight;
        if (!compact) {
            if (mode == FilesystemIoMode.BOTH) {
                drawTwoSeriesLegend(graphics, innerX, noteY, innerW,
                        "▲ read", Theme.ioSeries(),
                        "▼ write", Theme.swapSeries(), coverage);
            } else if (mode == FilesystemIoMode.WRITE) {
                drawSingleSeriesLegend(graphics, innerX, noteY, innerW,
                        "● write", Theme.swapSeries(), coverage);
            } else {
                drawSingleSeriesLegend(graphics, innerX, noteY, innerW,
                        "● read", Theme.ioSeries(), coverage);
            }
            noteY++;
        }
        int detailY = noteY;
        if (mode == FilesystemIoMode.BOTH) {
            if (cursor >= 0 && (cursor < readSamples.length || cursor < writeSamples.length)) {
                String readout = "▸ " + filesystem.mountPoint()
                        + "  read " + mibRate(mibAt(readSamples, cursor))
                        + "   write " + mibRate(mibAt(writeSamples, cursor));
                Theme.put(graphics, innerX, detailY, innerW, readout, Theme.accent());
                detailY++;
            }
        } else {
            boolean write = mode == FilesystemIoMode.WRITE;
            double[] samples = write ? writeSamples : readSamples;
            if (cursor >= 0 && cursor < samples.length) {
                String readout = "▸ " + filesystem.mountPoint()
                        + "  " + (write ? "write" : "read") + " " + mibRate(mibAt(samples, cursor));
                Theme.put(graphics, innerX, detailY, innerW, readout, Theme.accent());
                detailY++;
            }
        }
        if (!compact && explainer && detailY < y + overlayHeight - 2) {
            Panel.draw(graphics, innerX, detailY, innerW, 3, "What is Disk I/O?");
            Theme.put(graphics, innerX + 1, detailY + 1, innerW - 2,
                    explanation(4), Theme.inkSecondary());
            detailY += 4;
        }
        if (!compact && detailY < y + overlayHeight - 1)
            Theme.put(graphics, innerX, detailY, innerW,
                    filesystemSummary(filesystem), Theme.inkSecondary());
        if (!touchMode)
            Theme.put(graphics, innerX, y + overlayHeight - 1, innerW,
                    multiFs
                            ? footerHint(innerW,
                                    "←/→ drill-in   ↑↓ disk   Tab both/read/write   h/l cursor   [ ] range   e explain   Esc close",
                                    "←/→ drill  ↑↓ disk  Tab I/O  Esc")
                            : footerHint(innerW,
                                    "←/→ drill-in   Tab both/read/write   h/l cursor   [ ] range   e explain   Esc close",
                                    "←/→ drill  Tab I/O  h/l cur  Esc"),
                    Theme.inkMuted());
    }

    private static int resolveFilesystemIndex(List<RFilesystemSeries> filesystems,
            String mountPoint, int selectedFilesystem) {
        if (selectedFilesystem >= 0 && selectedFilesystem < filesystems.size())
            return selectedFilesystem;
        if (mountPoint != null) {
            for (int index = 0; index < filesystems.size(); index++) {
                if (filesystems.get(index).mountPoint().equals(mountPoint))
                    return index;
            }
        }
        return 0;
    }

    private static String appendFilesystemSelector(String baseControls,
            List<RFilesystemSeries> filesystems, int activeIndex, int innerW) {
        int budget = innerW - baseControls.length() - 3;
        if (budget < 10)
            return baseControls;
        StringBuilder full = new StringBuilder("Disk:");
        for (int index = 0; index < filesystems.size(); index++) {
            String mount = filesystems.get(index).mountPoint();
            full.append(' ').append(index == activeIndex ? "[" + mount + "]" : mount);
        }
        full.append(" (↑↓)");
        if (full.length() <= budget)
            return baseControls + "   " + full;
        String compact = "Disk " + (activeIndex + 1) + "/" + filesystems.size() + " (↑↓)";
        return compact.length() <= budget ? baseControls + "   " + compact : baseControls;
    }

    private static String activeText(Double utilizationPercent) {
        return utilizationPercent == null ? "n/a" : String.format("%.0f%%", utilizationPercent);
    }

    static final double[] NETWORK_SCALES = {
        10, 20, 40, 100, 200, 400, 1_000, 2_000, 4_000, 10_000, 20_000, 40_000, 100_000
    };

    static final double[] DISK_SCALES = {
        10, 20, 40, 100, 200, 400, 1_000, 2_000, 4_000, 8_000, 16_000
    };

    /**
     * Scales a chart to the most recent {@code visibleSamples} samples, never below {@code floor} and optionally capped by {@code ceiling}.
     */
    static double adaptiveMaximumOver(double[] samples, int visibleSamples,
            double floor, double ceiling) {
        if (samples == null || samples.length == 0)
            return floor;
        double peak = visiblePeak(samples, visibleSamples);
        double maximum = Math.max(floor, niceCeiling(peak * 1.1));
        return ceiling > 0 ? Math.min(ceiling, maximum) : maximum;
    }

    static double networkScaleOver(double[] rxSamples, double[] txSamples, int visibleSamples) {
        return presetScaleOver(rxSamples, txSamples, visibleSamples, NETWORK_SCALES);
    }

    static double diskScaleOver(double[] readSamples, double[] writeSamples, int visibleSamples) {
        return presetScaleOver(readSamples, writeSamples, visibleSamples, DISK_SCALES);
    }

    static double diskScaleOver(double[] samples, int visibleSamples) {
        return presetScaleOver(samples, null, visibleSamples, DISK_SCALES);
    }

    private static double presetScaleOver(double[] first, double[] second,
            int visibleSamples, double[] tiers) {
        double peak = Math.max(visiblePeak(first, visibleSamples), visiblePeak(second, visibleSamples));
        for (double tier : tiers)
            if (tier >= peak)
                return tier;
        return niceCeiling(peak);
    }

    private static double visiblePeak(double[] samples, int visibleSamples) {
        if (samples == null || samples.length == 0)
            return 0.0;
        int visible = Math.min(samples.length, Math.max(1, visibleSamples));
        double peak = 0.0;
        for (int index = samples.length - visible; index < samples.length; index++) {
            double sample = samples[index];
            if (Double.isFinite(sample))
                peak = Math.max(peak, sample);
        }
        return peak;
    }

    private static String filesystemSummary(RFilesystemSeries filesystem) {
        StringBuilder text = new StringBuilder();
        text.append(filesystem.type())
                .append("   used ").append(gib(filesystem.usedBytes()))
                .append(" / ").append(gib(filesystem.totalBytes())).append(" GiB");
        if (filesystem.utilizationPercent() != null)
            text.append("   active ").append(String.format("%.0f%%", filesystem.utilizationPercent()));
        if (!filesystem.backingDevices().isEmpty())
            text.append("   ").append(String.join(", ", filesystem.backingDevices()));
        return text.toString();
    }

    private static Double mibAt(double[] samples, int index) {
        if (index < 0 || index >= samples.length || Double.isNaN(samples[index]))
            return null;
        return samples[index];
    }

    private static String mibRate(Double mebibytesPerSecond) {
        return DashboardTileDetails.formatScaledRate(mebibytesPerSecond, "MB/s", "GB/s");
    }

    private static Double mib(Double bytesPerSecond) {
        return bytesPerSecond == null ? null : bytesPerSecond / (1024.0 * 1024);
    }

    private static String mbpsRate(Double megabitsPerSecond) {
        return DashboardTileDetails.formatScaledRate(megabitsPerSecond, "Mbps", "Gbps");
    }

    private static Double mbps(Double bytesPerSecond) {
        return bytesPerSecond == null ? null : bytesPerSecond * 8.0 / 1_000_000.0;
    }

    private static void drawDetailSummary(TextGraphics graphics, RDashboardSnapshot snapshot,
            int card, int x, int y, int width, boolean perCore, int selectedCore) {
        String text = switch (card) {
            case 0 -> {
                if (snapshot == null || snapshot.cpu() == null)
                    yield "CPU data unavailable";
                String activeFreq = perCore
                        ? DashboardTileDetails.formatFrequencyHz(
                                coreFrequencyHz(snapshot.cpu().cores(), selectedCore))
                        : null;
                yield (perCore ? "Per-core selector active" : "Total CPU selected")
                        + "  cores " + snapshot.cpu().logicalProcessors()
                        + (perCore ? "  active core " + selectedCore
                                + (activeFreq != null ? " (" + activeFreq + ")" : "") : "")
                        + (snapshot.cpu().loadAverage() != null
                        ? "  load " + DashboardTileDetails.formatLoadAverage(snapshot.cpu().loadAverage())
                        : "");
            }
            case 1 ->
                snapshot == null || snapshot.memory() == null ? "Memory data unavailable"
                : "used " + gib(snapshot.memory().usedBytes()) + " / " + gib(snapshot.memory().totalBytes()) + " GiB"
                + "  avail " + gib(snapshot.memory().availableBytes()) + " GiB"
                + "  swap " + gib(snapshot.memory().swapUsedBytes()) + " / " + gib(snapshot.memory().swapTotalBytes());
            case 2 ->
                snapshot == null || snapshot.network() == null ? "Network data unavailable"
                : networkSummary(snapshot.network());
            case 3 ->
                gpuDetailSummary(snapshot == null ? null : snapshot.gpu());
            case 4 ->
                snapshot == null || snapshot.disk() == null ? "Disk data unavailable"
                : "devices " + snapshot.disk().devices().size() + "  filesystems " + snapshot.disk().filesystems().size();
            default ->
                "Metric data unavailable";
        };
        Theme.put(graphics, x, y, width, text, Theme.inkSecondary());
    }

    private static String gpuDetailSummary(List<RGpuSnapshot> gpus) {
        if (gpus == null)
            return "GPU data unavailable";
        RGpuSnapshot gpu = firstGpu(gpus);
        if (gpu == null)
            return "devices 0";
        return gpu.name()
                + "  VRAM " + DashboardTileDetails.formatVramUsed(gpu)
                + " / " + DashboardTileDetails.formatBytesBinary(gpu.memoryTotalBytes())
                + "  Util " + percent(gpu.memoryUtilizationPercent())
                + "  ENC " + percent(gpu.encoderUtilizationPercent())
                + "  DEC " + percent(gpu.decoderUtilizationPercent())
                + "  TX " + DashboardTileDetails.formatByteRate(gpu.pcieTxBytesPerSecond())
                + "  RX " + DashboardTileDetails.formatByteRate(gpu.pcieRxBytesPerSecond());
    }

    private static Long coreFrequencyHz(List<RCpuSnapshot.Core> cores, int index) {
        if (cores == null || index < 0 || index >= cores.size())
            return null;
        return cores.get(index).frequencyHz();
    }

    private static void drawPerCoreGrid(TextGraphics graphics, int x, int y, int width, int height,
            List<RCpuSnapshot.Core> cores, List<TimeSeriesBuffer> histories,
            TimeSeriesBuffer.Range range, int selectedCore, int[] cursors) {
        if (histories.isEmpty()) {
            Theme.put(graphics, x, y, width, "per-core history unavailable", Theme.inkMuted());
            return;
        }
        int columns = width >= 160 ? 4 : width >= 80 ? 2 : 1;
        columns = Math.min(columns, histories.size());
        int rows = (histories.size() + columns - 1) / columns;
        if (height < rows * 3) {
            for (int index = 0; index < histories.size() && index < height; index++) {
                String title = "C" + index + (index == selectedCore ? "*" : " ");
                int titleW = Math.max(3, title.length());
                Theme.put(graphics, x, y + index, titleW, title, Theme.inkSecondary());
                String freq = DashboardTileDetails.fitFrequencyHz(
                        coreFrequencyHz(cores, index), width - titleW - 4);
                int sparkW = Math.max(1, width - titleW - (freq != null ? freq.length() + 1 : 0));
                Sparkline.draw(graphics, x + titleW, y + index, sparkW,
                        histories.get(index).samples(range), Theme.cpuSeries(), false);
                if (freq != null)
                    Theme.put(graphics, x + width - freq.length(), y + index,
                            freq.length(), freq, Theme.inkSecondary());
            }
            return;
        }
        int cellWidth = Math.max(8, width / columns);
        int cellHeight = Math.max(3, height / rows);
        for (int index = 0; index < histories.size(); index++) {
            int column = index % columns;
            int row = index / columns;
            int cellX = x + column * cellWidth;
            int cellY = y + row * cellHeight;
            int actualWidth = column == columns - 1 ? width - column * cellWidth : cellWidth - 1;
            int actualHeight = row == rows - 1 ? height - row * cellHeight : cellHeight - 1;
            double[] samples = histories.get(index).samples(range);
            int cursor = index < cursors.length ? cursors[index] : -1;
            String title = "Core " + index + (index == selectedCore ? " *" : "");
            if (actualHeight >= 6) {
                LineChart.draw(graphics, cellX, cellY, actualWidth, actualHeight, title, "%",
                        samples, axisMaximum(0, samples, actualWidth), Theme.cpuSeries(),
                        Theme.cpuGradient(), cursor,
                        null, timeLabels(range), Theme.BRAILLE);
                int leftEnd = cellX + title.length();
                if (cursor >= 0 && cursor < samples.length && !Double.isNaN(samples[cursor])) {
                    String readout = "▸ cursor " + formatMetric(samples[cursor], 0);
                    int avail = actualWidth - title.length() - 1;
                    if (avail >= readout.length()) {
                        Theme.put(graphics, leftEnd + 1, cellY, avail, readout, Theme.accent(), true);
                        leftEnd += 1 + readout.length();
                    }
                }
                String freq = DashboardTileDetails.fitFrequencyHz(
                        coreFrequencyHz(cores, index), cellX + actualWidth - leftEnd - 1);
                if (freq != null)
                    Theme.put(graphics, cellX + actualWidth - freq.length(), cellY,
                            freq.length(), freq, Theme.inkSecondary());
            } else {
                Panel.draw(graphics, cellX, cellY, actualWidth, actualHeight, title);
                Sparkline.draw(graphics, cellX + 1, cellY + 1, actualWidth - 2,
                        samples, Theme.cpuSeries(), false);
                int leftEnd = cellX + title.length() + 4;
                if (cursor >= 0 && cursor < samples.length && !Double.isNaN(samples[cursor])) {
                    String readout = "▸ cursor " + formatMetric(samples[cursor], 0);
                    int titleLen = title.length() + 2; // Panel has borders
                    int avail = actualWidth - titleLen - 2;
                    if (avail >= readout.length()) {
                        Theme.put(graphics, cellX + titleLen, cellY, avail, readout, Theme.accent(), true);
                        leftEnd = cellX + titleLen + readout.length();
                    }
                }
                int rightLimit = cellX + actualWidth - 2;
                String freq = DashboardTileDetails.fitFrequencyHz(
                        coreFrequencyHz(cores, index), rightLimit - leftEnd - 3);
                if (freq != null) {
                    String badge = " " + freq + " ";
                    Theme.put(graphics, rightLimit - badge.length(), cellY,
                            badge.length(), badge, Theme.inkSecondary());
                }
            }
        }
    }

    /**
     * Legend on the left and the coverage note on the right of the note row.
     */
    private static void drawCardLegend(TextGraphics graphics, int x, int y, int width,
            int card, String note) {
        switch (card) {
            case 0 -> drawSingleSeriesLegend(graphics, x, y, width, "● total", Theme.cpuSeries(), note);
            case 1 -> drawSingleSeriesLegend(graphics, x, y, width, "● used", Theme.memorySeries(), note);
            case 2 -> drawTwoSeriesLegend(graphics, x, y, width,
                    "▲ up", Theme.netTxSeries(), "▼ down", Theme.netRxSeries(), note);
            case 3 -> drawSingleSeriesLegend(graphics, x, y, width, "● gpu", Theme.gpuSeries(), note);
            default -> drawSingleSeriesLegend(graphics, x, y, width, "● disk I/O", Theme.ioSeries(), note);
        }
    }

    private static void drawSingleSeriesLegend(TextGraphics graphics, int x, int y, int width,
            String label, TextColor color, String note) {
        Theme.put(graphics, x, y, width, label, color, false);
        drawLegendNote(graphics, x, y, width, label.length(), note);
    }

    private static void drawTwoSeriesLegend(TextGraphics graphics, int x, int y, int width,
            String first, TextColor firstColor, String second, TextColor secondColor, String note) {
        int col = x;
        int limit = x + width;
        col = putColored(graphics, col, y, limit, first, firstColor, false);
        col = putColored(graphics, col, y, limit, "   ", Theme.inkMuted(), false);
        col = putColored(graphics, col, y, limit, second, secondColor, false);
        drawLegendNote(graphics, x, y, width, col - x, note);
    }

    private static void drawLegendNote(TextGraphics graphics, int x, int y, int width,
            int legendLen, String note) {
        if (note == null)
            return;
        int noteX = Math.max(x + legendLen + 2, x + width - note.length());
        Theme.put(graphics, noteX, y, Math.max(0, x + width - noteX), note, Theme.inkMuted());
    }

    private static int putColored(TextGraphics g, int col, int y, int limit,
            String text, TextColor color, boolean bold) {
        if (text == null || text.isEmpty() || col >= limit)
            return col;
        String clipped = Theme.clipToWidth(text, limit - col);
        Theme.put(g, col, y, clipped.length(), clipped, color, bold);
        return col + clipped.length();
    }

    /**
     * X-axis labels for the selected range, newest at the right edge.
     */
    private static String[] timeLabels(TimeSeriesBuffer.Range range) {
        return switch (range) {
            case FIFTEEN_MINUTES ->
                new String[]{"-15m", "-10m", "-5m", "now"};
            case ONE_HOUR ->
                new String[]{"-1h", "-40m", "-20m", "now"};
            case SIX_HOURS ->
                new String[]{"-6h", "-4h", "-2h", "now"};
        };
    }

    sealed interface DrillInControlHit permits RangeHit, CpuModeHit, DiskModeHit {
    }

    record RangeHit(TimeSeriesBuffer.Range range) implements DrillInControlHit {
    }

    record CpuModeHit(boolean perCore) implements DrillInControlHit {
    }

    record DiskModeHit(FilesystemIoMode mode) implements DrillInControlHit {
    }

    static int drawRangePills(TextGraphics graphics, int x, int y, int maxWidth, TimeSeriesBuffer.Range active) {
        int limit = x + maxWidth;
        int col = putColored(graphics, x, y, limit,
                active == TimeSeriesBuffer.Range.FIFTEEN_MINUTES ? "[15M]" : " 15M ",
                active == TimeSeriesBuffer.Range.FIFTEEN_MINUTES ? Theme.accent() : Theme.inkMuted(),
                active == TimeSeriesBuffer.Range.FIFTEEN_MINUTES);
        col = putColored(graphics, col + 1, y, limit,
                active == TimeSeriesBuffer.Range.ONE_HOUR ? "[1H]" : " 1H ",
                active == TimeSeriesBuffer.Range.ONE_HOUR ? Theme.accent() : Theme.inkMuted(),
                active == TimeSeriesBuffer.Range.ONE_HOUR);
        putColored(graphics, col + 1, y, limit,
                active == TimeSeriesBuffer.Range.SIX_HOURS ? "[6H]" : " 6H ",
                active == TimeSeriesBuffer.Range.SIX_HOURS ? Theme.accent() : Theme.inkMuted(),
                active == TimeSeriesBuffer.Range.SIX_HOURS);
        return 15;
    }

    static int cpuTabsStartX(int innerX, int innerW, boolean touchMode) {
        int tabsWidth = touchMode ? 24 : 31;
        return Math.max(innerX + 18, innerX + innerW - tabsWidth);
    }

    static void drawCpuModeTabs(TextGraphics graphics, int innerX, int y, int innerW,
            boolean perCore, boolean touchMode) {
        int limit = innerX + innerW;
        int col = cpuTabsStartX(innerX, innerW, touchMode);
        col = putColored(graphics, col, y, limit, "CPU: ", Theme.inkMuted(), false);
        col = putColored(graphics, col, y, limit, perCore ? " Total " : "[Total]",
                perCore ? Theme.inkMuted() : Theme.accent(), !perCore);
        col = putColored(graphics, col + 2, y, limit, perCore ? "[Per-core]" : "Per-core",
                perCore ? Theme.accent() : Theme.inkMuted(), perCore);
        if (!touchMode)
            putColored(graphics, col + 2, y, limit, "(Tab)", Theme.inkMuted(), false);
    }

    static int diskTabsStartX(int innerX, int innerW, boolean touchMode) {
        int tabsWidth = touchMode ? 23 : 29;
        return Math.max(innerX + 18, innerX + innerW - tabsWidth);
    }

    static void drawDiskModeTabs(TextGraphics graphics, int innerX, int y, int innerW,
            FilesystemIoMode mode, boolean touchMode) {
        int limit = innerX + innerW;
        int col = diskTabsStartX(innerX, innerW, touchMode);
        col = putColored(graphics, col, y, limit, "I/O: ", Theme.inkMuted(), false);
        col = putColored(graphics, col, y, limit, mode == FilesystemIoMode.BOTH ? "[Both]" : "Both",
                mode == FilesystemIoMode.BOTH ? Theme.accent() : Theme.inkMuted(), mode == FilesystemIoMode.BOTH);
        col = putColored(graphics, col + 1, y, limit, mode == FilesystemIoMode.READ ? "[Read]" : "Read",
                mode == FilesystemIoMode.READ ? Theme.accent() : Theme.inkMuted(), mode == FilesystemIoMode.READ);
        col = putColored(graphics, col + 1, y, limit, mode == FilesystemIoMode.WRITE ? "[Write]" : "Write",
                mode == FilesystemIoMode.WRITE ? Theme.accent() : Theme.inkMuted(), mode == FilesystemIoMode.WRITE);
        if (!touchMode)
            putColored(graphics, col + 1, y, limit, "(Tab)", Theme.inkMuted(), false);
    }

    static DrillInControlHit hitTestDrillInControl(TerminalSize size, ROverviewCard card, int col, int row) {
        OverlayRect rect = computeOverlayRect(size);
        if (rect == null)
            return null;
        boolean touchMode = Shell.isTouchMode();
        boolean rowMatches = touchMode
                ? row >= rect.y() + 2 && row <= rect.y() + 4
                : row == rect.y() + 3;
        if (!rowMatches)
            return null;
        int innerX = rect.x() + 2;
        int innerW = rect.width() - 4;
        if (col >= innerX && col < innerX + 5)
            return new RangeHit(TimeSeriesBuffer.Range.FIFTEEN_MINUTES);
        if (col >= innerX + 6 && col < innerX + 10)
            return new RangeHit(TimeSeriesBuffer.Range.ONE_HOUR);
        if (col >= innerX + 11 && col < innerX + 15)
            return new RangeHit(TimeSeriesBuffer.Range.SIX_HOURS);
        if (card != null && card.kind() == ROverviewCard.Kind.CPU) {
            int tx = cpuTabsStartX(innerX, innerW, Shell.isTouchMode());
            if (col >= tx + 5 && col < tx + 12)
                return new CpuModeHit(false);
            if (col >= tx + 14 && col < tx + 24)
                return new CpuModeHit(true);
        }
        if (card != null && (card.filesystem() || card.moreFilesystems())) {
            int tx = diskTabsStartX(innerX, innerW, Shell.isTouchMode());
            if (col >= tx + 5 && col < tx + 11)
                return new DiskModeHit(FilesystemIoMode.BOTH);
            if (col >= tx + 11 && col < tx + 17)
                return new DiskModeHit(FilesystemIoMode.READ);
            if (col >= tx + 17 && col < tx + 24)
                return new DiskModeHit(FilesystemIoMode.WRITE);
        }
        return null;
    }

    private static String rangeTabs(TimeSeriesBuffer.Range range) {
        return switch (range) {
            case FIFTEEN_MINUTES ->
                "[15M]  1H  6H";
            case ONE_HOUR ->
                " 15M  [1H]  6H";
            case SIX_HOURS ->
                " 15M   1H  [6H]";
        };
    }

    private static String current(TimeSeriesBuffer history, TimeSeriesBuffer.Range range, int card) {
        if (history == null || Double.isNaN(history.current(range)))
            return "n/a";
        return formatMetric(history.current(range), card);
    }

    private static String formatMetric(double value, int card) {
        if (card == 2)
            return value >= 1000
                    ? String.format(Locale.US, "%.1f Gbps", value / 1000.0)
                    : String.format(Locale.US, "%.1f Mbps", value);
        if (card == 4)
            return value >= 1000
                    ? String.format(Locale.US, "%.1f GB/s", value / 1000.0)
                    : String.format(Locale.US, "%.1f MB/s", value);
        return String.format(Locale.US, "%.1f%%", value);
    }

    private static double axisMaximum(int card, double[] samples, int chartWidth) {
        return switch (card) {
            case 0, 1, 3 ->
                100.0;
            case 2 ->
                presetScaleOver(samples, null,
                        LineChart.sampleCapacity(chartWidth, "Mbps", Theme.BRAILLE), NETWORK_SCALES);
            default ->
                diskScaleOver(samples, LineChart.sampleCapacity(chartWidth, "MB/s", Theme.BRAILLE));
        };
    }

    private static double niceCeiling(double target) {
        double safeTarget = Math.max(1e-9, target);
        double scale = Math.pow(10, Math.floor(Math.log10(safeTarget)));
        for (double step : new double[]{1, 1.5, 2, 2.5, 3, 4, 5, 6, 8, 10})
            if (step * scale >= safeTarget)
                return step * scale;
        return 10 * scale;
    }

    private static String explanation(int card) {
        return switch (card) {
            case 0 ->
                "Share of time processors were busy, averaged over all cores.";
            case 1 ->
                "Memory currently occupied by applications and the operating system.";
            case 2 ->
                "Receive (down) and transmit (up) network throughput.";
            case 3 ->
                "Share of time the graphics processor is busy.";
            case 4 ->
                "Combined read and write throughput from I/O devices.";
            default ->
                "Metric explanation unavailable.";
        };
    }

    private static TimeSeriesBuffer historyForCard(int selectedCard,
            TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory,
            TimeSeriesBuffer networkRxHistory, TimeSeriesBuffer gpuHistory,
            TimeSeriesBuffer diskIoHistory) {
        return switch (selectedCard) {
            case 0 ->
                cpuHistory;
            case 1 ->
                memoryHistory;
            case 2 ->
                networkRxHistory;
            case 3 ->
                gpuHistory;
            case 4 ->
                diskIoHistory;
            default ->
                null;
        };
    }

    private static String aggregate(TimeSeriesBuffer history, int selectedCard,
            TimeSeriesBuffer.Range range, boolean peak) {
        if (history == null)
            return "n/a";
        double value = peak ? history.peak(range) : history.average(range);
        if (Double.isNaN(value))
            return "n/a";
        return formatMetric(value, selectedCard);
    }

    private static void drawHeader(TextGraphics graphics, int width, RDashboardSnapshot snapshot) {
        String hostname = snapshot == null || snapshot.host() == null
                ? "host" : snapshot.host().hostname();
        String status = snapshot == null ? "○" : "●";
        String clock = snapshot == null ? "--:--:--" : CLOCK.format(snapshot.sampledAt());
        String uptime = snapshot == null || snapshot.host() == null
                ? "up --" : uptime(snapshot.host().uptimeSeconds());
        String right = width >= 100
                ? status + "  " + uptime + "  LIVE • " + clock
                : status + "  " + uptime + "  LIVE " + clock;
        int rightX = Math.max(1, width - right.length() - 1);
        Theme.put(graphics, 1, 0, Math.max(0, rightX - 2),
                "THYME", Theme.accent(), true);
        Theme.put(graphics, 8, 0, Math.max(0, rightX - 10), hostname, Theme.ink());
        TextColor dot = snapshot == null ? Theme.warm() : healthColor(snapshot);
        Theme.put(graphics, rightX, 0, 1, status, dot);
        Theme.put(graphics, rightX + 1, 0, Math.max(0, width - rightX - 2), right.substring(1),
                Theme.inkMuted());
        if (width >= 110) {
            String label = "· " + Theme.preset().label();
            int lx = rightX - label.length() - 2;
            if (lx > 10 + hostname.length())
                Theme.put(graphics, lx, 0, label.length(), label, Theme.inkMuted());
        }
        graphics.setForegroundColor(Theme.hairline());
        graphics.drawLine(0, 1, width - 1, 1, Theme.H);
    }

    /**
     * Short uptime label: {@code up 12d 4h}, {@code up 4h 20m} or {@code up 12m}.
     */
    private static String uptime(long seconds) {
        long days = seconds / 86400;
        long hours = seconds % 86400 / 3600;
        long minutes = seconds % 3600 / 60;
        if (days > 0)
            return "up " + days + "d" + (hours > 0 ? " " + hours + "h" : "");
        if (hours > 0)
            return "up " + hours + "h" + (minutes > 0 ? " " + minutes + "m" : "");
        return "up " + Math.max(1, minutes) + "m";
    }

    private static void drawFooter(TextGraphics graphics, int width, int y, boolean filteringEvents, String eventFilter) {
        graphics.setForegroundColor(Theme.hairline());
        graphics.drawLine(0, y, width - 1, y, Theme.H);
        if (!Shell.isTouchMode())
            Dock.draw(graphics, 1, y, width - 2, DOCK_LABELS, 0);

        String hints;
        if (filteringEvents)
            hints = "Filter events: " + (eventFilter == null ? "" : eventFilter) + "_   (Enter apply · Esc cancel)";
        else if (eventFilter != null && !eventFilter.isEmpty())
            hints = "Events: " + eventFilter + " (/ edit · Esc clear)   ←↑↓→ select  Click/Enter detail";
        else if (Shell.isTouchMode())
            return;
        else
            hints = footerHint(Math.max(0, width - 26),
                    "←↑↓→ select  Click/Enter detail  e events  t theme  / filter  ? help  q quit",
                    "←↑↓→ select  Enter detail  e events  ? help  q quit");
        int hintsX = Math.max(1, width - hints.length() - 1);
        if (hintsX > 25) {
            TextColor hintColor = filteringEvents ? Theme.accent() : Theme.inkMuted();
            Theme.put(graphics, hintsX, y, hints.length(), hints, hintColor);
        }
    }

    private record TileSpec(
            String label,
            String valueText,
            TextColor valueColor,
            String unit,
            TextColor seriesColor,
            double[] samples,
            double maxValue,
            String tileError,
            String emptyMessage,
            String secondaryValueText,
            TextColor secondaryValueColor,
            double[] secondarySamples,
            TextColor secondarySeriesColor) {

        TileSpec(String label, String valueText, TextColor valueColor, String unit,
                TextColor seriesColor, double[] samples, double maxValue,
                String tileError, String emptyMessage) {
            this(label, valueText, valueColor, unit, seriesColor, samples, maxValue,
                    tileError, emptyMessage, null, null, null, null);
        }
    }

    private static void drawCollageTile(TextGraphics graphics, TileRect tile, ROverviewCard card,
            RDashboardSnapshot snapshot, TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory,
            TimeSeriesBuffer swapHistory,
            TimeSeriesBuffer networkRxHistory, TimeSeriesBuffer networkTxHistory,
            RGpuSeries gpuSeries,
            TimeSeriesBuffer diskIoHistory,
            List<RFilesystemSeries> filesystems,
            String error, boolean selected) {
        String[] labels = timeLabels(TimeSeriesBuffer.Range.FIFTEEN_MINUTES);
        if (card.kind() == ROverviewCard.Kind.CPU) {
            DashboardTileDetails.drawCpuTile(graphics, tile, snapshot, cpuHistory,
                    error, selected, labels);
            return;
        }
        if (card.kind() == ROverviewCard.Kind.RAM) {
            DashboardTileDetails.drawRamTile(graphics, tile, snapshot, memoryHistory, swapHistory,
                    error, selected, labels);
            return;
        }
        if (card.kind() == ROverviewCard.Kind.GPU) {
            DashboardTileDetails.drawGpuTile(graphics, tile, snapshot, gpuSeries,
                    error, selected, labels);
            return;
        }
        if (card.kind() == ROverviewCard.Kind.FILESYSTEM) {
            DashboardTileDetails.drawFilesystemTile(graphics, tile, card, snapshot,
                    findFilesystem(filesystems, card.mountPoint()), error, selected, labels);
            return;
        }
        if (card.moreFilesystems()) {
            drawMoreFilesystemsTile(graphics, tile, card, snapshot, selected);
            return;
        }
        int x = tile.x();
        int y = tile.y();
        int width = tile.width();
        int height = tile.height();
        graphics.setBackgroundColor(Theme.page());
        Panel.draw(graphics, x, y, width, height, null, selected ? Theme.accent() : Theme.hairline());
        int ix = Panel.interiorX(x);
        int iy = Panel.interiorY(y);
        int iw = Panel.interiorW(width);
        int ih = Panel.interiorH(height);
        TileSpec spec = buildTileSpec(card, snapshot, cpuHistory, memoryHistory,
                networkRxHistory, networkTxHistory, gpuSeries.utilization(), diskIoHistory,
                error, iw, ih);
        drawTileTitle(graphics, x, y, width, spec.label(), spec.valueText(), spec.valueColor(),
                spec.secondaryValueText(), spec.secondaryValueColor(), selected);
        if (iw < 2 || ih < 1)
            return;
        if (spec.tileError() != null) {
            Theme.put(graphics, ix, iy, iw, spec.tileError(), Theme.critical());
            return;
        }
        if (!hasFiniteSample(spec.samples()) && !hasFiniteSample(spec.secondarySamples())) {
            Theme.put(graphics, ix, iy + ih / 2, iw, spec.emptyMessage(), Theme.inkMuted());
            return;
        }
        if (spec.secondarySamples() != null) {
            LineChart.drawCompactMirrored(graphics, ix, iy, iw, ih, spec.unit(),
                    new LineChart.Series("up", spec.secondarySamples(), spec.secondarySeriesColor(), false),
                    new LineChart.Series("down", spec.samples(), spec.seriesColor(), false,
                            gradientForColor(spec.seriesColor())),
                    spec.maxValue(),
                    timeLabels(TimeSeriesBuffer.Range.FIFTEEN_MINUTES), Theme.BRAILLE);
            return;
        }
        LineChart.drawCompact(graphics, ix, iy, iw, ih, spec.unit(), spec.samples(),
                spec.maxValue(), spec.seriesColor(), gradientForColor(spec.seriesColor()),
                timeLabels(TimeSeriesBuffer.Range.FIFTEEN_MINUTES), Theme.BRAILLE);
    }

    private static Theme.Gradient gradientFor(int selectedCard) {
        return switch (selectedCard) {
            case 0 ->
                Theme.cpuGradient();
            case 1 ->
                null;
            case 2 ->
                Theme.netRxGradient();
            case 3 ->
                Theme.gpuGradient();
            case 4 ->
                Theme.ioGradient();
            default ->
                null;
        };
    }

    private static Theme.Gradient gradientForColor(TextColor color) {
        if (color.equals(Theme.netRxSeries()))
            return Theme.netRxGradient();
        if (color.equals(Theme.ioSeries()))
            return Theme.ioGradient();
        return null;
    }

    private static TileSpec buildTileSpec(ROverviewCard card, RDashboardSnapshot snapshot,
            TimeSeriesBuffer cpuHistory, TimeSeriesBuffer memoryHistory,
            TimeSeriesBuffer networkRxHistory, TimeSeriesBuffer networkTxHistory,
            TimeSeriesBuffer gpuHistory,
            TimeSeriesBuffer diskIoHistory,
            String error, int interiorWidth, int interiorHeight) {
        TimeSeriesBuffer.Range range = TimeSeriesBuffer.Range.FIFTEEN_MINUTES;
        int capacity = LineChart.compactSampleCapacity(interiorWidth, interiorHeight, Theme.BRAILLE);
        String waiting = interiorWidth >= 20 ? "waiting for samples" : "waiting";
        return switch (card.kind()) {
            case CPU -> {
                RCpuSnapshot cpu = snapshot == null ? null : snapshot.cpu();
                Double usage = cpu == null ? null : cpu.totalUsagePercent();
                double[] samples = cpuHistory.samples(range);
                Double celsius = cpu == null ? null : cpu.temperatureCelsius();
                yield new TileSpec("CPU", percent(usage), Theme.utilizationColor(usage),
                "%", Theme.cpuSeries(), samples,
                100.0,
                tileError(snapshot, error, "CPU", cpu == null, true), waiting,
                temperature(celsius), Theme.temperatureColor(celsius), null, null);
            }
            case RAM -> {
                var memory = snapshot == null ? null : snapshot.memory();
                Double used = memory == null ? null : ratio(memory.usedBytes(), memory.totalBytes());
                double[] samples = memoryHistory.samples(range);
                yield new TileSpec("RAM", percent(used), Theme.utilizationColor(used),
                "%", Theme.memorySeries(), samples,
                100.0,
                tileError(snapshot, error, "RAM", memory == null, false), waiting);
            }
            case NETWORK -> {
                RNetworkSnapshot net = snapshot == null ? null : snapshot.network();
                Double rx = net == null ? null : mbps(net.rxBytesPerSecond());
                Double tx = net == null ? null : mbps(net.txBytesPerSecond());
                double[] rxSamples = networkRxHistory.samples(range);
                double[] txSamples = networkTxHistory.samples(range);
                int netCapacity = LineChart.compactSampleCapacity(interiorWidth, interiorHeight, "Mbps", Theme.BRAILLE);
                double max = networkScaleOver(rxSamples, txSamples, netCapacity);
                boolean none = rx == null && tx == null;
                yield new TileSpec("Network",
                none ? "n/a" : "↓" + mbpsRate(rx),
                none ? Theme.inkMuted() : Theme.netRxSeries(),
                "Mbps", Theme.netRxSeries(), rxSamples, max,
                tileError(snapshot, error, "Network", net == null, false), waiting,
                none ? null : "↑" + mbpsRate(tx), Theme.netTxSeries(),
                txSamples, Theme.netTxSeries());
            }
            case GPU -> {
                List<RGpuSnapshot> gpus = snapshot == null ? null : snapshot.gpu();
                RGpuSnapshot gpu = firstGpu(gpus);
                Double util = gpu == null ? null : gpu.utilizationPercent();
                double[] samples = gpuHistory.samples(range);
                String empty = gpus != null && gpus.isEmpty()
                        ? (interiorWidth >= 16 ? "no GPU detected" : "no GPU")
                        : waiting;
                yield new TileSpec("GPU", percent(util), Theme.utilizationColor(util),
                "%", Theme.gpuSeries(), samples,
                100.0,
                tileError(snapshot, error, "GPU", gpus == null || gpus.isEmpty(), false),
                empty);
            }
            case FILESYSTEM ->
                new TileSpec("Disk " + card.mountPoint(), "", Theme.inkMuted(), "MB/s", Theme.ioSeries(),
                new double[0], 0.1, null, "");
            case MORE_FILESYSTEMS ->
                new TileSpec(card.label(), "", Theme.inkMuted(), "MB/s", Theme.ioSeries(),
                new double[0], 0.1, null, "");
            case DISK_TOTAL -> {
                Double total = totalFilesystemIo(snapshot == null ? null : snapshot.disk());
                double[] samples = diskIoHistory.samples(range);
                String empty = snapshot != null && snapshot.disk() != null ? "no I/O data" : waiting;
                yield new TileSpec("Disk I/O",
                total == null ? "n/a" : rate(total),
                total == null ? Theme.inkMuted() : Theme.ink(),
                "MB/s", Theme.ioSeries(), samples,
                diskScaleOver(samples, capacity),
                tileError(snapshot, error, "Disks",
                snapshot == null || snapshot.disk() == null, false),
                empty);
            }
        };
    }

    private static String tileError(RDashboardSnapshot snapshot, String legacyError,
            String providerKey, boolean missingData, boolean acceptLegacyError) {
        if (snapshot != null && !snapshot.errors().isEmpty()) {
            String err = snapshot.errors().get(providerKey);
            return err != null && missingData ? err : null;
        }
        return acceptLegacyError ? legacyError : null;
    }

    private static void drawTileTitle(TextGraphics graphics, int x, int y, int width,
            String label, String valueText, TextColor valueColor, boolean selected) {
        int budget = width - 4;
        if (budget <= 0)
            return;
        String prefix = selected ? " ▸ " : " ";
        String sep = " · ";
        String arrow = " ›";
        String trailing = " ";
        int fixed = prefix.length() + sep.length() + valueText.length() + arrow.length() + trailing.length();
        if (fixed + 3 > budget) {
            String compact = Theme.clipToWidth(prefix + label + sep + valueText + arrow + trailing, budget);
            Theme.put(graphics, x + 2, y, budget, compact,
                    selected ? Theme.accent() : Theme.inkSecondary(), true);
            return;
        }
        String fittedLabel = fixed + label.length() <= budget
                ? label
                : Theme.clipToWidth(label, budget - fixed);
        int col = x + 2;
        Theme.put(graphics, col, y, prefix.length(), prefix,
                selected ? Theme.accent() : Theme.inkSecondary(), true);
        col += prefix.length();
        Theme.put(graphics, col, y, fittedLabel.length(), fittedLabel,
                selected ? Theme.accent() : Theme.inkSecondary(), true);
        col += fittedLabel.length();
        Theme.put(graphics, col, y, sep.length(), sep, Theme.inkMuted());
        col += sep.length();
        Theme.put(graphics, col, y, valueText.length(), valueText, valueColor, true);
        col += valueText.length();
        Theme.put(graphics, col, y, arrow.length(), arrow,
                selected ? Theme.accent() : Theme.inkMuted(), selected);
        col += arrow.length();
        Theme.put(graphics, col, y, trailing.length(), trailing, Theme.inkMuted());
    }

    private static void drawTileTitle(TextGraphics graphics, int x, int y, int width,
            String label, String valueText, TextColor valueColor,
            String secondaryText, TextColor secondaryColor, boolean selected) {
        if (secondaryText == null) {
            drawTileTitle(graphics, x, y, width, label, valueText, valueColor, selected);
            return;
        }
        int budget = width - 4;
        if (budget <= 0)
            return;
        String prefix = selected ? " ▸ " : " ";
        String arrow = " ›";
        String trailing = " ";
        TextColor labelColor = selected ? Theme.accent() : Theme.inkSecondary();
        int baseLength = prefix.length() + label.length() + valueText.length()
                + secondaryText.length() + arrow.length() + trailing.length();
        String chosenLabel = label;
        String sep = " · ";
        boolean showSecondary = true;
        if (baseLength + 6 <= budget) {
            sep = " · ";
        } else if (baseLength + 2 <= budget) {
            sep = " ";
        } else if ("Network".equals(label)
                && prefix.length() + "Net".length() + 1 + valueText.length() + 1
                + secondaryText.length() + arrow.length() + trailing.length() <= budget) {
            chosenLabel = "Net";
            sep = " ";
        } else if (prefix.length() + label.length() + 1 + valueText.length() + arrow.length() + trailing.length() <= budget) {
            sep = " ";
            showSecondary = false;
        } else {
            String clippedLabel = Theme.clipToWidth(label,
                    Math.max(0, budget - prefix.length() - arrow.length() - trailing.length()));
            int col = x + 2;
            Theme.put(graphics, col, y, prefix.length(), prefix, labelColor, true);
            col += prefix.length();
            Theme.put(graphics, col, y, clippedLabel.length(), clippedLabel, labelColor, true);
            col += clippedLabel.length();
            Theme.put(graphics, col, y, arrow.length(), arrow,
                    selected ? Theme.accent() : Theme.inkMuted(), selected);
            return;
        }
        int col = x + 2;
        Theme.put(graphics, col, y, prefix.length(), prefix, labelColor, true);
        col += prefix.length();
        Theme.put(graphics, col, y, chosenLabel.length(), chosenLabel, labelColor, true);
        col += chosenLabel.length();
        Theme.put(graphics, col, y, sep.length(), sep, Theme.inkMuted());
        col += sep.length();
        Theme.put(graphics, col, y, valueText.length(), valueText, valueColor, true);
        col += valueText.length();
        if (showSecondary) {
            Theme.put(graphics, col, y, sep.length(), sep, Theme.inkMuted());
            col += sep.length();
            Theme.put(graphics, col, y, secondaryText.length(), secondaryText, secondaryColor, true);
            col += secondaryText.length();
        }
        Theme.put(graphics, col, y, arrow.length(), arrow,
                selected ? Theme.accent() : Theme.inkMuted(), selected);
    }

    private static void drawMoreFilesystemsTile(TextGraphics graphics, TileRect tile,
            ROverviewCard card, RDashboardSnapshot snapshot, boolean selected) {
        int x = tile.x();
        int y = tile.y();
        int width = tile.width();
        int height = tile.height();
        graphics.setBackgroundColor(Theme.page());
        Panel.draw(graphics, x, y, width, height, null, selected ? Theme.accent() : Theme.hairline());
        int budget = width - 4;
        if (budget > 0) {
            String title = (selected ? " ▸ " : " ") + card.label() + " › ";
            if (title.length() > budget)
                title = (selected ? "▸" : "") + "+" + card.overflowCount() + "›";
            Theme.put(graphics, x + 2, y, budget, Theme.clipToWidth(title, budget),
                    selected ? Theme.accent() : Theme.inkSecondary(), true);
        }
        int ix = Panel.interiorX(x);
        int iy = Panel.interiorY(y);
        int iw = Panel.interiorW(width);
        int ih = Panel.interiorH(height);
        if (iw < 2 || ih < 1)
            return;
        List<RDiskSnapshot.Filesystem> overflow = ROverviewCard.overflowFilesystems(snapshot);
        for (int index = 0; index < overflow.size() && index < ih; index++)
            Theme.put(graphics, ix, iy + index, iw, overflow.get(index).mountPoint(),
                    Theme.inkSecondary());
    }

    private static boolean hasFiniteSample(double[] samples) {
        if (samples == null)
            return false;
        for (double sample : samples) {
            if (Double.isFinite(sample))
                return true;
        }
        return false;
    }

    private static RFilesystemSeries findFilesystem(List<RFilesystemSeries> filesystems, String mountPoint) {
        for (RFilesystemSeries filesystem : filesystems) {
            if (filesystem.mountPoint().equals(mountPoint))
                return filesystem;
        }
        return null;
    }

    private static void drawEvents(TextGraphics graphics, int x, int y, int width, int height,
            EventLogBuffer eventLog, String eventFilter, boolean focused) {
        List<EventLogBuffer.Event> items = EventsOverlayRenderer.filteredNewestFirst(eventLog, eventFilter);
        boolean filtered = eventFilter != null && !eventFilter.isBlank();
        String prefix = focused ? "▸ " : "";
        String title = prefix + "Failed events";
        Panel.draw(graphics, x, y, width, height, title, focused ? Theme.accent() : Theme.hairline());
        if (width >= EVENTS_HIDE_LABEL.length() + 6) {
            String hidePill = " " + EVENTS_HIDE_LABEL + " ";
            Theme.put(graphics, x + width - 6, y, hidePill.length(), hidePill,
                    focused ? Theme.accent() : Theme.inkMuted());
        }
        int ix = Panel.interiorX(x);
        int iy = Panel.interiorY(y);
        int iw = Panel.interiorW(width);
        int ih = Panel.interiorH(height);
        if (iw < 3 || ih < 1)
            return;
        if (items.isEmpty()) {
            Theme.put(graphics, ix, iy, iw, filtered ? "No match" : "No events", Theme.inkMuted());
            return;
        }
        for (int index = 0; index < items.size() && index < ih; index++) {
            EventLogBuffer.Event event = items.get(index);
            Theme.put(graphics, ix, iy + index, 1, StatusPill.DOT, severityColor(event.severity()));
            String shortName = compactEventName(event.message());
            boolean critical = event.severity() == EventLogBuffer.Severity.CRITICAL;
            Theme.put(graphics, ix + 2, iy + index, Math.max(0, iw - 2), shortName,
                    critical ? Theme.ink() : Theme.inkSecondary(), critical);
        }
    }

    static String compactEventName(String message) {
        if (message == null || message.isBlank())
            return "event";
        String text = message.trim();
        if (text.startsWith("Service ")) {
            String rest = text.substring("Service ".length()).trim();
            int space = rest.indexOf(' ');
            String unit = space > 0 ? rest.substring(0, space) : rest;
            if (unit.endsWith(".service"))
                unit = unit.substring(0, unit.length() - ".service".length());
            return unit;
        }
        if (text.startsWith("Filesystem ")) {
            String rest = text.substring("Filesystem ".length()).trim();
            int space = rest.indexOf(' ');
            String mount = space > 0 ? rest.substring(0, space) : rest;
            return mount + " disk";
        }
        if (text.startsWith("GPU temperature"))
            return "GPU temp";
        return text;
    }

    private static String chartUnit(int selectedCard) {
        return switch (selectedCard) {
            case 2 ->
                "Mbps";
            case 4 ->
                "MB/s";
            default ->
                "%";
        };
    }

    private static TextColor seriesColor(int selectedCard) {
        return switch (selectedCard) {
            case 0 ->
                Theme.cpuSeries();
            case 1 ->
                Theme.memorySeries();
            case 2 ->
                Theme.netRxSeries();
            case 3 ->
                Theme.gpuSeries();
            case 4 ->
                Theme.ioSeries();
            default ->
                Theme.primary();
        };
    }

    private static TextColor healthColor(RDashboardSnapshot snapshot) {
        if (!snapshot.errors().isEmpty())
            return Theme.critical();
        RCpuSnapshot cpu = snapshot.cpu();
        Double usage = cpu == null ? null : cpu.totalUsagePercent();
        return usage != null && usage >= Theme.CPU_RAM_GPU_WARN ? Theme.utilizationColor(usage) : Theme.good();
    }

    private static RGpuSnapshot firstGpu(List<RGpuSnapshot> gpus) {
        return gpus == null || gpus.isEmpty() ? null : gpus.getFirst();
    }

    private static Double totalFilesystemIo(RDiskSnapshot disk) {
        if (disk == null || disk.filesystems().isEmpty())
            return null;
        double total = 0;
        boolean available = false;
        for (RDiskSnapshot.Filesystem filesystem : disk.filesystems()) {
            boolean hasRead = filesystem.readBytesPerSecond() != null;
            boolean hasWrite = filesystem.writeBytesPerSecond() != null;
            if (hasRead || hasWrite) {
                total += (hasRead ? filesystem.readBytesPerSecond() : 0)
                        + (hasWrite ? filesystem.writeBytesPerSecond() : 0);
                available = true;
            }
        }
        return available ? total : null;
    }

    private static String percent(Double value) {
        return value == null ? "n/a" : String.format(Locale.US, "%3.0f%%", value);
    }

    private static String temperature(Double value) {
        return value == null ? "n/a" : String.format(Locale.US, "%2.0f°C", value);
    }

    private static String gib(long bytes) {
        return String.format("%.1f", bytes / (1024.0 * 1024 * 1024));
    }

    private static String rate(Double value) {
        return mibRate(mib(value));
    }

    private static double ratio(long used, long total) {
        return total == 0 ? 0 : used * 100.0 / total;
    }

    private static TextColor severityColor(EventLogBuffer.Severity severity) {
        return switch (severity) {
            case GOOD ->
                Theme.good();
            case WARM ->
                Theme.warm();
            case CRITICAL ->
                Theme.critical();
        };
    }
}
