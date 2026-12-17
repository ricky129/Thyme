package com.ricky.thyme.ui;

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.input.CharacterPattern;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.MouseAction;
import com.googlecode.lanterna.input.MouseActionType;
import java.util.List;
import com.googlecode.lanterna.screen.Screen;
import com.googlecode.lanterna.screen.Screen.RefreshType;
import com.googlecode.lanterna.screen.TerminalScreen;
import com.googlecode.lanterna.terminal.virtual.DefaultVirtualTerminal;
import com.ricky.thyme.feature.telemetry.IViewerPresence;
import java.lang.reflect.Proxy;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShellTest {
    @Test
    void appliesPendingResizeBeforeReadingTerminalSize() {
        TerminalSize initialSize = new TerminalSize(80, 25);
        TerminalSize resizedSize = new TerminalSize(240, 60);
        AtomicBoolean resizeApplied = new AtomicBoolean();
        Screen screen = (Screen) Proxy.newProxyInstance(
                Screen.class.getClassLoader(),
                new Class<?>[] {Screen.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "doResizeIfNecessary" -> {
                        resizeApplied.set(true);
                        yield resizedSize;
                    }
                    case "getTerminalSize" -> resizeApplied.get() ? resizedSize : initialSize;
                    default -> throw new AssertionError("Unexpected screen method: " + method.getName());
                });

        assertEquals(resizedSize, Shell.currentTerminalSize(screen));
        assertTrue(resizeApplied.get());
    }

    @Test
    void rendersWithinTheResizedTerminalDimensions() throws IOException {
        var terminal = new DefaultVirtualTerminal(new TerminalSize(80, 25));
        try (Screen screen = new TerminalScreen(terminal)) {
            screen.startScreen();
            terminal.setTerminalSize(new TerminalSize(40, 12));

            TerminalSize size = Shell.currentTerminalSize(screen);
            screen.newTextGraphics().putString(size.getColumns() - 1, size.getRows() - 1, "X");
            screen.refresh(RefreshType.COMPLETE);

            assertEquals(new TerminalSize(40, 12), size);
            assertEquals('X', terminal.getCharacter(39, 11).getCharacter());
        }
    }

    @Test
    void togglesHelpOverlayWithQuestionMarkAndEsc() {
        Page page = new Page() {
            @Override
            public String title() { return "TestPage"; }
            @Override
            public void handleKey(com.googlecode.lanterna.input.KeyStroke key) {
                // no-op for test
            }
            @Override
            public void refresh() {
                // no-op for test
            }
            @Override
            public void render(com.googlecode.lanterna.graphics.TextGraphics graphics, TerminalSize size) {
                // no-op for test
            }
            @Override
            public List<String> helpLines() {
                return List.of("  t Test action");
            }
        };

        Shell shell = new Shell(page);
        assertFalse(shell.testIsHelpActive());

        // Press '?' opens help
        shell.testHandleKey(new com.googlecode.lanterna.input.KeyStroke('?', false, false), Runnable::run);
        assertTrue(shell.testIsHelpActive());

        // 'q' does not quit while help is active
        boolean stillRunning = shell.testHandleKey(new com.googlecode.lanterna.input.KeyStroke('q', false, false), Runnable::run);
        assertTrue(stillRunning);
        assertTrue(shell.testIsHelpActive());

        // Esc closes help
        shell.testHandleKey(new com.googlecode.lanterna.input.KeyStroke(com.googlecode.lanterna.input.KeyType.Escape), Runnable::run);
        assertFalse(shell.testIsHelpActive());

        // F1 opens help
        shell.testHandleKey(new com.googlecode.lanterna.input.KeyStroke(com.googlecode.lanterna.input.KeyType.F1), Runnable::run);
        assertTrue(shell.testIsHelpActive());

        // '?' closes help
        shell.testHandleKey(new com.googlecode.lanterna.input.KeyStroke('?', false, false), Runnable::run);
        assertFalse(shell.testIsHelpActive());

        // Left mouse click closes help too
        shell.testHandleKey(new com.googlecode.lanterna.input.KeyStroke('?', false, false), Runnable::run);
        assertTrue(shell.testIsHelpActive());
        shell.testHandleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1, new TerminalPosition(5, 5)),
                Runnable::run, new TerminalSize(80, 24));
        assertFalse(shell.testIsHelpActive());
    }

    @Test
    void clickingDockEntrySwitchesActivePage() {
        Page home = dummyPage("Home");
        Page containers = dummyPage("Containers");
        PageRegistry registry = new PageRegistry(List.of(
                new PageRegistry.Entry("overview", home),
                new PageRegistry.Entry("containers", containers)));
        Shell shell = new Shell(registry);
        TerminalSize size = new TerminalSize(120, 35);

        assertEquals("overview", registry.testActiveId());
        shell.testHandleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1, new TerminalPosition(10, 34)),
                Runnable::run, size);
        assertEquals("containers", registry.testActiveId());

        shell.testHandleKey(new MouseAction(MouseActionType.CLICK_DOWN, 1, new TerminalPosition(2, 34)),
                Runnable::run, size);
        assertEquals("overview", registry.testActiveId());
    }

    private static Page dummyPage(String title) {
        return new Page() {
            @Override
            public String title() {
                return title;
            }

            @Override
            public void handleKey(KeyStroke key) {
                // no-op for test
            }

            @Override
            public void refresh() {
                // no-op for test
            }

            @Override
            public void render(com.googlecode.lanterna.graphics.TextGraphics graphics, TerminalSize size) {
                // no-op for test
            }
        };
    }

    @Test
    void tCyclesThemeUnlessPageCapturesNavigation() {
        AtomicBoolean capture = new AtomicBoolean();
        Page page = new Page() {
            @Override
            public String title() { return "T"; }
            @Override
            public void handleKey(KeyStroke key) {
                // no-op for test
            }
            @Override
            public void refresh() {
                // no-op for test
            }
            @Override
            public void render(com.googlecode.lanterna.graphics.TextGraphics graphics, TerminalSize size) {
                // no-op for test
            }
            @Override
            public boolean capturesGlobalNavigation() { return capture.get(); }
        };
        Theme.Preset previous = Theme.preset();
        try {
            Theme.setPreset(Theme.Preset.WARM_EARTH);
            Shell shell = new Shell(page);
            shell.testHandleKey(new KeyStroke('t', false, false), Runnable::run);
            assertEquals(Theme.Preset.BOTANICAL_THYME, Theme.preset());
            capture.set(true);
            shell.testHandleKey(new KeyStroke('t', false, false), Runnable::run);
            assertEquals(Theme.Preset.BOTANICAL_THYME, Theme.preset());
        } finally {
            Theme.setPreset(previous);
        }
    }

    @Test
    void doesNotQuitOnRootWhenAllowQuitIsFalseAndOmitsQuitFromHelp() throws IOException {
        Page page = dummyPage("Home");
        Shell shell = new Shell(
                PageRegistry.of(page),
                new Shell.Options(false, IViewerPresence.ALWAYS_ACTIVE, () -> {
                    // no-op
                }));

        boolean stillRunning = shell.testHandleKey(new KeyStroke('q', false, false), Runnable::run);
        assertTrue(stillRunning);

        TerminalSize size = new TerminalSize(100, 30);
        var terminal = new DefaultVirtualTerminal(size);
        try (Screen screen = new TerminalScreen(terminal)) {
            screen.startScreen();
            shell.testDrawHelpOverlay(screen.newTextGraphics(), size);
            screen.refresh();
            StringBuilder text = new StringBuilder();
            for (int row = 0; row < size.getRows(); row++) {
                for (int col = 0; col < size.getColumns(); col++) {
                    text.append(terminal.getCharacter(col, row).getCharacter());
                }
                text.append('\n');
            }
            assertFalse(text.toString().contains("Quit application"));
        }
    }

    @Test
    void skipsRenderingWhenIdleAndTriggersCallbackOnViewerAttach() throws IOException {
        AtomicBoolean viewers = new AtomicBoolean(false);
        AtomicInteger attachCount = new AtomicInteger();
        AtomicInteger renderCount = new AtomicInteger();
        Page page = new Page() {
            @Override
            public String title() {
                return "Home";
            }

            @Override
            public void handleKey(KeyStroke key) {
                // no-op for test
            }

            @Override
            public void refresh() {
                // no-op for test
            }

            @Override
            public void render(com.googlecode.lanterna.graphics.TextGraphics graphics, TerminalSize size) {
                renderCount.incrementAndGet();
            }
        };

        Shell shell = new Shell(
                PageRegistry.of(page),
                new Shell.Options(false, viewers::get, executor -> attachCount.incrementAndGet()));

        TerminalSize size = new TerminalSize(80, 24);
        var terminal = new DefaultVirtualTerminal(size);
        try (Screen screen = new TerminalScreen(terminal)) {
            screen.startScreen();
            Shell.LoopState state = new Shell.LoopState(false);

            long idleSleep = shell.runIteration(screen, Runnable::run, state, 1_000L);
            assertEquals(Shell.IDLE_POLL_NANOS, idleSleep);
            assertEquals(0, renderCount.get());
            assertEquals(0, attachCount.get());

            viewers.set(true);
            long activeSleep = shell.runIteration(screen, Runnable::run, state, 2_000L);
            assertEquals(Shell.ACTIVE_POLL_NANOS, activeSleep);
            assertEquals(1, attachCount.get());
            assertEquals(1, renderCount.get());

            long secondActiveSleep = shell.runIteration(screen, Runnable::run, state, 3_000L);
            assertEquals(Shell.ACTIVE_POLL_NANOS, secondActiveSleep);
            assertEquals(1, attachCount.get());
            assertEquals(1, renderCount.get());
        }
    }

    @Test
    void parseSttySizeParsesValidDimensionsAndRejectsInvalidInput() {
        assertEquals(new TerminalSize(160, 48), Shell.parseSttySize("48 160\n"));
        assertEquals(new TerminalSize(80, 24), Shell.parseSttySize("  24   80  "));
        assertNull(Shell.parseSttySize("0 80"));
        assertNull(Shell.parseSttySize("24 0"));
        assertNull(Shell.parseSttySize(""));
        assertNull(Shell.parseSttySize(null));
        assertNull(Shell.parseSttySize("invalid"));
    }

    @Test
    void uiContextDefaultsToNonTouchAndPropagatesThroughShellOptions() {
        assertFalse(UiContext.DEFAULT.touchMode());
        List<String> emitted = new java.util.ArrayList<>();
        UiContext touch = UiContext.touch(emitted::add);
        assertTrue(touch.touchMode());
        touch.emitControl("\u001b]99;filter\u0007");
        assertEquals(List.of("\u001b]99;filter\u0007"), emitted);

        Shell.Options opts = new Shell.Options(true, null, (java.util.function.Consumer<java.util.concurrent.Executor>) null, touch);
        assertTrue(opts.uiContext().touchMode());
    }

    @Test
    void sgrMousePatternDecodesHighColumnClicks() {
        Shell.SgrMouseCharacterPattern pattern = new Shell.SgrMouseCharacterPattern();
        List<Character> downSeq = "\u001b[<0;115;6M".chars().mapToObj(c -> (char) c).toList();
        CharacterPattern.Matching downMatch = pattern.match(downSeq);
        assertTrue(downMatch != null && downMatch.fullMatch instanceof MouseAction);
        MouseAction down = (MouseAction) downMatch.fullMatch;
        assertEquals(MouseActionType.CLICK_DOWN, down.getActionType());
        assertEquals(1, down.getButton());
        assertEquals(new TerminalPosition(114, 5), down.getPosition());

        List<Character> upSeq = "\u001b[<0;115;6m".chars().mapToObj(c -> (char) c).toList();
        CharacterPattern.Matching upMatch = pattern.match(upSeq);
        assertTrue(upMatch != null && upMatch.fullMatch instanceof MouseAction);
        MouseAction up = (MouseAction) upMatch.fullMatch;
        assertEquals(MouseActionType.CLICK_RELEASE, up.getActionType());
        assertEquals(new TerminalPosition(114, 5), up.getPosition());

        List<Character> partial = "\u001b[<0;115".chars().mapToObj(c -> (char) c).toList();
        assertEquals(CharacterPattern.Matching.NOT_YET, pattern.match(partial));
    }
}
