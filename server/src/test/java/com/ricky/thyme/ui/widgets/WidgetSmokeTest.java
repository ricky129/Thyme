package com.ricky.thyme.ui.widgets;

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.screen.TerminalScreen;
import com.googlecode.lanterna.terminal.virtual.DefaultVirtualTerminal;
import com.ricky.thyme.ui.Theme;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WidgetSmokeTest {

    /** Creates a virtual terminal screen for testing at the given dimensions. */
    private static TerminalScreen makeScreen(int w, int h, DefaultVirtualTerminal[] termOut)
            throws Exception {
        termOut[0] = new DefaultVirtualTerminal(new TerminalSize(w, h));
        var screen = new TerminalScreen(termOut[0]);
        screen.startScreen();
        return screen;
    }

    // ── Gauge ────────────────────────────────────────────────────────────────

    @Test
    void gaugeDoesNotThrowNormal() throws Exception {
        var termOut = new DefaultVirtualTerminal[1];
        try (var screen = makeScreen(60, 3, termOut)) {
            assertDoesNotThrow(() -> Gauge.draw(
                    screen.newTextGraphics(), 0, 0, 60, "CPU", 42.0, "42%", Theme.primary()));
        }
    }

    @Test
    void gaugeNullValueShowsNa() throws Exception {
        var termOut = new DefaultVirtualTerminal[1];
        try (var screen = makeScreen(40, 3, termOut)) {
            assertDoesNotThrow(() -> Gauge.draw(
                    screen.newTextGraphics(), 0, 0, 40, "RAM", null, "n/a", Theme.inkMuted()));
        }
    }

    @Test
    void gaugeTooNarrowDoesNotThrow() throws Exception {
        var termOut = new DefaultVirtualTerminal[1];
        try (var screen = makeScreen(10, 2, termOut)) {
            assertDoesNotThrow(() -> Gauge.draw(
                    screen.newTextGraphics(), 0, 0, 3, "X", 50.0, "50%", Theme.warm()));
        }
    }

    // ── StatusPill ───────────────────────────────────────────────────────────

    @Test
    void statusPillDoesNotThrow() throws Exception {
        var termOut = new DefaultVirtualTerminal[1];
        try (var screen = makeScreen(20, 2, termOut)) {
            assertDoesNotThrow(() ->
                    StatusPill.draw(screen.newTextGraphics(), 0, 0, 20, Theme.good(), "good"));
        }
    }

    @Test
    void statusPillDotCharRendered() throws Exception {
        var termOut = new DefaultVirtualTerminal[1];
        try (var screen = makeScreen(20, 2, termOut)) {
            StatusPill.draw(screen.newTextGraphics(), 0, 0, 20, Theme.good(), "good");
            screen.refresh();
            assertEquals('●', termOut[0].getCharacter(0, 0).getCharacter());
        }
    }

    // ── Dock ─────────────────────────────────────────────────────────────────

    @Test
    void dockDoesNotThrow() throws Exception {
        var termOut = new DefaultVirtualTerminal[1];
        try (var screen = makeScreen(80, 2, termOut)) {
            String[] pages = {"Overview", "Storage", "Graphics", "Services", "Containers"};
            assertDoesNotThrow(() ->
                    Dock.draw(screen.newTextGraphics(), 0, 0, 80, pages, 0));
        }
    }

    @Test
    void dockHitTestMatchesRenderedPositions() {
        String[] pages = {"Home", "Containers"};
        assertEquals(0, Dock.hitTest(1, 34, 118, pages, 1, 34));
        assertEquals(0, Dock.hitTest(1, 34, 118, pages, 6, 34));
        assertEquals(-1, Dock.hitTest(1, 34, 118, pages, 7, 34));
        assertEquals(1, Dock.hitTest(1, 34, 118, pages, 9, 34));
        assertEquals(1, Dock.hitTest(1, 34, 118, pages, 20, 34));
        assertEquals(-1, Dock.hitTest(1, 34, 118, pages, 21, 34));
        assertEquals(-1, Dock.hitTest(1, 34, 118, pages, 2, 33));
    }

    // ── LineChart ────────────────────────────────────────────────────────────

    @Test
    void lineChartDoesNotThrowWithData() throws Exception {
        var termOut = new DefaultVirtualTerminal[1];
        try (var screen = makeScreen(80, 12, termOut)) {
            double[] samples = new double[60];
            for (int i = 0; i < 60; i++) samples[i] = i * 1.5;
            assertDoesNotThrow(() ->
                    LineChart.draw(screen.newTextGraphics(), 0, 0, 80, 12,
                            LineChart.ChartSpec.single(samples, Theme.primary())
                                    .title("CPU · 15M")
                                    .unit("%")
                                    .maxValue(100)
                                    .braille(false)
                                    .build()));
        }
    }

    @Test
    void lineChartDoesNotThrowEmpty() throws Exception {
        var termOut = new DefaultVirtualTerminal[1];
        try (var screen = makeScreen(60, 10, termOut)) {
            assertDoesNotThrow(() ->
                    LineChart.draw(screen.newTextGraphics(), 0, 0, 60, 10,
                            LineChart.ChartSpec.single(new double[]{}, Theme.secondary())
                                    .title("RAM · 1H")
                                    .unit("%")
                                    .maxValue(100)
                                    .braille(false)
                                    .build()));
        }
    }

    @Test
    void lineChartTooSmallDoesNotThrow() throws Exception {
        var termOut = new DefaultVirtualTerminal[1];
        try (var screen = makeScreen(10, 3, termOut)) {
            assertDoesNotThrow(() ->
                    LineChart.draw(screen.newTextGraphics(), 0, 0, 5, 3,
                            LineChart.ChartSpec.single(new double[]{50}, Theme.primary())
                                    .title("X")
                                    .unit("%")
                                    .maxValue(100)
                                    .braille(false)
                                    .build()));
        }
    }

    // ── Overlay ──────────────────────────────────────────────────────────────

    @Test
    void overlayDoesNotThrow() throws Exception {
        var termOut = new DefaultVirtualTerminal[1];
        try (var screen = makeScreen(80, 24, termOut)) {
            assertDoesNotThrow(() ->
                    Overlay.draw(screen.newTextGraphics(), 80, 24, 60, 16,
                            "CPU Detail",
                            List.of("Average: 42%", "Peak: 94%", "Current: 55%"),
                            0, "Esc close"));
        }
    }
}
