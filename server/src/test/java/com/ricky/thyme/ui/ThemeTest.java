package com.ricky.thyme.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ThemeTest {

    @Test
    void sanitizeStripsAnsiAndControlCharacters() {
        assertEquals("hello world", Theme.sanitize("\u001b[31mhello \u001b[0mworld"));
        assertEquals("tab    space", Theme.sanitize("tab\tspace"));
        assertEquals("clean", Theme.sanitize("\u001b[1;32mclean\u0000\u0007"));
    }

    // ── clipToWidth ──────────────────────────────────────────────────────────

    @Test
    void clipToWidthNoTruncationNeeded() {
        assertEquals("hello", Theme.clipToWidth("hello", 10));
    }

    @Test
    void clipToWidthExactFit() {
        assertEquals("hello", Theme.clipToWidth("hello", 5));
    }

    @Test
    void clipToWidthTruncatesWithEllipsis() {
        String result = Theme.clipToWidth("hello world", 8);
        assertEquals(8, result.codePointCount(0, result.length()),
                "clipped string must fit in maxWidth code-points");
        assertTrue(result.endsWith("…"), "truncated string must end with ellipsis");
    }

    @Test
    void clipToWidthWidthOne() {
        String result = Theme.clipToWidth("abcde", 1);
        assertEquals(1, result.codePointCount(0, result.length()));
        assertEquals("a", result);
    }

    @Test
    void clipToWidthZeroReturnsEmpty() {
        assertEquals("", Theme.clipToWidth("hello", 0));
    }

    @Test
    void clipToWidthNull() {
        assertEquals("", Theme.clipToWidth(null, 10));
    }

    // ── utilizationColor ────────────────────────────────────────────────────

    @Test
    void utilizationColorNull() {
        assertEquals(Theme.inkMuted(), Theme.utilizationColor(null));
    }

    @Test
    void utilizationColorNormal() {
        assertEquals(Theme.good(), Theme.utilizationColor(50.0));
    }

    @Test
    void utilizationColorWarning() {
        assertEquals(Theme.warm(), Theme.utilizationColor(80.0));
        assertEquals(Theme.warm(), Theme.utilizationColor(94.9));
    }

    @Test
    void utilizationColorCritical() {
        assertEquals(Theme.critical(), Theme.utilizationColor(95.0));
        assertEquals(Theme.critical(), Theme.utilizationColor(100.0));
    }

    // ── filesystemColor ──────────────────────────────────────────────────────

    @Test
    void filesystemColorWarn() {
        assertEquals(Theme.warm(), Theme.testFilesystemColor(85.0));
        assertEquals(Theme.warm(), Theme.testFilesystemColor(94.9));
    }

    @Test
    void filesystemColorCritical() {
        assertEquals(Theme.critical(), Theme.testFilesystemColor(95.0));
    }

    @Test
    void filesystemColorNormal() {
        assertEquals(Theme.good(), Theme.testFilesystemColor(50.0));
    }

    // ── temperatureColor ─────────────────────────────────────────────────────

    @Test
    void temperatureColorWarn() {
        assertEquals(Theme.warm(), Theme.temperatureColor(80.0));
    }

    @Test
    void temperatureColorCritical() {
        assertEquals(Theme.critical(), Theme.temperatureColor(90.0));
    }

    @Test
    void temperatureColorNormal() {
        assertEquals(Theme.good(), Theme.temperatureColor(60.0));
    }

    // ── drawPanel (smoke test via VirtualTerminal) ───────────────────────────

    @Test
    void drawPanelPopulatesCorners() {
        var terminal = new com.googlecode.lanterna.terminal.virtual.DefaultVirtualTerminal(
                new com.googlecode.lanterna.TerminalSize(20, 6));
        try (var screen = new com.googlecode.lanterna.screen.TerminalScreen(terminal)) {
            screen.startScreen();
            var g = screen.newTextGraphics();
            Theme.drawPanel(g, 0, 0, 20, 6, Theme.hairline());
            screen.refresh();
            assertEquals(Theme.TL, terminal.getCharacter(0, 0).getCharacter());
            assertEquals(Theme.TR, terminal.getCharacter(19, 0).getCharacter());
            assertEquals(Theme.BL, terminal.getCharacter(0, 5).getCharacter());
            assertEquals(Theme.BR, terminal.getCharacter(19, 5).getCharacter());
        } catch (Exception e) {
            fail("drawPanel threw: " + e);
        }
    }

    @Test
    void drawPanelTooSmallDoesNotThrow() {
        var terminal = new com.googlecode.lanterna.terminal.virtual.DefaultVirtualTerminal(
                new com.googlecode.lanterna.TerminalSize(10, 5));
        try (var screen = new com.googlecode.lanterna.screen.TerminalScreen(terminal)) {
            screen.startScreen();
            var g = screen.newTextGraphics();
            assertDoesNotThrow(() -> Theme.drawPanel(g, 0, 0, 1, 1, Theme.hairline()));
        } catch (Exception e) {
            fail("setup threw: " + e);
        }
    }

    // ── presets & gradients ──────────────────────────────────────────────────

    @Test
    void presetParseAndCycle() {
        assertEquals(Theme.Preset.WARM_EARTH, Theme.Preset.parse(null));
        assertEquals(Theme.Preset.WARM_EARTH, Theme.Preset.parse("nonsense"));
        assertEquals(Theme.Preset.BOTANICAL_THYME, Theme.Preset.parse("Thyme"));
        assertEquals(Theme.Preset.QUIET_INSTRUMENT, Theme.Preset.parse("mono"));
        assertEquals(Theme.Preset.BOTANICAL_THYME, Theme.Preset.WARM_EARTH.next());
        assertEquals(Theme.Preset.WARM_EARTH, Theme.Preset.QUIET_INSTRUMENT.next());
    }

    @Test
    void setPresetChangesRolesButKeepsTransparentBackground() {
        Theme.Preset previous = Theme.preset();
        try {
            Theme.setPreset(Theme.Preset.WARM_EARTH);
            var warmInk = Theme.ink();
            Theme.setPreset(Theme.Preset.QUIET_INSTRUMENT);
            assertEquals(Theme.Preset.QUIET_INSTRUMENT, Theme.preset());
            assertEquals(com.googlecode.lanterna.TextColor.ANSI.DEFAULT, Theme.page());
            assertEquals(com.googlecode.lanterna.TextColor.ANSI.DEFAULT, Theme.surface());
            assertNotNull(warmInk);
        } finally {
            Theme.setPreset(previous);
        }
    }

    @Test
    void gradientInterpolatesAndFallsBack() {
        var gradient = new Theme.Gradient(new Theme.Rgb(0, 0, 0), new Theme.Rgb(100, 100, 100),
                new Theme.Rgb(200, 200, 200),
                com.googlecode.lanterna.TextColor.ANSI.GREEN,
                com.googlecode.lanterna.TextColor.ANSI.YELLOW,
                com.googlecode.lanterna.TextColor.ANSI.RED);
        assertEquals(new com.googlecode.lanterna.TextColor.RGB(0, 0, 0),
                Theme.testGradientColor(gradient, -1, true, false, false));
        assertEquals(new com.googlecode.lanterna.TextColor.RGB(50, 50, 50),
                Theme.testGradientColor(gradient, 0.25, true, false, false));
        assertEquals(new com.googlecode.lanterna.TextColor.RGB(200, 200, 200),
                Theme.testGradientColor(gradient, 2, true, false, false));
        assertTrue(Theme.testGradientColor(gradient, 0.5, false, true, false)
                instanceof com.googlecode.lanterna.TextColor.Indexed);
        assertEquals(com.googlecode.lanterna.TextColor.ANSI.GREEN,
                Theme.testGradientColor(gradient, 0.1, false, false, false));
        assertEquals(com.googlecode.lanterna.TextColor.ANSI.RED,
                Theme.testGradientColor(gradient, 0.9, false, false, false));
        assertEquals(com.googlecode.lanterna.TextColor.ANSI.DEFAULT,
                Theme.testGradientColor(gradient, 0.5, true, false, true));
    }

    @Test
    void blendReturnsNonNullColorForOverlappedSeries() {
        var blended = Theme.blend(Theme.netRxSeries(), Theme.netTxSeries());
        assertNotNull(blended);
        assertNotNull(Theme.blend(null, Theme.netTxSeries()));
        assertNotNull(Theme.blend(Theme.netRxSeries(), null));
    }

    @Test
    void gridlineIsNonNullAcrossAllPresets() {
        Theme.Preset previous = Theme.preset();
        try {
            for (Theme.Preset preset : Theme.Preset.values()) {
                Theme.setPreset(preset);
                assertNotNull(Theme.gridline(), "gridline must be defined for " + preset);
            }
        } finally {
            Theme.setPreset(previous);
        }
    }
}
