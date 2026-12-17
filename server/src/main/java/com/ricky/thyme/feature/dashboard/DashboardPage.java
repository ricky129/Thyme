package com.ricky.thyme.feature.dashboard;

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.graphics.TextGraphics;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import com.googlecode.lanterna.input.MouseAction;
import com.ricky.thyme.feature.cpu.OshiCpuProvider;
import com.ricky.thyme.feature.cpu.RCpuSnapshot;
import com.ricky.thyme.feature.disk.IDiskProvider;
import com.ricky.thyme.feature.disk.RDiskSnapshot;
import com.ricky.thyme.feature.gpu.OshiGpuProvider;
import com.ricky.thyme.feature.gpu.RGpuSnapshot;
import com.ricky.thyme.feature.host.IHostProvider;
import com.ricky.thyme.feature.host.RHostSnapshot;
import com.ricky.thyme.feature.memory.OshiMemoryProvider;
import com.ricky.thyme.feature.memory.RMemorySnapshot;
import com.ricky.thyme.feature.network.INetworkProvider;
import com.ricky.thyme.feature.network.RNetworkSnapshot;
import com.ricky.thyme.feature.services.RServiceSnapshot;
import com.ricky.thyme.feature.services.ServiceProvider;
import com.ricky.thyme.feature.telemetry.EventLogBuffer;
import com.ricky.thyme.feature.telemetry.IViewerPresence;
import com.ricky.thyme.feature.telemetry.TimeSeriesBuffer;
import com.ricky.thyme.ui.Page;
import com.ricky.thyme.ui.Shell;
import java.time.Duration;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

public final class DashboardPage extends Page {

    private static final TextColor BACKGROUND = rgb(10, 14, 20);
    private static final TextColor PANEL = rgb(17, 24, 34);
    private static final TextColor BORDER = rgb(44, 57, 72);
    private static final TextColor TEXT = rgb(215, 225, 237);
    private static final TextColor MUTED = rgb(119, 137, 158);
    private static final TextColor TEAL = rgb(74, 222, 199);
    private static final TextColor BLUE = rgb(105, 173, 255);
    private static final TextColor PURPLE = rgb(190, 145, 255);
    private static final TextColor ORANGE = rgb(255, 180, 91);
    private static final TextColor GREEN = rgb(112, 220, 148);
    private static final TextColor RED = rgb(255, 111, 125);
    private static final char[] SPARKLINE = {'▁', '▂', '▃', '▄', '▅', '▆', '▇', '█'};
    private static final String BAR_FULL = "█";
    private static final String BAR_EMPTY = "░";
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    private final TelemetryService telemetry;
    private final boolean shared;
    private final AtomicInteger selectedService = new AtomicInteger();
    private final AtomicInteger selectedCard = new AtomicInteger();
    private final AtomicInteger selectedFilesystem = new AtomicInteger();
    private final AtomicInteger lastCollageColumn = new AtomicInteger();
    private final AtomicReference<TerminalSize> lastRenderSize = new AtomicReference<>();
    private final AtomicBoolean details = new AtomicBoolean();
    private final AtomicBoolean eventsFocused = new AtomicBoolean();
    private final AtomicBoolean eventsOpen = new AtomicBoolean();
    private final AtomicBoolean eventsSidebarHidden = new AtomicBoolean();
    private final AtomicInteger selectedEventIndex = new AtomicInteger();
    private final AtomicReference<TimeSeriesBuffer.Range> detailRange
            = new AtomicReference<>(TimeSeriesBuffer.Range.FIFTEEN_MINUTES);
    private final AtomicInteger detailCursor = new AtomicInteger(-1);
    private final AtomicReference<DashboardOverviewRenderer.FilesystemIoMode> filesystemIoMode =
            new AtomicReference<>(DashboardOverviewRenderer.FilesystemIoMode.BOTH);
    private final AtomicBoolean perCore = new AtomicBoolean();
    private final AtomicInteger selectedCore = new AtomicInteger();
    private final AtomicReference<List<AtomicInteger>> coreCursors
            = new AtomicReference<>(List.of());
    private final AtomicBoolean explainer = new AtomicBoolean(false);
    private Executor background;

    private boolean filteringEvents;
    private String eventFilterQuery = "";

    public static DashboardPage testCreate(
            OshiCpuProvider cpuProvider,
            OshiMemoryProvider memoryProvider,
            Supplier<List<RGpuSnapshot>> gpuProvider,
            IDiskProvider diskProvider,
            ServiceProvider serviceProvider,
            IHostProvider hostProvider) {
        TelemetryService service = new TelemetryService(
                cpuProvider == null ? null : cpuProvider::read,
                memoryProvider == null ? null : memoryProvider::read,
                null,
                gpuProvider,
                diskProvider,
                serviceProvider,
                hostProvider,
                null,
                IViewerPresence.ALWAYS_ACTIVE,
                TelemetryService.DEFAULT_IDLE_SERVICES_SECONDS);
        return new DashboardPage(service, false);
    }

    public DashboardPage(
            OshiCpuProvider cpuProvider,
            OshiMemoryProvider memoryProvider,
            OshiGpuProvider gpuProvider,
            IDiskProvider diskProvider,
            ServiceProvider serviceProvider,
            IHostProvider hostProvider,
            INetworkProvider networkProvider) {
        this(new TelemetryService(
                cpuProvider,
                memoryProvider,
                gpuProvider,
                diskProvider,
                serviceProvider,
                hostProvider,
                networkProvider,
                IViewerPresence.ALWAYS_ACTIVE),
                false);
    }

    public DashboardPage(TelemetryService telemetry, boolean shared) {
        this.telemetry = Objects.requireNonNull(telemetry, "telemetry");
        this.shared = shared;
    }

    private static TextColor rgb(int red, int green, int blue) {
        return new TextColor.RGB(red, green, blue);
    }

    @Override
    public String title() {
        return "System overview";
    }

    @Override
    public void onShow(Executor background) {
        this.background = background;
        telemetry.start();
        refresh();
    }

    @Override
    public void onHide() {
        if (!shared) {
            telemetry.stop();
        }
        background = null;
    }

    @Override
    public List<String> helpLines() {
        if (eventsOpen.get()) {
            return List.of(
                    "  ↑/↓ or j/k    Select & expand event message",
                    "  PgUp / PgDn   Jump through event history",
                    "  /             Filter events by message or severity",
                    "  Esc / Enter   Clear filter or close events overlay"
            );
        }
        if (details.get()) {
            ROverviewCard card = currentCard();
            if (card.kind() == ROverviewCard.Kind.CPU) {
                return List.of(
                        "  ←/→           Switch between KPI drill-ins",
                        "  h/l           Move inspection cursor left / right",
                        "  [ / ] or t    Change time range (15M / 1H / 6H)",
                        "  Tab           Toggle Total CPU / Per-core view",
                        "  ↑/↓ or j/k    Select core (when in per-core mode)",
                        "  e             Toggle metric explanation box",
                        "  Esc / Enter   Close detail overlay"
                );
            }
            if (card.filesystem() || card.moreFilesystems()) {
                return List.of(
                        "  ←/→           Switch between KPI drill-ins",
                        "  h/l           Move inspection cursor left / right",
                        "  [ / ] or t    Change time range (15M / 1H / 6H)",
                        "  Tab           Toggle Read / Write I/O series",
                        "  ↑/↓ or j/k    Switch filesystem (in the +N more drill-in)",
                        "  e             Toggle metric explanation box",
                        "  Esc / Enter   Close detail overlay"
                );
            }
            return List.of(
                    "  ←/→           Switch between KPI drill-ins",
                    "  h/l           Move inspection cursor left / right",
                    "  [ / ] or t    Change time range (15M / 1H / 6H)",
                    "  e             Toggle metric explanation box",
                    "  Esc / Enter   Close detail overlay"
            );
        }
        if (filteringEvents) {
            return List.of(
                    "  Type query    Filter events by message or severity",
                    "  Enter         Apply current event filter",
                    "  Esc           Cancel filter and show all events",
                    "  Backspace     Delete character"
            );
        }
        return List.of(
                "  ←↑↓→ / hjkl   Select collage panel or Events sidebar",
                "  Enter / Click Open detail overlay for panel or Events",
                "  e             Open Events overlay (any terminal size)",
                "  x             Hide / show Failed events sidebar",
                "  /             Filter events in event log",
                "  r             Refresh metrics now",
                "  1..2 / Tab    Switch to another page"
        );
    }

    @Override
    public void handleKey(KeyStroke key) {
        if (filteringEvents) {
            if (key instanceof MouseAction)
                return;
            handleEventFilterKey(key);
            return;
        }
        if (key instanceof MouseAction mouse) {
            handleMouse(mouse);
            return;
        }
        if (eventsOpen.get()) {
            handleEventsOverlayKey(key);
            return;
        }

        ROverviewCard card = currentCard();
        if (key.getKeyType() == KeyType.Escape) {
            if (details.get())
                details.set(false);
            else if (!eventFilterQuery.isEmpty())
                eventFilterQuery = "";
        } else if (key.getKeyType() == KeyType.Enter) {
            if (details.get())
                details.set(false);
            else if (eventsFocused.get()) {
                eventsOpen.set(true);
                selectedEventIndex.set(0);
            } else {
                details.set(true);
                resetDetailState();
            }
        } else if (details.get() && card.kind() == ROverviewCard.Kind.CPU
                && key.getKeyType() == KeyType.Tab) {
            perCore.set(!perCore.get());
            selectedCore.set(Math.max(0, Math.min(selectedCore.get(), telemetry.coreHistories().size() - 1)));
        } else if (details.get() && card.kind() == ROverviewCard.Kind.CPU && perCore.get()
                && isNextCoreKey(key))
            selectedCore.updateAndGet(value -> Math.min(value + 1, Math.max(0, telemetry.coreHistories().size() - 1)));
        else if (details.get() && card.kind() == ROverviewCard.Kind.CPU && perCore.get()
                && isPreviousCoreKey(key))
            selectedCore.updateAndGet(value -> Math.max(0, value - 1));
        else if (details.get() && (card.filesystem() || card.moreFilesystems())
                && key.getKeyType() == KeyType.Tab) {
            filesystemIoMode.updateAndGet(DashboardOverviewRenderer.FilesystemIoMode::next);
            resetCursor();
        } else if (details.get() && card.moreFilesystems() && isNextCoreKey(key)) {
            int max = Math.max(0, filesystemCount() - 1);
            selectedFilesystem.updateAndGet(value -> Math.min(value + 1, max));
            resetCursor();
        } else if (details.get() && card.moreFilesystems() && isPreviousCoreKey(key)) {
            selectedFilesystem.updateAndGet(value -> Math.max(0, value - 1));
            resetCursor();
        } else if (details.get() && key.getKeyType() == KeyType.ArrowRight)
            moveDrillIn(1);
        else if (details.get() && key.getKeyType() == KeyType.ArrowLeft)
            moveDrillIn(-1);
        else if (details.get() && isNextRangeKey(key)) {
            detailRange.updateAndGet(TimeSeriesBuffer.Range::next);
            resetCursor();
        } else if (details.get() && isPreviousRangeKey(key)) {
            detailRange.updateAndGet(TimeSeriesBuffer.Range::previous);
            resetCursor();
        } else if (details.get() && isNextCursorKey(key))
            moveCursor(1);
        else if (details.get() && isPreviousCursorKey(key))
            moveCursor(-1);
        else if (details.get() && key.getKeyType() == KeyType.Character && key.getCharacter() != null
                && Character.toLowerCase(key.getCharacter()) == 'e')
            explainer.set(!explainer.get());
        else if (!details.get() && isRightKey(key))
            handleOverviewRight();
        else if (!details.get() && isLeftKey(key))
            handleOverviewLeft();
        else if (!details.get() && isNextCoreKey(key)) {
            if (!eventsFocused.get())
                moveVerticalCard(1);
        } else if (!details.get() && isPreviousCoreKey(key)) {
            if (!eventsFocused.get())
                moveVerticalCard(-1);
        } else if (key.getKeyType() == KeyType.Character && key.getCharacter() != null) {
            char ch = Character.toLowerCase(key.getCharacter());
            if (ch == 'r')
                refresh();
            else if (ch == 'e' && !details.get()) {
                eventsOpen.set(true);
                selectedEventIndex.set(0);
            } else if (ch == 'x' && !details.get()) {
                TerminalSize size = lastRenderSize.get();
                boolean sidebarPossible = size != null
                        && DashboardOverviewRenderer.computeEventsRect(size, true) != null
                        && telemetry.eventLog().size() > 0;
                if (sidebarPossible) {
                    boolean hidden = !eventsSidebarHidden.get();
                    eventsSidebarHidden.set(hidden);
                    if (hidden)
                        eventsFocused.set(false);
                } else {
                    eventsOpen.set(true);
                    selectedEventIndex.set(0);
                }
            } else if (ch == '/' && !details.get())
                filteringEvents = true;
        }
    }

    private void handleOverviewRight() {
        if (eventsFocused.get())
            return;
        if (isEventsSidebarVisible() && isRightEdgeCard(selectedCard.get())) {
            eventsFocused.set(true);
            return;
        }
        moveLinearCard(1);
    }

    private void handleOverviewLeft() {
        if (eventsFocused.get()) {
            eventsFocused.set(false);
            return;
        }
        moveLinearCard(-1);
    }

    private boolean shouldShowEventsSidebar() {
        return !eventsSidebarHidden.get() && telemetry.eventLog().size() > 0;
    }

    private boolean isEventsSidebarVisible() {
        TerminalSize size = lastRenderSize.get();
        return size != null && DashboardOverviewRenderer.computeEventsRect(size, shouldShowEventsSidebar()) != null;
    }

    private boolean isRightEdgeCard(int cardIndex) {
        int count = cardCount();
        return cardIndex == 1 || cardIndex == 3 || cardIndex == count - 1;
    }

    private void handleEventsOverlayKey(KeyStroke key) {
        if (key.getKeyType() == KeyType.Escape) {
            if (!eventFilterQuery.isEmpty()) {
                eventFilterQuery = "";
                selectedEventIndex.set(0);
            } else
                eventsOpen.set(false);
            return;
        }
        if (key.getKeyType() == KeyType.Enter) {
            eventsOpen.set(false);
            return;
        }
        if (isNextCoreKey(key))
            scrollEventSelection(1);
        else if (isPreviousCoreKey(key))
            scrollEventSelection(-1);
        else if (key.getKeyType() == KeyType.PageDown)
            scrollEventSelection(10);
        else if (key.getKeyType() == KeyType.PageUp)
            scrollEventSelection(-10);
        else if (key.getKeyType() == KeyType.Home)
            selectedEventIndex.set(0);
        else if (key.getKeyType() == KeyType.End) {
            int max = Math.max(0, filteredEventCount() - 1);
            selectedEventIndex.set(max);
        } else if (key.getKeyType() == KeyType.Character && key.getCharacter() != null) {
            char ch = Character.toLowerCase(key.getCharacter());
            if (ch == '/')
                filteringEvents = true;
            else if (ch == 'x')
                eventsOpen.set(false);
        }
    }

    private void scrollEventSelection(int delta) {
        int count = filteredEventCount();
        if (count == 0) {
            selectedEventIndex.set(0);
            return;
        }
        selectedEventIndex.updateAndGet(value -> Math.max(0, Math.min(count - 1, value + delta)));
    }

    private int filteredEventCount() {
        return EventsOverlayRenderer.filteredNewestFirst(telemetry.eventLog(), eventFilterQuery).size();
    }

    private void handleMouse(MouseAction mouse) {
        if (!mouse.isMouseDown() || mouse.getButton() != 1)
            return;
        TerminalSize size = lastRenderSize.get();
        TerminalPosition pos = mouse.getPosition();
        if (size == null || pos == null)
            return;
        if (eventsOpen.get()) {
            EventsOverlayRenderer.ControlHit hit = EventsOverlayRenderer.hitTestControl(
                    size, !eventFilterQuery.isEmpty(), pos.getColumn(), pos.getRow());
            if (hit == EventsOverlayRenderer.ControlHit.FILTER) {
                filteringEvents = true;
                if (Shell.isTouchMode()) {
                    System.out.print("\u001b]99;filter\u0007");
                    System.out.flush();
                }
                return;
            }
            if (hit == EventsOverlayRenderer.ControlHit.CLEAR) {
                eventFilterQuery = "";
                filteringEvents = false;
                selectedEventIndex.set(0);
                return;
            }
            DashboardOverviewRenderer.OverlayRect overlay = DashboardOverviewRenderer.computeOverlayRect(size);
            if (overlay == null || !overlay.contains(pos.getColumn(), pos.getRow())
                    || (!Shell.isTouchMode() && pos.getRow() == overlay.y())) {
                eventsOpen.set(false);
                filteringEvents = false;
            }
            return;
        }
        if (!details.get()) {
            boolean showEvents = shouldShowEventsSidebar();
            if (DashboardOverviewRenderer.hitTestEventsHide(size, pos.getColumn(), pos.getRow(), showEvents)) {
                eventsSidebarHidden.set(true);
                eventsFocused.set(false);
                return;
            }
            if (DashboardOverviewRenderer.hitTestEvents(size, pos.getColumn(), pos.getRow(), showEvents)) {
                eventsFocused.set(true);
                eventsOpen.set(true);
                selectedEventIndex.set(0);
                return;
            }
            int tile = DashboardOverviewRenderer.hitTestTile(size, cardCount(), pos.getColumn(), pos.getRow(), showEvents);
            if (tile >= 0) {
                eventsFocused.set(false);
                selectedCard.set(tile);
                rememberColumn(tile);
                details.set(true);
                resetDetailState();
            }
            return;
        }
        DashboardOverviewRenderer.DrillInControlHit controlHit =
                DashboardOverviewRenderer.hitTestDrillInControl(size, currentCard(), pos.getColumn(), pos.getRow());
        if (controlHit != null) {
            switch (controlHit) {
                case DashboardOverviewRenderer.RangeHit(var r) -> detailRange.set(r);
                case DashboardOverviewRenderer.CpuModeHit(var pc) -> perCore.set(pc);
                case DashboardOverviewRenderer.DiskModeHit(var m) -> filesystemIoMode.set(m);
            }
            detailCursor.set(-1);
            return;
        }
        DashboardOverviewRenderer.OverlayRect overlay = DashboardOverviewRenderer.computeOverlayRect(size);
        if (overlay == null || !overlay.contains(pos.getColumn(), pos.getRow())
                || (!com.ricky.thyme.ui.Shell.isTouchMode() && pos.getRow() == overlay.y()))
            details.set(false);
    }

    private void moveLinearCard(int delta) {
        int max = Math.max(0, cardCount() - 1);
        int next = selectedCard.updateAndGet(value -> Math.max(0, Math.min(max, value + delta)));
        rememberColumn(next);
    }

    private void moveVerticalCard(int delta) {
        int count = cardCount();
        int max = Math.max(0, count - 1);
        selectedCard.updateAndGet(current -> {
            if (delta > 0) {
                if (current == 0) {
                    lastCollageColumn.set(0);
                    return Math.min(2, max);
                }
                if (current == 1) {
                    lastCollageColumn.set(1);
                    return Math.min(3, max);
                }
                if (current == 2) {
                    lastCollageColumn.set(0);
                    return Math.min(4, max);
                }
                if (current == 3) {
                    lastCollageColumn.set(1);
                    return Math.min(count >= 6 ? 5 : 4, max);
                }
                return current;
            }
            if (current == 2) {
                lastCollageColumn.set(0);
                return 0;
            }
            if (current == 3) {
                lastCollageColumn.set(1);
                return 1;
            }
            if (current == 4) {
                if (count >= 6) {
                    lastCollageColumn.set(0);
                    return 2;
                }
                return lastCollageColumn.get() == 1 ? 3 : 2;
            }
            if (current == 5 || current == 6) {
                lastCollageColumn.set(1);
                return 3;
            }
            return current;
        });
    }

    private void rememberColumn(int cardIndex) {
        if (cardIndex == 0 || cardIndex == 2 || cardIndex == 4 && cardCount() >= 6)
            lastCollageColumn.set(0);
        else if (cardIndex == 1 || cardIndex == 3 || cardIndex == 5 || cardIndex == 6)
            lastCollageColumn.set(1);
    }

    private void handleEventFilterKey(KeyStroke key) {
        if (key.getKeyType() == KeyType.Enter) {
            filteringEvents = false;
            return;
        }
        if (key.getKeyType() == KeyType.Escape) {
            filteringEvents = false;
            eventFilterQuery = "";
            selectedEventIndex.set(0);
            return;
        }
        if (key.getKeyType() == KeyType.Backspace) {
            if (!eventFilterQuery.isEmpty()) {
                eventFilterQuery = eventFilterQuery.substring(0, eventFilterQuery.length() - 1);
                selectedEventIndex.set(0);
            }
            return;
        }
        Character c = key.getCharacter();
        if (c != null && !Character.isISOControl(c)) {
            eventFilterQuery += c;
            selectedEventIndex.set(0);
        }
    }

    private void resetDetailState() {
        detailRange.set(TimeSeriesBuffer.Range.FIFTEEN_MINUTES);
        perCore.set(false);
        selectedCore.set(0);
        filesystemIoMode.set(DashboardOverviewRenderer.FilesystemIoMode.BOTH);
        selectedFilesystem.set(0);
        explainer.set(false);
        resetCursor();
    }

    /**
     * Moves to the previous/next drill-in (KPI card) while an overlay is open.
     */
    private void moveDrillIn(int delta) {
        int count = cardCount();
        if (count == 0)
            return;
        int next = Math.max(0, Math.min(count - 1, selectedCard.get() + delta));
        if (next == selectedCard.get())
            return;
        selectedCard.set(next);
        rememberColumn(next);
        perCore.set(false);
        selectedCore.set(0);
        filesystemIoMode.set(DashboardOverviewRenderer.FilesystemIoMode.BOTH);
        selectedFilesystem.set(0);
        resetCursor();
    }

    private void resetCursor() {
        if (perCore.get()) {
            AtomicInteger cursor = selectedCoreCursor();
            if (cursor != null)
                cursor.set(-1);
        } else
            detailCursor.set(-1);
    }

    private void moveCursor(int delta) {
        ROverviewCard card = currentCard();
        boolean perCoreCard = card.kind() == ROverviewCard.Kind.CPU && perCore.get();
        TimeSeriesBuffer history = perCoreCard ? selectedCoreHistory() : historyForSelectedCard();
        if (history == null)
            return;
        int length = history.samples(detailRange.get()).length;
        if (length == 0)
            return;
        AtomicInteger cursorState = perCoreCard ? selectedCoreCursor() : detailCursor;
        if (cursorState == null)
            return;
        int current = cursorState.get();
        if (current < 0) {
            if (delta > 0)
                return;
            current = length - 1;
        } else if (delta > 0 && current == length - 1) {
            cursorState.set(-1);
            return;
        } else
            current = Math.max(0, Math.min(length - 1, current + delta));
        cursorState.set(current);
    }

    private AtomicInteger selectedCoreCursor() {
        List<AtomicInteger> cursors = syncedCoreCursors();
        int index = selectedCore.get();
        return index >= 0 && index < cursors.size() ? cursors.get(index) : null;
    }

    private List<AtomicInteger> syncedCoreCursors() {
        int coreCount = telemetry.coreHistories().size();
        List<AtomicInteger> current = coreCursors.get();
        if (current.size() == coreCount) {
            return current;
        }
        List<AtomicInteger> next = new ArrayList<>();
        for (int index = 0; index < coreCount; index++) {
            next.add(index < current.size() ? current.get(index) : new AtomicInteger(-1));
        }
        List<AtomicInteger> immutable = List.copyOf(next);
        coreCursors.set(immutable);
        selectedCore.updateAndGet(value -> Math.max(0, Math.min(value, Math.max(0, coreCount - 1))));
        return immutable;
    }

    private TimeSeriesBuffer selectedCoreHistory() {
        List<TimeSeriesBuffer> histories = telemetry.coreHistories();
        int index = selectedCore.get();
        return index >= 0 && index < histories.size() ? histories.get(index) : null;
    }

    private TimeSeriesBuffer historyForSelectedCard() {
        return switch (currentCard().kind()) {
            case CPU ->
                telemetry.cpuHistory();
            case RAM ->
                telemetry.memoryHistory();
            case NETWORK ->
                telemetry.networkRxHistory();
            case GPU ->
                telemetry.gpuHistory();
            case FILESYSTEM, MORE_FILESYSTEMS -> {
                String mountPoint = activeDetailFilesystemMountPoint();
                if (mountPoint == null)
                    yield null;
                TelemetryService.FilesystemHistory history = telemetry.filesystemHistory(mountPoint);
                yield filesystemIoMode.get() == DashboardOverviewRenderer.FilesystemIoMode.WRITE
                        ? history.write() : history.read();
            }
            case DISK_TOTAL ->
                telemetry.diskIoHistory();
        };
    }

    private int filesystemCount() {
        return ROverviewCard.overflowFilesystems(telemetry.snapshot()).size();
    }

    private String activeDetailFilesystemMountPoint() {
        ROverviewCard card = currentCard();
        if (card.filesystem())
            return card.mountPoint();
        List<RDiskSnapshot.Filesystem> overflow = ROverviewCard.overflowFilesystems(telemetry.snapshot());
        if (overflow.isEmpty())
            return null;
        int index = Math.max(0, Math.min(selectedFilesystem.get(), overflow.size() - 1));
        return overflow.get(index).mountPoint();
    }

    private ROverviewCard currentCard() {
        List<ROverviewCard> cards = ROverviewCard.cards(telemetry.snapshot());
        int index = Math.max(0, Math.min(selectedCard.get(), cards.size() - 1));
        return cards.get(index);
    }

    private int cardCount() {
        return ROverviewCard.cards(telemetry.snapshot()).size();
    }

    private static boolean isNextCoreKey(KeyStroke key) {
        return key.getKeyType() == KeyType.ArrowDown
                || key.getKeyType() == KeyType.Character && key.getCharacter() != null
                && Character.toLowerCase(key.getCharacter()) == 'j';
    }

    private static boolean isPreviousCoreKey(KeyStroke key) {
        return key.getKeyType() == KeyType.ArrowUp
                || key.getKeyType() == KeyType.Character && key.getCharacter() != null
                && Character.toLowerCase(key.getCharacter()) == 'k';
    }

    @Override
    public void refresh() {
        telemetry.refresh(background);
    }

    void sampleGpu() {
        telemetry.sampleGpu();
    }

    RGpuSeries testGpuSeries() {
        return telemetry.gpuSeries();
    }

    void sampleServices() {
        telemetry.sampleServices();
    }

    void updateSnapshot(RCpuSnapshot cpu, RMemorySnapshot memory, List<RGpuSnapshot> gpu,
            RDiskSnapshot disk, List<RServiceSnapshot> services, Map<String, String> errors) {
        telemetry.updateSnapshot(cpu, memory, gpu, disk, services, errors);
    }

    void updateSnapshot(RCpuSnapshot cpu, RMemorySnapshot memory, List<RGpuSnapshot> gpu,
            RDiskSnapshot disk, List<RServiceSnapshot> services, Map<String, String> errors,
            RHostSnapshot host) {
        telemetry.updateSnapshot(cpu, memory, gpu, disk, services, errors, host);
    }

    void updateSnapshot(RCpuSnapshot cpu, RMemorySnapshot memory, List<RGpuSnapshot> gpu,
            RDiskSnapshot disk, List<RServiceSnapshot> services, Map<String, String> errors,
            RHostSnapshot host, RNetworkSnapshot network) {
        telemetry.updateSnapshot(cpu, memory, gpu, disk, services, errors, host, network);
    }

    public EventLogBuffer testEventLog() {
        return telemetry.eventLog();
    }

    int testSelectedCard() {
        return selectedCard.get();
    }

    boolean testShowingDetails() {
        return details.get();
    }

    boolean testEventsFocused() {
        return eventsFocused.get();
    }

    boolean testEventsOpen() {
        return eventsOpen.get();
    }

    int testSelectedEventIndex() {
        return selectedEventIndex.get();
    }

    @Override
    public boolean capturesGlobalNavigation() {
        return details.get() || eventsOpen.get() || filteringEvents;
    }

    TimeSeriesBuffer.Range testDetailRange() {
        return detailRange.get();
    }

    boolean testPerCoreSelected() {
        return perCore.get();
    }

    int detailCursor() {
        boolean perCoreCard = perCore.get()
                && currentCard().kind() == ROverviewCard.Kind.CPU;
        AtomicInteger cursor = perCoreCard ? selectedCoreCursor() : detailCursor;
        return cursor == null ? -1 : cursor.get();
    }

    int testSelectedCore() {
        return selectedCore.get();
    }

    DashboardOverviewRenderer.FilesystemIoMode testFilesystemIoMode() {
        return filesystemIoMode.get();
    }

    boolean testFilesystemWriteSelected() {
        return filesystemIoMode.get() == DashboardOverviewRenderer.FilesystemIoMode.WRITE;
    }

    boolean testEventsSidebarHidden() {
        return eventsSidebarHidden.get();
    }

    int testSelectedFilesystem() {
        return selectedFilesystem.get();
    }

    @Override
    public void close() {
        telemetry.close();
    }

    void filesystemEvent(RDiskSnapshot.Filesystem filesystem) {
        telemetry.filesystemEvent(filesystem);
    }

    @Override
    public void render(TextGraphics graphics, TerminalSize size) {
        lastRenderSize.set(size);
        if (DashboardOverviewRenderer.computeEventsRect(size, shouldShowEventsSidebar()) == null)
            eventsFocused.set(false);
        List<AtomicInteger> cursors = syncedCoreCursors();
        DashboardOverviewRenderer.draw(graphics, size, telemetry.snapshot(),
                telemetry.cpuHistory(), telemetry.memoryHistory(),
                telemetry.swapHistory(), telemetry.networkRxHistory(), telemetry.networkTxHistory(),
                telemetry.gpuSeries(), telemetry.diskIoHistory(),
                telemetry.eventLog(), telemetry.pageError(), selectedCard.get(), details.get(), detailRange.get(),
                detailCursor(), perCore.get(), explainer.get(), telemetry.coreHistories(), selectedCore.get(),
                cursors.stream().mapToInt(AtomicInteger::get).toArray(),
                telemetry.filesystemSeries(), filesystemIoMode.get(), filteringEvents, eventFilterQuery,
                selectedFilesystem.get(), eventsFocused.get(), eventsOpen.get(),
                selectedEventIndex.get(), eventsSidebarHidden.get());
    }

    private static boolean isRightKey(KeyStroke key) {
        return key.getKeyType() == KeyType.ArrowRight || isNextCursorKey(key);
    }

    private static boolean isLeftKey(KeyStroke key) {
        return key.getKeyType() == KeyType.ArrowLeft || isPreviousCursorKey(key);
    }

    private static boolean isNextRangeKey(KeyStroke key) {
        return key.getKeyType() == KeyType.Character && key.getCharacter() != null
                && (key.getCharacter() == ']' || Character.toLowerCase(key.getCharacter()) == 't');
    }

    private static boolean isPreviousRangeKey(KeyStroke key) {
        return key.getKeyType() == KeyType.Character && key.getCharacter() != null
                && key.getCharacter() == '[';
    }

    private static boolean isNextCursorKey(KeyStroke key) {
        return key.getKeyType() == KeyType.Character && key.getCharacter() != null
                && Character.toLowerCase(key.getCharacter()) == 'l';
    }

    private static boolean isPreviousCursorKey(KeyStroke key) {
        return key.getKeyType() == KeyType.Character && key.getCharacter() != null
                && Character.toLowerCase(key.getCharacter()) == 'h';
    }

    void drawHeader(TextGraphics graphics, int width) {
        RDashboardSnapshot current = telemetry.snapshot();
        graphics.setBackgroundColor(BACKGROUND);
        put(graphics, 1, 0, width - 2, " THYME  /  SYSTEM MONITOR ", TEAL, true);
        put(graphics, Math.max(30, width - 22), 0, 20,
                current == null ? "LIVE  •  --:--:--" : "LIVE  •  " + CLOCK.format(current.sampledAt()),
                MUTED);
        graphics.setForegroundColor(BORDER);
        if (width > 0)
            graphics.drawLine(0, 1, width - 1, 1, '─');
    }

    void drawFooter(TextGraphics graphics, int width, int height) {
        graphics.setBackgroundColor(BACKGROUND);
        graphics.setForegroundColor(BORDER);
        graphics.drawLine(0, height - 1, width - 1, height - 1, '─');
        put(graphics, 1, height - 1, width - 2,
                " d containers   •   ↑/↓ select service   •   r refresh   •   q quit ", MUTED);
    }

    static void drawPanel(
            TextGraphics graphics, int x, int y, int width, int height, String title, TextColor accent) {
        if (width < 4 || height < 3)
            return;
        graphics.setBackgroundColor(PANEL);
        graphics.fillRectangle(new TerminalPosition(x, y), new TerminalSize(width, height), ' ');
        graphics.setForegroundColor(BORDER);
        graphics.drawLine(x, y, x + width - 1, y, '─');
        graphics.drawLine(x, y + height - 1, x + width - 1, y + height - 1, '─');
        graphics.drawLine(x, y, x, y + height - 1, '│');
        graphics.drawLine(x + width - 1, y, x + width - 1, y + height - 1, '│');
        graphics.setCharacter(x, y, '┌');
        graphics.setCharacter(x + width - 1, y, '┐');
        graphics.setCharacter(x, y + height - 1, '└');
        graphics.setCharacter(x + width - 1, y + height - 1, '┘');
        put(graphics, x + 2, y, width - 4, " " + title + " ", accent, true);
    }

    void drawCpu(TextGraphics graphics, RDashboardSnapshot current, int x, int y, int width, int height) {
        RCpuSnapshot cpu = current.cpu();
        int row = y + 1;
        if (cpu == null) {
            put(graphics, x + 2, row, width - 4, "Unavailable: " + current.errors().getOrDefault("CPU", "no data"), RED);
            return;
        }
        int bottom = y + height - 1;
        if (row >= bottom)
            return;
        put(graphics, x + 2, row, width - 4, shorten(cpu.model(), width - 5), TEXT);
        row++;
        if (row < bottom)
            row = gauge(graphics, x + 2, row, width - 4, "TOTAL", cpu.totalUsagePercent(), TEAL);
        if (row < bottom) {
            put(graphics, x + 2, row, width - 4,
                    "15m " + sparkline(telemetry.cpuHistory().samples(TimeSeriesBuffer.Range.FIFTEEN_MINUTES), width - 18)
                    + age(telemetry.cpuHistory()), TEAL);
            row++;
        }
        if (row < bottom) {
            put(graphics, x + 2, row, width - 4,
                    "Temp " + temperature(cpu.temperatureCelsius()) + "   "
                    + cpu.logicalProcessors() + " threads",
                    MUTED);
            row++;
        }
        int coresPerLine = Math.max(1, (width - 5) / 12);
        for (int index = 0; index < cpu.cores().size() && row < bottom; index += coresPerLine) {
            StringBuilder line = new StringBuilder();
            for (int core = index; core < Math.min(index + coresPerLine, cpu.cores().size()); core++) {
                if (!line.isEmpty())
                    line.append("  ");
                RCpuSnapshot.Core value = cpu.cores().get(core);
                line.append("C").append(value.index()).append(' ')
                        .append(percent(value.usagePercent())).append(' ')
                        .append(shortFrequency(value.frequencyHz()));
            }
            put(graphics, x + 2, row, width - 4, line.toString(), BLUE);
            row++;
        }
    }

    void drawMemory(TextGraphics graphics, RDashboardSnapshot current, int x, int y, int width, int height) {
        RMemorySnapshot memory = current.memory();
        if (memory == null) {
            put(graphics, x + 2, y + 1, width - 4,
                    "Unavailable: " + current.errors().getOrDefault("RAM", "no data"), RED);
            return;
        }
        int bottom = y + height - 1;
        int row = gauge(graphics, x + 2, y + 1, width - 4, "RAM", ratio(memory.usedBytes(), memory.totalBytes()),
                BLUE);
        if (row < bottom) {
            put(graphics, x + 2, row, width - 4,
                    gib(memory.usedBytes()) + " / " + gib(memory.totalBytes()) + " GiB used",
                    TEXT);
            row++;
        }
        if (row < y + height - 1) {
            put(graphics, x + 2, row, width - 4,
                    "15m " + sparkline(telemetry.memoryHistory().samples(TimeSeriesBuffer.Range.FIFTEEN_MINUTES), width - 18)
                    + age(telemetry.memoryHistory()), BLUE);
            row++;
        }
        if (row < y + height - 1)
            row = gauge(graphics, x + 2, row, width - 4, "SWAP",
                    ratio(memory.swapUsedBytes(), memory.swapTotalBytes()), PURPLE);
        if (row < y + height - 1)
            put(graphics, x + 2, row, width - 4,
                    gib(memory.swapUsedBytes()) + " / " + gib(memory.swapTotalBytes()) + " GiB used", MUTED);
    }

    void drawGpu(TextGraphics graphics, RDashboardSnapshot current, int x, int y, int width, int height) {
        List<RGpuSnapshot> gpus = current.gpu();
        if (gpus == null || gpus.isEmpty()) {
            put(graphics, x + 2, y + 1, width - 4, "No graphics device detected", MUTED);
            String gpuErr = current.errors().get("GPU");
            if (gpuErr != null)
                put(graphics, x + 2, y + 2, width - 4, shorten(gpuErr, width - 5), ORANGE);
            return;
        }
        int row = y + 1;
        for (RGpuSnapshot device : gpus) {
            if (row >= y + height - 1)
                break;
            put(graphics, x + 2, row, width - 4,
                    shorten(device.vendor() + "  " + device.name(), width - 5), TEXT);
            row++;
            if (row < y + height - 1)
                row = gauge(graphics, x + 2, row, width - 4, "GPU", device.utilizationPercent(), PURPLE);
            if (row < y + height - 1) {
                put(graphics, x + 2, row, width - 4,
                        "VRAM " + memory(device.memoryUsedBytes()) + " / " + memory(device.memoryTotalBytes())
                        + "   " + temperature(device.temperatureCelsius()),
                        MUTED);
                row++;
            }
            if (row < y + height - 1) {
                put(graphics, x + 2, row, width - 4,
                        "P " + watts(device.powerWatts()) + "/" + watts(device.powerLimitWatts())
                        + "   C " + mhz(device.graphicsClockMhz())
                        + "   M " + mhz(device.memoryClockMhz()),
                        MUTED);
                row++;
            }
        }
        String error = current.errors().get("GPU");
        if (error != null && row < y + height - 1)
            put(graphics, x + 2, row, width - 4, "Partial metrics: " + error, ORANGE);
    }

    void drawServices(
            TextGraphics graphics, RDashboardSnapshot current, int x, int y, int width, int height) {
        List<RServiceSnapshot> services = current.services();
        int usableRows = Math.max(0, height - 3);
        if (services.isEmpty()) {
            put(graphics, x + 2, y + 1, width - 4, telemetry.serviceMessage(), MUTED);
            return;
        }
        int visible = Math.min(services.size(), usableRows);
        int selectedIdx = Math.max(0, Math.min(selectedService.get(), services.size() - 1));
        int start = Math.max(0, Math.min(selectedIdx - visible + 1, services.size() - visible));
        for (int row = 0; row < visible; row++) {
            int index = start + row;
            RServiceSnapshot service = services.get(index);
            boolean selected = index == selectedIdx;
            String state = "active".equalsIgnoreCase(service.active()) ? "●" : "○";
            String line = state + " " + shorten(service.unit(), Math.max(8, width / 2))
                    + "  " + service.active() + "/" + service.sub();
            put(graphics, x + 2, y + 1 + row, width - 4, line, selected ? TEAL : serviceColor(service));
        }
        if (height > 3)
            put(graphics, x + 2, y + height - 2, width - 4, telemetry.serviceMessage(), MUTED);
    }

    private static int gauge(
            TextGraphics graphics, int x, int y, int width, String label, Double value, TextColor accent) {
        if (width < 10) {
            put(graphics, x, y, width, label + " " + percent(value), accent);
            return y + 1;
        }
        String valueText = percent(value);
        int barWidth = Math.max(4, width - label.length() - valueText.length() - 4);
        put(graphics, x, y, label.length(), label, MUTED, true);
        int barX = x + label.length() + 1;
        int filled = value == null ? 0 : (int) Math.round(barWidth * Math.max(0, Math.min(100, value)) / 100);
        put(graphics, barX, y, filled, BAR_FULL.repeat(filled), accent);
        put(graphics, barX + filled, y, barWidth - filled, BAR_EMPTY.repeat(barWidth - filled), BORDER);
        put(graphics, barX + barWidth + 1, y, valueText.length(), valueText, accent, true);
        return y + 1;
    }

    private static TextColor serviceColor(RServiceSnapshot service) {
        return service.active().equalsIgnoreCase("active") ? GREEN : MUTED;
    }

    private static void put(TextGraphics graphics, int x, int y, int width, String text, TextColor color) {
        put(graphics, x, y, width, text, color, false);
    }

    private static void put(
            TextGraphics graphics, int x, int y, int width, String text, TextColor color, boolean bold) {
        if (width <= 0 || text == null)
            return;
        String clipped = text.substring(0, Math.min(text.length(), width));
        graphics.setForegroundColor(color);
        if (bold)
            graphics.putString(x, y, clipped, com.googlecode.lanterna.SGR.BOLD);
        else
            graphics.putString(x, y, clipped);
    }

    private static String shorten(String value, int maxLength) {
        if (value.length() <= maxLength)
            return value;
        return maxLength <= 1 ? value.substring(0, maxLength) : value.substring(0, maxLength - 1) + "…";
    }

    private static double ratio(long used, long total) {
        return total == 0 ? 0.0 : Math.min(100.0, used * 100.0 / total);
    }

    private static String percent(Double value) {
        return value == null ? "n/a" : String.format("%.0f%%", value);
    }

    static String decimal(Double value) {
        return value == null ? "n/a" : String.format("%.2f", value);
    }

    private static String gib(long bytes) {
        return String.format("%.1f", bytes / (1024.0 * 1024 * 1024));
    }

    private static String memory(Long bytes) {
        return bytes == null ? "n/a" : String.format("%.1fG", bytes / (1024.0 * 1024 * 1024));
    }

    private static String temperature(Double celsius) {
        return celsius == null ? "n/a" : String.format("%.0f°C", celsius);
    }

    private static String watts(Double value) {
        return value == null ? "n/a" : String.format("%.0fW", value);
    }

    private static String mhz(Long value) {
        return value == null ? "n/a" : value + "MHz";
    }

    private static String shortFrequency(Long hertz) {
        return hertz == null ? "n/a" : String.format("%.1fG", hertz / 1_000_000_000.0);
    }

    private static String age(TimeSeriesBuffer buffer) {
        Duration age = buffer.latestAge();
        if (age == null || age.compareTo(Duration.ofSeconds(2)) <= 0)
            return "";
        return "  age " + Math.max(1, age.toSeconds()) + "s";
    }

    private static String sparkline(double[] values, int width) {
        if (values.length == 0 || width <= 0)
            return "waiting for samples";
        int start = Math.max(0, values.length - width);
        StringBuilder line = new StringBuilder(values.length - start);
        for (int index = start; index < values.length; index++) {
            if (Double.isNaN(values[index])) {
                line.append(' ');
                continue;
            }
            double value = Math.max(0, Math.min(100, values[index]));
            line.append(SPARKLINE[(int) Math.round(value / 100 * (SPARKLINE.length - 1))]);
        }
        return line.toString();
    }
}
