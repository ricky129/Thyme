package com.ricky.thyme.feature.containers;

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.graphics.TextGraphics;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import com.googlecode.lanterna.input.MouseAction;
import com.ricky.thyme.feature.telemetry.EventLogBuffer;
import com.ricky.thyme.feature.telemetry.IViewerPresence;
import com.ricky.thyme.feature.telemetry.MetricScheduler;
import com.ricky.thyme.ui.Page;
import com.ricky.thyme.ui.PageChrome;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public final class ContainerPage extends Page {

    private final IContainerProvider provider;
    private final ContainerIconCache iconCache;
    private final IViewerPresence viewerPresence;
    private final boolean readOnly;
    private final AtomicBoolean syncingIcons = new AtomicBoolean();
    private final AtomicReference<TerminalSize> lastRenderSize = new AtomicReference<>();
    private final AtomicInteger scrollRow = new AtomicInteger();
    private final MetricScheduler scheduler = new MetricScheduler();
    private final EventLogBuffer eventLog = new EventLogBuffer();
    private final AtomicReference<List<RContainerSnapshot>> containers = new AtomicReference<>(List.of());
    private final AtomicReference<String> error = new AtomicReference<>();
    private final AtomicReference<String> logs = new AtomicReference<>();
    private final AtomicBoolean loading = new AtomicBoolean();
    private final AtomicBoolean refreshPending = new AtomicBoolean();
    private final AtomicInteger selected = new AtomicInteger();
    private final AtomicReference<String> selectedId = new AtomicReference<>();
    private final AtomicReference<Executor> background = new AtomicReference<>();
    private boolean details;
    private String pendingAction;
    private final AtomicReference<String> message = new AtomicReference<>("Loading Docker containers...");
    private final AtomicInteger selectedLogLine = new AtomicInteger();
    private Instant lastSampleTime;

    private boolean filtering;
    private String filterQuery = "";

    public static ContainerPage testCreate(IContainerProvider provider) {
        return new ContainerPage(provider, ContainerIconCache.inMemory());
    }

    public ContainerPage(IContainerProvider provider, ContainerIconCache iconCache) {
        this(provider, iconCache, IViewerPresence.ALWAYS_ACTIVE, false);
    }

    public ContainerPage(
            IContainerProvider provider,
            ContainerIconCache iconCache,
            IViewerPresence viewerPresence,
            boolean readOnly) {
        this.provider = provider;
        this.iconCache = iconCache;
        this.viewerPresence = viewerPresence == null ? IViewerPresence.ALWAYS_ACTIVE : viewerPresence;
        this.readOnly = readOnly;
    }

    @Override
    public String title() {
        return "Containers";
    }

    @Override
    public void onShow(Executor background) {
        this.background.set(background);
        scheduler.clear();
        scheduler.register(Duration.ofSeconds(5), this::refresh);
        scheduler.register(Duration.ofSeconds(60), this::syncIconsIfNeeded);
        scheduler.start();
        refresh();
    }

    @Override
    public void onHide() {
        scheduler.stop();
        background.set(null);
    }

    public EventLogBuffer testEventLog() {
        return eventLog;
    }

    @Override
    public void close() {
        scheduler.close();
    }

    @Override
    public boolean capturesGlobalNavigation() {
        return details || pendingAction != null || filtering;
    }

    @Override
    public List<String> helpLines() {
        if (pendingAction != null) {
            return List.of(
                    "  y             Confirm " + pendingAction,
                    "  n / Esc       Cancel action"
            );
        }
        if (details) {
            if (readOnly) {
                return List.of(
                        "  ←/→ or h/l    Switch to previous / next container",
                        "  ↑/↓ or j/k    Select & expand recent log line",
                        "  Esc / b       Close log viewer and return to list"
                );
            }
            return List.of(
                    "  ←/→ or h/l    Switch to previous / next container",
                    "  ↑/↓ or j/k    Select & expand recent log line",
                    "  a             Start container (if stopped)",
                    "  s             Stop container (if running)",
                    "  r             Restart container",
                    "  Esc / b       Close log viewer and return to list"
            );
        }
        if (filtering) {
            return List.of(
                    "  Type query    Filter containers by name, image or state",
                    "  Enter         Apply current filter and navigate filtered list",
                    "  Esc           Cancel filter and show all containers",
                    "  Backspace     Delete character"
            );
        }
        return List.of(
                "  ←↑↓→ / hjkl   Select container card",
                "  Enter / Click Open container details & view recent logs",
                "  /             Search / filter containers",
                "  r             Refresh containers list now",
                "  1..2 / Tab    Switch to another page"
        );
    }

    @Override
    public void handleKey(KeyStroke key) {
        if (key instanceof MouseAction mouse) {
            handleMouse(mouse);
            return;
        }
        if (key.getKeyType() == KeyType.Escape) {
            if (filtering) {
                filtering = false;
                filterQuery = "";
                selected.set(0);
                syncSelectedId();
            } else if (pendingAction != null) {
                pendingAction = null;
                message.set("Action cancelled");
            } else if (details) {
                details = false;
                logs.set(null);
            } else if (!filterQuery.isEmpty()) {
                filterQuery = "";
                selected.set(0);
                syncSelectedId();
            }
            return;
        }

        if (filtering) {
            handleFilterKey(key);
            return;
        }

        if (pendingAction != null) {
            if (key.getKeyType() == KeyType.Character && key.getCharacter() != null) {
                char ch = Character.toLowerCase(key.getCharacter());
                if (ch == 'y')
                    executePendingAction();
                else if (ch == 'n') {
                    pendingAction = null;
                    message.set("Action cancelled");
                }
            }
            return;
        }

        if (details) {
            handleDetailKey(key);
            return;
        }

        handleListKey(key);
    }

    private void handleDetailKey(KeyStroke key) {
        if (key.getKeyType() == KeyType.ArrowDown) {
            scrollLogLine(1);
            return;
        }
        if (key.getKeyType() == KeyType.ArrowUp) {
            scrollLogLine(-1);
            return;
        }
        if (key.getKeyType() == KeyType.ArrowLeft) {
            switchContainer(-1);
            return;
        }
        if (key.getKeyType() == KeyType.ArrowRight) {
            switchContainer(1);
            return;
        }

        if (key.getKeyType() != KeyType.Character || key.getCharacter() == null)
            return;

        char ch = Character.toLowerCase(key.getCharacter());
        switch (ch) {
            case 'j' -> scrollLogLine(1);
            case 'k' -> scrollLogLine(-1);
            case 'h' -> switchContainer(-1);
            case 'l' -> switchContainer(1);
            case 'r' -> requestAction("restart");
            case 's' -> {
                RContainerSnapshot c = selectedContainer();
                if (c != null && "running".equalsIgnoreCase(c.state()))
                    requestAction("stop");
            }
            case 'a' -> {
                RContainerSnapshot c = selectedContainer();
                if (c != null && !"running".equalsIgnoreCase(c.state()))
                    requestAction("start");
            }
            case 'b', 'q' -> {
                details = false;
                logs.set(null);
            }
            default -> {
            }
        }
    }

    private void handleMouse(MouseAction mouse) {
        if (!mouse.isMouseDown() || mouse.getButton() != 1 || filtering || pendingAction != null)
            return;
        TerminalSize size = lastRenderSize.get();
        if (size == null || mouse.getPosition() == null)
            return;
        int col = mouse.getPosition().getColumn();
        int row = mouse.getPosition().getRow();
        if (details) {
            PageChrome.OverlayRect rect = PageChrome.computeOverlayRect(size);
            if (rect == null || !rect.contains(col, row) || row == rect.y()) {
                details = false;
                logs.set(null);
            }
            return;
        }
        int hit = ContainerRenderer.hitTestCard(size, filteredContainers().size(), scrollRow.get(), col, row);
        if (hit >= 0) {
            selected.set(hit);
            syncSelectedId();
            details = true;
            selectedLogLine.set(0);
            logs.set(null);
            loadLogs();
        }
    }

    private int columns() {
        TerminalSize size = lastRenderSize.get();
        return size == null ? 2 : ContainerRenderer.gridColumns(size.getColumns());
    }

    private void moveSelection(int dx, int dy) {
        int count = filteredContainers().size();
        int cols = columns();
        selected.updateAndGet(value -> {
            if (dx != 0)
                return Math.max(0, Math.min(Math.max(0, count - 1), value + dx));
            if (dy < 0)
                return value >= cols ? value - cols : value;
            int next = value + cols;
            if (next < count)
                return next;
            int lastRowStart = Math.max(0, (count - 1) / cols * cols);
            return value < lastRowStart ? count - 1 : value;
        });
        syncSelectedId();
    }

    private void handleListKey(KeyStroke key) {
        switch (key.getKeyType()) {
            case ArrowDown -> moveSelection(0, 1);
            case ArrowUp -> moveSelection(0, -1);
            case ArrowLeft -> moveSelection(-1, 0);
            case ArrowRight -> moveSelection(1, 0);
            case Enter -> {
                if (!filteredContainers().isEmpty()) {
                    details = true;
                    selectedLogLine.set(0);
                    logs.set(null);
                    loadLogs();
                }
            }
            case Character -> handleListCharacter(key);
            default -> {
            }
        }
    }

    private void handleListCharacter(KeyStroke key) {
        if (key.getCharacter() == null)
            return;
        char ch = Character.toLowerCase(key.getCharacter());
        if (ch == 'j')
            moveSelection(0, 1);
        else if (ch == 'k')
            moveSelection(0, -1);
        else if (ch == 'h')
            moveSelection(-1, 0);
        else if (ch == 'l')
            moveSelection(1, 0);
        else if (ch == 'r')
            refresh();
        else if (ch == '/')
            filtering = true;
    }

    private void handleFilterKey(KeyStroke key) {
        if (key.getKeyType() == KeyType.Enter) {
            filtering = false;
            return;
        }
        if (key.getKeyType() == KeyType.Backspace) {
            if (!filterQuery.isEmpty()) {
                filterQuery = filterQuery.substring(0, filterQuery.length() - 1);
                selected.set(0);
                syncSelectedId();
            }
            return;
        }
        Character c = key.getCharacter();
        if (c != null && !Character.isISOControl(c)) {
            filterQuery += c;
            selected.set(0);
            syncSelectedId();
        }
    }

    private List<RContainerSnapshot> filteredContainers() {
        List<RContainerSnapshot> list = containers.get();
        if (filterQuery.isEmpty())
            return list;
        String q = filterQuery.toLowerCase(Locale.ROOT);
        List<RContainerSnapshot> result = new ArrayList<>();
        for (RContainerSnapshot c : list) {
            if ((c.name() != null && c.name().toLowerCase(Locale.ROOT).contains(q))
                    || (c.image() != null && c.image().toLowerCase(Locale.ROOT).contains(q))
                    || (c.state() != null && c.state().toLowerCase(Locale.ROOT).contains(q)))
                result.add(c);
        }
        return result;
    }

    private void scrollLogLine(int delta) {
        String logText = logs.get();
        if (logText == null)
            return;
        List<String> lines = logText.lines().toList();
        if (lines.isEmpty())
            return;
        selectedLogLine.updateAndGet(idx -> Math.max(0, Math.min(idx + delta, lines.size() - 1)));
    }

    private void switchContainer(int delta) {
        List<RContainerSnapshot> list = filteredContainers();
        if (list.isEmpty())
            return;
        int next = (selected.get() + delta + list.size()) % list.size();
        selected.set(next);
        syncSelectedId();
        selectedLogLine.set(0);
        logs.set(null);
        loadLogs();
    }

    public void onViewerAttached() {
        refresh();
    }

    @Override
    public void refresh() {
        if (!viewerPresence.hasActiveViewers())
            return;
        Executor executor = background.get();
        if (executor == null)
            return;
        if (!loading.compareAndSet(false, true)) {
            refreshPending.set(true);
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    List<RContainerSnapshot> next = provider.list();
                    Map<String, RContainerSnapshot> previous = new HashMap<>();
                    for (RContainerSnapshot item : containers.get())
                        previous.put(item.id(), item);
                    for (RContainerSnapshot item : next) {
                        RContainerSnapshot old = previous.get(item.id());
                        String state = item.state().toLowerCase(Locale.ROOT);
                        if (old != null && !old.state().equalsIgnoreCase(item.state())
                                && ("exited".equals(state) || "stopped".equals(state)))
                            eventLog.add(new EventLogBuffer.Event(Instant.now(), EventLogBuffer.Severity.WARM,
                                    "Container " + item.name() + " stopped"));
                        if (old != null && item.restartCount() > old.restartCount())
                            eventLog.add(new EventLogBuffer.Event(Instant.now(), EventLogBuffer.Severity.WARM,
                                    "Container " + item.name() + " restarted"));
                    }
                    containers.set(next);
                    syncIconsIfNeeded();
                    syncSelectedIndexFromId();
                    error.set(null);
                    lastSampleTime = Instant.now();
                    message.set(containers.get().size() + " containers • updated");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    error.set(message(e));
                    message.set("Docker unavailable");
                } catch (IOException e) {
                    error.set(message(e));
                    message.set("Docker unavailable");
                } finally {
                    loading.set(false);
                    if (refreshPending.compareAndSet(true, false))
                        refresh();
                }
            });
        } catch (RejectedExecutionException e) {
            loading.set(false);
            error.set(message(e));
        }
    }

    private void syncIconsIfNeeded() {
        if (!viewerPresence.hasActiveViewers())
            return;
        Executor executor = background.get();
        if (executor == null || !iconCache.needsSync(containers.get())
                || !syncingIcons.compareAndSet(false, true))
            return;
        try {
            executor.execute(() -> {
                try {
                    if (iconCache.sync(containers.get()))
                        invalidate();
                } finally {
                    syncingIcons.set(false);
                }
            });
        } catch (RejectedExecutionException e) {
            syncingIcons.set(false);
        }
    }

    private void requestAction(String action) {
        if (readOnly) {
            message.set("Read-only mode: container actions are disabled");
            invalidate();
            return;
        }
        RContainerSnapshot container = selectedContainer();
        if (container == null)
            return;
        pendingAction = action;
        message.set("Confirm " + action + " for " + container.name() + "? Press y / n");
    }

    private void executePendingAction() {
        if (readOnly) {
            pendingAction = null;
            message.set("Read-only mode: container actions are disabled");
            invalidate();
            return;
        }
        String action = pendingAction;
        RContainerSnapshot container = selectedContainer();
        pendingAction = null;
        if (action == null || container == null)
            return;
        Executor executor = background.get();
        if (executor == null)
            return;
        message.set(action + " in progress...");
        executor.execute(() -> {
            try {
                switch (action) {
                    case "start" -> provider.start(container.id());
                    case "stop" -> provider.stop(container.id());
                    case "restart" -> provider.restart(container.id());
                    default -> throw new IllegalArgumentException("Unsupported container action");
                }
                if ("stop".equals(action) || "start".equals(action)) {
                    boolean nowRunning = "start".equals(action);
                    String newState = nowRunning ? "running" : "exited";
                    String newStatus = nowRunning ? "Up" : "Exited";
                    List<RContainerSnapshot> updated = new ArrayList<>();
                    for (RContainerSnapshot item : containers.get()) {
                        if (container.id().equals(item.id())) {
                            updated.add(new RContainerSnapshot(
                                    item.id(), item.name(), item.image(), newState, newStatus,
                                    item.runningFor(), item.restartCount(), item.exitCode(),
                                    nowRunning ? item.cpuPercent() : null,
                                    nowRunning ? item.memoryUsage() : null,
                                    nowRunning ? item.memoryPercent() : null,
                                    nowRunning ? item.networkIo() : null,
                                    nowRunning ? item.blockIo() : null,
                                    nowRunning ? item.processCount() : null,
                                    item.icon()));
                        } else
                            updated.add(item);
                    }
                    containers.set(List.copyOf(updated));
                    syncSelectedIndexFromId();
                    invalidate();
                }
                message.set(action + " completed");
                if (details)
                    loadLogs();
                refresh();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                message.set("Docker action failed: " + message(e));
            } catch (IOException e) {
                message.set("Docker action failed: " + message(e));
            }
        });
    }

    private void loadLogs() {
        RContainerSnapshot container = selectedContainer();
        Executor executor = background.get();
        if (container == null || executor == null)
            return;
        message.set("Loading recent logs...");
        executor.execute(() -> {
            try {
                String fetched = provider.logs(container.id());
                logs.set(fetched);
                long errCount = fetched.lines().filter(ContainerRenderer::looksLikeError).count();
                message.set("Recent logs • " + errCount + " error/warning lines");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                message.set("Log read failed: " + message(e));
            } catch (IOException e) {
                message.set("Log read failed: " + message(e));
            }
        });
    }

    RContainerSnapshot selectedContainer() {
        List<RContainerSnapshot> current = filteredContainers();
        int index = selected.get();
        return index < 0 || index >= current.size() ? null : current.get(index);
    }

    String testMessage() {
        return message.get();
    }

    void testSetContainers(List<RContainerSnapshot> list) {
        this.containers.set(list);
        syncSelectedIndexFromId();
    }

    private void syncSelectedId() {
        RContainerSnapshot current = selectedContainer();
        selectedId.set(current == null ? null : current.id());
    }

    private void syncSelectedIndexFromId() {
        List<RContainerSnapshot> current = filteredContainers();
        if (current.isEmpty()) {
            selected.set(0);
            selectedId.set(null);
            return;
        }
        String targetId = selectedId.get();
        if (targetId != null) {
            for (int i = 0; i < current.size(); i++) {
                if (targetId.equals(current.get(i).id())) {
                    selected.set(i);
                    return;
                }
            }
        }
        int clamped = Math.max(0, Math.min(selected.get(), current.size() - 1));
        selected.set(clamped);
        selectedId.set(current.get(clamped).id());
    }

    @Override
    public void render(TextGraphics graphics, TerminalSize size) {
        lastRenderSize.set(size);
        List<RContainerSnapshot> filtered = filteredContainers();
        int clampedScroll = ContainerRenderer.clampScroll(
                size, filtered.size(), selected.get(), scrollRow.get());
        scrollRow.set(clampedScroll);
        ContainerViewState state = new ContainerViewState(
                containers.get(),
                filtered,
                selected.get(),
                clampedScroll,
                details,
                pendingAction,
                error.get(),
                message.get(),
                logs.get(),
                selectedLogLine.get(),
                lastSampleTime,
                filtering,
                filterQuery,
                readOnly,
                uiContext().touchMode());
        ContainerRenderer.render(graphics, size, state, iconCache);
    }

    private static String message(Exception exception) {
        return exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
    }
}
