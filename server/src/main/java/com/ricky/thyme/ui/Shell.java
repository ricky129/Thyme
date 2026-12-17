package com.ricky.thyme.ui;

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.graphics.TextGraphics;
import com.googlecode.lanterna.input.CharacterPattern;
import com.googlecode.lanterna.input.KeyDecodingProfile;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import com.googlecode.lanterna.input.MouseAction;
import com.googlecode.lanterna.input.MouseActionType;
import com.googlecode.lanterna.screen.Screen;
import com.googlecode.lanterna.screen.TerminalScreen;
import com.googlecode.lanterna.terminal.DefaultTerminalFactory;
import com.googlecode.lanterna.terminal.MouseCaptureMode;
import com.googlecode.lanterna.terminal.Terminal;
import com.googlecode.lanterna.terminal.ansi.UnixLikeTerminal;
import com.googlecode.lanterna.terminal.ansi.UnixTerminal;
import com.ricky.thyme.feature.telemetry.IViewerPresence;
import com.ricky.thyme.ui.widgets.Dock;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;

public final class Shell {
    static final long ACTIVE_POLL_NANOS = 30_000_000L;
    static final long IDLE_POLL_NANOS = 250_000_000L;
    private static final long MAX_RENDER_DELAY_NANOS = 1_000_000_000L;

    public record Options(
            boolean allowQuit,
            IViewerPresence viewerPresence,
            Consumer<Executor> onViewerAttach,
            UiContext uiContext) {
        public static final Options DEFAULT = new Options(true, IViewerPresence.ALWAYS_ACTIVE, executor -> {
            // no-op
        }, UiContext.DEFAULT);

        public Options {
            viewerPresence = viewerPresence == null ? IViewerPresence.ALWAYS_ACTIVE : viewerPresence;
            onViewerAttach = onViewerAttach == null ? executor -> {
                // no-op
            } : onViewerAttach;
            uiContext = uiContext == null ? UiContext.DEFAULT : uiContext;
        }

        public Options(boolean allowQuit, IViewerPresence viewerPresence, Consumer<Executor> onViewerAttach) {
            this(allowQuit, viewerPresence, onViewerAttach, UiContext.DEFAULT);
        }

        public Options(boolean allowQuit, IViewerPresence viewerPresence, Runnable onViewerAttach) {
            this(allowQuit, viewerPresence, onViewerAttach == null ? null : executor -> onViewerAttach.run(),
                    UiContext.DEFAULT);
        }
    }

    static final class LoopState {
        long nextPeriodicRender;
        TerminalSize lastSize;
        boolean running = true;
        boolean hadViewers;

        LoopState(boolean hadViewers) {
            this.hadViewers = hadViewers;
        }
    }

    private final PageRegistry registry;
    private final Options options;
    private final AtomicBoolean helpActive = new AtomicBoolean(false);
    private TerminalSize lastTerminalSize;

    public Shell(Page page) {
        this(PageRegistry.of(page));
    }

    public Shell(Page dashboard, Page containers) {
        this(new PageRegistry(List.of(
                new PageRegistry.Entry("overview", dashboard),
                new PageRegistry.Entry("containers", containers))));
    }

    public Shell(PageRegistry registry) {
        this(registry, Options.DEFAULT);
    }

    public Shell(PageRegistry registry, Options options) {
        if (registry == null)
            throw new IllegalArgumentException("the shell requires a page registry");
        this.registry = registry;
        this.options = options == null ? Options.DEFAULT : options;
        for (PageRegistry.Entry entry : registry.entries()) {
            entry.page().setUiContext(this.options.uiContext());
        }
    }

    public void run() throws IOException {
        try (var background = Executors.newVirtualThreadPerTaskExecutor();
                Screen screen = new TerminalScreen(createTerminal())) {
            screen.startScreen();
            screen.setCursorPosition(null);
            registry.active().onShow(background);
            LoopState state = new LoopState(options.viewerPresence().hasActiveViewers());
            try {
                while (state.running) {
                    long sleepNanos = runIteration(screen, background, state, System.nanoTime());
                    if (state.running && sleepNanos > 0L)
                        LockSupport.parkNanos(sleepNanos);

                    if (Thread.currentThread().isInterrupted())
                        state.running = false;
                }
            } finally {
                registry.active().onHide();
                registry.close();
                screen.stopScreen();
            }
        }
    }

    long runIteration(Screen screen, Executor background, LoopState state, long now) throws IOException {
        boolean activeViewers = options.viewerPresence().hasActiveViewers();
        if (!activeViewers) {
            state.hadViewers = false;
            return IDLE_POLL_NANOS;
        }
        if (!state.hadViewers) {
            state.hadViewers = true;
            registry.active().invalidate();
            options.onViewerAttach().accept(background);
        }

        KeyStroke key = screen.pollInput();
        if (key != null)
            state.running = handleKey(key, background);
        if (!state.running)
            return 0L;

        TerminalSize terminalSize = currentTerminalSize(screen);
        lastTerminalSize = terminalSize;
        boolean resized = !terminalSize.equals(state.lastSize);
        if (resized)
            state.lastSize = terminalSize;
        boolean dirty = registry.active().consumeDirty();
        if (resized || dirty || now >= state.nextPeriodicRender) {
            TextGraphics g = screen.newTextGraphics();
            registry.active().render(g, terminalSize);
            if (helpActive.get())
                drawHelpOverlay(g, terminalSize);
            screen.refresh();
            state.nextPeriodicRender = now + MAX_RENDER_DELAY_NANOS;
        }
        return ACTIVE_POLL_NANOS;
    }

    private boolean handleKey(KeyStroke key, Executor background) {
        if (helpActive.get()) {
            if (key instanceof MouseAction mouse) {
                if (mouse.isMouseDown() && mouse.getButton() == 1) {
                    helpActive.set(false);
                    registry.active().invalidate();
                }
                return true;
            }
            if (key.getKeyType() == KeyType.Escape
                    || key.getKeyType() == KeyType.F1
                    || (key.getKeyType() == KeyType.Character && key.getCharacter() != null && key.getCharacter() == '?')) {
                helpActive.set(false);
                registry.active().invalidate();
            }
            return true;
        }

        if (isHelpKey(key) && !registry.active().capturesGlobalNavigation()) {
            helpActive.set(true);
            registry.active().invalidate();
            return true;
        }

        Page previous = registry.active();
        if (key instanceof MouseAction mouse) {
            if (mouse.isMouseDown() && mouse.getButton() == 1
                    && !options.uiContext().touchMode()
                    && !registry.active().capturesGlobalNavigation()
                    && lastTerminalSize != null
                    && mouse.getPosition() != null
                    && mouse.getPosition().getRow() == lastTerminalSize.getRows() - 1) {
                int clickedPage = Dock.hitTest(
                        1,
                        lastTerminalSize.getRows() - 1,
                        lastTerminalSize.getColumns() - 2,
                        dockLabels(),
                        mouse.getPosition().getColumn(),
                        mouse.getPosition().getRow());
                if (clickedPage >= 0 && registry.select(clickedPage)) {
                    switchToSelected(background, previous);
                    return true;
                }
            }
            registry.active().handleKey(key);
            registry.active().invalidate();
            return true;
        }

        if (key.getKeyType() == KeyType.Character && key.getCharacter() != null
                && (key.getCharacter() == 'q' || key.getCharacter() == 'Q')) {
            if (registry.isRoot())
                return !options.allowQuit();
            returnToRoot(background, previous);
            return true;
        }
        if (key.getKeyType() == KeyType.Character && key.getCharacter() != null
                && (key.getCharacter() == 't' || key.getCharacter() == 'T')
                && !registry.active().capturesGlobalNavigation()) {
            Theme.nextPreset();
            registry.active().invalidate();
            return true;
        }
        if (key.getKeyType() == KeyType.Escape && !registry.isRoot()
                && !registry.active().capturesGlobalNavigation()) {
            returnToRoot(background, previous);
            return true;
        }
        if (!registry.active().capturesGlobalNavigation() && registry.handleNavigation(key)) {
            switchToSelected(background, previous);
            return true;
        }
        registry.active().handleKey(key);
        registry.active().invalidate();
        return true;
    }

    private String[] dockLabels() {
        List<PageRegistry.Entry> entries = registry.entries();
        String[] labels = new String[entries.size()];
        for (int index = 0; index < entries.size(); index++) {
            PageRegistry.Entry entry = entries.get(index);
            if ("overview".equals(entry.id()))
                labels[index] = "Home";
            else if ("containers".equals(entry.id()))
                labels[index] = "Containers";
            else
                labels[index] = entry.page().title();
        }
        return labels;
    }

    private void returnToRoot(Executor background, Page previous) {
        if (registry.returnToRoot())
            switchToSelected(background, previous);
    }

    private void switchToSelected(Executor background, Page previous) {
        previous.onHide();
        Page page = registry.active();
        page.onShow(background);
        page.invalidate();
    }

    private static boolean isHelpKey(KeyStroke key) {
        return key.getKeyType() == KeyType.F1
                || key.getKeyType() == KeyType.Character && key.getCharacter() != null
                && key.getCharacter() == '?';
    }

    private void drawHelpOverlay(TextGraphics g, TerminalSize size) {
        int termW = size.getColumns();
        int termH = size.getRows();
        List<String> lines = new ArrayList<>();
        lines.add("Global Navigation:");
        lines.add("  1..2          Switch view (Overview, Containers)");
        lines.add("  Tab           Cycle next view");
        lines.add("  t             Cycle color theme (Warm Earth / Botanical / Quiet)");
        if (options.allowQuit())
            lines.add("  q             Quit application (from root view)");
        lines.add("  ? / F1        Toggle this help overlay");
        lines.add("  Esc           Close overlay / return to root view");
        lines.add("");
        lines.add(registry.active().title() + " Shortcuts:");
        List<String> contextual = registry.active().helpLines();
        if (contextual.isEmpty())
            lines.add("  No page-specific shortcuts.");
        else
            lines.addAll(contextual);

        int maxW = Math.min(68, termW - 4);
        int maxH = Math.min(lines.size() + 4, termH - 2);
        com.ricky.thyme.ui.widgets.Overlay.draw(
                g, termW, termH, maxW, maxH,
                "Help · " + registry.active().title(),
                lines, 0, "Esc / ? close");
    }

    void testDrawHelpOverlay(TextGraphics g, TerminalSize size) {
        drawHelpOverlay(g, size);
    }

    boolean testIsHelpActive() {
        return helpActive.get();
    }

    boolean testHandleKey(KeyStroke key, Executor background) {
        return handleKey(key, background);
    }

    boolean testHandleKey(KeyStroke key, Executor background, TerminalSize size) {
        lastTerminalSize = size;
        return handleKey(key, background);
    }

    static TerminalSize currentTerminalSize(Screen screen) {
        screen.doResizeIfNecessary();
        return screen.getTerminalSize();
    }

    private static Terminal createTerminal() throws IOException {
        try {
            UnixTerminal terminal = new UnixTerminal(
                    System.in,
                    System.out,
                    StandardCharsets.UTF_8,
                    UnixLikeTerminal.CtrlCBehaviour.CTRL_C_KILLS_APPLICATION) {
                @Override
                protected KeyDecodingProfile getDefaultKeyDecodingProfile() {
                    KeyDecodingProfile base = super.getDefaultKeyDecodingProfile();
                    List<CharacterPattern> patterns = new ArrayList<>();
                    patterns.add(new SgrMouseCharacterPattern());
                    patterns.addAll(base.getPatterns());
                    return () -> patterns;
                }

                @Override
                public void enterPrivateMode() throws IOException {
                    super.enterPrivateMode();
                    System.out.write("\u001b[?1006h".getBytes(StandardCharsets.US_ASCII));
                    System.out.flush();
                }

                @Override
                public void exitPrivateMode() throws IOException {
                    System.out.write("\u001b[?1006l".getBytes(StandardCharsets.US_ASCII));
                    System.out.flush();
                    super.exitPrivateMode();
                }

                @Override
                protected TerminalSize findTerminalSize() throws IOException {
                    try {
                        TerminalSize sttySize = parseSttySize(runSTTYCommand("size"));
                        if (sttySize != null)
                            return sttySize;
                    } catch (IOException ignored) {
                        // Fall back to Lanterna's ANSI CPR size query when stty size is unavailable.
                    }
                    return super.findTerminalSize();
                }
            };
            terminal.setMouseCaptureMode(MouseCaptureMode.CLICK_RELEASE);
            return terminal;
        } catch (IOException ignored) {
            // Non-TTY or headless environment: fall back to DefaultTerminalFactory.
            return new DefaultTerminalFactory()
                    .setMouseCaptureMode(MouseCaptureMode.CLICK_RELEASE)
                    .createTerminal();
        }
    }

    static TerminalSize parseSttySize(String output) {
        if (output == null || output.isBlank())
            return null;
        String[] parts = output.trim().split("\\s+");
        if (parts.length < 2)
            return null;
        try {
            int rows = Integer.parseInt(parts[0]);
            int cols = Integer.parseInt(parts[1]);
            return rows > 0 && cols > 0 ? new TerminalSize(cols, rows) : null;
        } catch (NumberFormatException ignored) {
            // Unparseable stty output: caller falls back to ANSI CPR.
            return null;
        }
    }

    static final class SgrMouseCharacterPattern implements CharacterPattern {
        private static final int MAX_SEQUENCE_LENGTH = 32;

        @Override
        public Matching match(List<Character> seq) {
            int size = seq.size();
            if (size == 0 || size > MAX_SEQUENCE_LENGTH)
                return null;
            if (seq.get(0) != '\u001b')
                return null;
            if (size == 1)
                return Matching.NOT_YET;
            if (seq.get(1) != '[')
                return null;
            if (size == 2)
                return Matching.NOT_YET;
            if (seq.get(2) != '<')
                return null;
            if (size == 3)
                return Matching.NOT_YET;

            char last = seq.get(size - 1);
            if (last != 'M' && last != 'm') {
                for (int i = 3; i < size; i++) {
                    char ch = seq.get(i);
                    if ((ch < '0' || ch > '9') && ch != ';')
                        return null;
                }
                return Matching.NOT_YET;
            }

            StringBuilder body = new StringBuilder(size - 4);
            for (int i = 3; i < size - 1; i++)
                body.append(seq.get(i));
            String[] parts = body.toString().split(";", -1);
            if (parts.length != 3)
                return null;
            try {
                int cb = Integer.parseInt(parts[0]);
                int cx = Integer.parseInt(parts[1]);
                int cy = Integer.parseInt(parts[2]);
                if (cx < 1 || cy < 1)
                    return null;
                int button = (cb & 3) + 1;
                MouseActionType type;
                if ((cb & 64) != 0) {
                    if ((cb & 3) == 0) {
                        type = MouseActionType.SCROLL_UP;
                        button = 4;
                    } else {
                        type = MouseActionType.SCROLL_DOWN;
                        button = 5;
                    }
                } else if (last == 'm') {
                    type = MouseActionType.CLICK_RELEASE;
                } else if ((cb & 32) != 0) {
                    type = (cb & 3) == 3 ? MouseActionType.MOVE : MouseActionType.DRAG;
                    if ((cb & 3) == 3)
                        button = 0;
                } else if ((cb & 3) == 3) {
                    type = MouseActionType.CLICK_RELEASE;
                    button = 0;
                } else {
                    type = MouseActionType.CLICK_DOWN;
                }
                return new Matching(new MouseAction(type, button, new TerminalPosition(cx - 1, cy - 1)));
            } catch (NumberFormatException ignored) {
                // Malformed SGR mouse numbers: ignore sequence.
                return null;
            }
        }
    }
}
