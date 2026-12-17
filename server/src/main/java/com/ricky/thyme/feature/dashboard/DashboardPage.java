package com.ricky.thyme.feature.dashboard;

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.graphics.TextGraphics;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import com.googlecode.lanterna.input.MouseAction;
import com.ricky.thyme.feature.cpu.OshiCpuProvider;
import com.ricky.thyme.feature.disk.IDiskProvider;
import com.ricky.thyme.feature.disk.RDiskSnapshot;
import com.ricky.thyme.feature.gpu.OshiGpuProvider;
import com.ricky.thyme.feature.gpu.RGpuSnapshot;
import com.ricky.thyme.feature.host.IHostProvider;
import com.ricky.thyme.feature.memory.OshiMemoryProvider;
import com.ricky.thyme.feature.network.INetworkProvider;
import com.ricky.thyme.feature.services.ServiceProvider;
import com.ricky.thyme.feature.telemetry.EventLogBuffer;
import com.ricky.thyme.feature.telemetry.IViewerPresence;
import com.ricky.thyme.feature.telemetry.TimeSeriesBuffer;
import com.ricky.thyme.ui.Page;
import com.ricky.thyme.ui.PageChrome;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

public final class DashboardPage extends Page {

    private final TelemetryService telemetry;
    private final boolean shared;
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
                new TelemetryService.Providers(
                        cpuProvider == null ? null : cpuProvider::read,
                        memoryProvider == null ? null : memoryProvider::read,
                        gpuProvider,
                        null,
                        diskProvider,
                        serviceProvider,
                        hostProvider,
                        null),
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
                TelemetryService.Providers.of(
                        cpuProvider,
                        memoryProvider,
                        gpuProvider,
                        diskProvider,
                        serviceProvider,
                        hostProvider,
                        networkProvider),
                IViewerPresence.ALWAYS_ACTIVE),
                false);
    }

    public DashboardPage(TelemetryService telemetry, boolean shared) {
        this.telemetry = Objects.requireNonNull(telemetry, "telemetry");
        this.shared = shared;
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
        DashboardLayout layout = DashboardLayout.compute(
                size, cardCount(), shouldShowEventsSidebar(), uiContext().touchMode());
        return layout.hasEventsSidebar();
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
        DashboardLayout layout = DashboardLayout.compute(
                size, cardCount(), shouldShowEventsSidebar(), uiContext().touchMode());
        if (eventsOpen.get()) {
            EventsOverlayRenderer.ControlHit hit = layout.hitTestEventsOverlayControl(
                    !eventFilterQuery.isEmpty(), pos.getColumn(), pos.getRow());
            if (hit == EventsOverlayRenderer.ControlHit.FILTER) {
                filteringEvents = true;
                if (uiContext().touchMode()) {
                    uiContext().emitControl("\u001b]99;filter\u0007");
                }
                return;
            }
            if (hit == EventsOverlayRenderer.ControlHit.CLEAR) {
                eventFilterQuery = "";
                filteringEvents = false;
                selectedEventIndex.set(0);
                return;
            }
            PageChrome.OverlayRect overlay = layout.overlayRect();
            if (overlay == null || !overlay.contains(pos.getColumn(), pos.getRow())
                    || (!uiContext().touchMode() && pos.getRow() == overlay.y())) {
                eventsOpen.set(false);
                filteringEvents = false;
            }
            return;
        }
        if (!details.get()) {
            if (layout.hitTestEventsHide(pos.getColumn(), pos.getRow())) {
                eventsSidebarHidden.set(true);
                eventsFocused.set(false);
                return;
            }
            if (layout.hitTestEvents(pos.getColumn(), pos.getRow())) {
                eventsFocused.set(true);
                eventsOpen.set(true);
                selectedEventIndex.set(0);
                return;
            }
            int tile = layout.hitTestTile(pos.getColumn(), pos.getRow());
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
                layout.hitTestDrillInControl(currentCard(), pos.getColumn(), pos.getRow());
        if (controlHit != null) {
            switch (controlHit) {
                case DashboardOverviewRenderer.RangeHit(var r) -> detailRange.set(r);
                case DashboardOverviewRenderer.CpuModeHit(var pc) -> perCore.set(pc);
                case DashboardOverviewRenderer.DiskModeHit(var m) -> filesystemIoMode.set(m);
            }
            detailCursor.set(-1);
            return;
        }
        PageChrome.OverlayRect overlay = layout.overlayRect();
        if (overlay == null || !overlay.contains(pos.getColumn(), pos.getRow())
                || (!uiContext().touchMode() && pos.getRow() == overlay.y()))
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

    TelemetryService telemetry() {
        return telemetry;
    }

    public EventLogBuffer testEventLog() {
        return telemetry.eventLog();
    }

    DashboardViewState viewState() {
        List<AtomicInteger> cursors = syncedCoreCursors();
        return new DashboardViewState(
                selectedCard.get(),
                details.get(),
                detailRange.get(),
                detailCursor(),
                perCore.get(),
                explainer.get(),
                selectedCore.get(),
                cursors.stream().mapToInt(AtomicInteger::get).toArray(),
                filesystemIoMode.get(),
                filteringEvents,
                eventFilterQuery,
                selectedFilesystem.get(),
                eventsFocused.get(),
                eventsOpen.get(),
                selectedEventIndex.get(),
                eventsSidebarHidden.get(),
                uiContext().touchMode());
    }

    @Override
    public boolean capturesGlobalNavigation() {
        return details.get() || eventsOpen.get() || filteringEvents;
    }

    int detailCursor() {
        boolean perCoreCard = perCore.get()
                && currentCard().kind() == ROverviewCard.Kind.CPU;
        AtomicInteger cursor = perCoreCard ? selectedCoreCursor() : detailCursor;
        return cursor == null ? -1 : cursor.get();
    }

    @Override
    public void close() {
        telemetry.close();
    }

    @Override
    public void render(TextGraphics graphics, TerminalSize size) {
        lastRenderSize.set(size);
        DashboardLayout layout = DashboardLayout.compute(
                size, cardCount(), shouldShowEventsSidebar(), uiContext().touchMode());
        if (!layout.hasEventsSidebar())
            eventsFocused.set(false);
        DashboardOverviewRenderer.draw(graphics, size, telemetry.view(), viewState());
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
}
