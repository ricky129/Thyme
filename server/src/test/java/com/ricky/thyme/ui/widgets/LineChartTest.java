package com.ricky.thyme.ui.widgets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.screen.TerminalScreen;
import com.googlecode.lanterna.terminal.virtual.DefaultVirtualTerminal;
import com.ricky.thyme.ui.Theme;
import java.util.List;
import org.junit.jupiter.api.Test;

class LineChartTest {

    private static final int CHART_X = 5;
    private static final int CHART_Y = 1;
    private static final int CHART_W = 35;
    private static final int CHART_H = 10;

    @Test
    void braillePlotDrawsADotMatrixInsteadOfSolidBlocks() throws Exception {
        var terminal = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 12, terminal)) {
            LineChart.testDraw(screen.newTextGraphics(), 0, 0, 40, 12, "CPU", "%",
                    ramp(40), 100, Theme.cpuSeries(), -1, null, true);
            screen.refresh();

            int braille = 0;
            for (int row = CHART_Y; row < CHART_Y + CHART_H; row++) {
                for (int col = CHART_X; col < CHART_X + CHART_W; col++) {
                    char character = terminal[0].getCharacter(col, row).getCharacter();
                    if (character >= 0x2800 && character <= 0x28FF) {
                        braille++;
                    }
                    assertFalse(character == '█', "braille plot must not draw solid blocks");
                }
            }
            assertTrue(braille > 0, "braille plot should draw at least one dot cell");
        }
    }

    @Test
    void gradientBraillePlotStillDrawsDots() throws Exception {
        var terminal = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 12, terminal)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 12, "CPU", "%",
                    ramp(40), 100, Theme.cpuSeries(), Theme.cpuGradient(), -1, null, null, true);
            screen.refresh();
            int braille = 0;
            for (int row = CHART_Y; row < CHART_Y + CHART_H; row++) {
                for (int col = CHART_X; col < CHART_X + CHART_W; col++) {
                    char c = terminal[0].getCharacter(col, row).getCharacter();
                    if (c >= 0x2800 && c <= 0x28FF) {
                        braille++;
                    }
                }
            }
            assertTrue(braille > 0);
        }
    }

    @Test
    void blockFallbackStillDrawsSolidColumns() throws Exception {
        var terminal = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 12, terminal)) {
            LineChart.testDraw(screen.newTextGraphics(), 0, 0, 40, 12, "CPU", "%",
                    ramp(40), 100, Theme.cpuSeries(), -1, null, false);
            screen.refresh();

            boolean block = false;
            for (int row = CHART_Y; row < CHART_Y + CHART_H; row++) {
                for (int col = CHART_X; col < CHART_X + CHART_W; col++) {
                    block |= terminal[0].getCharacter(col, row).getCharacter() == '█';
                }
            }
            assertTrue(block, "block fallback should draw solid columns");
        }
    }

    @Test
    void zeroSeriesKeepsADottedBaseline() throws Exception {
        var terminal = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 12, terminal)) {
            double[] zeros = new double[40];
            LineChart.testDraw(screen.newTextGraphics(), 0, 0, 40, 12, "CPU", "%",
                    zeros, 100, Theme.cpuSeries(), -1, null, true);
            screen.refresh();

            int bottomRow = CHART_Y + CHART_H - 1;
            boolean baseline = false;
            for (int col = CHART_X; col < CHART_X + CHART_W; col++) {
                char character = terminal[0].getCharacter(col, bottomRow).getCharacter();
                baseline |= character >= 0x2800 && character <= 0x28FF;
            }
            assertTrue(baseline, "a zero series should still draw its baseline");
        }
    }

    @Test
    void crosshairLandsOnTheNewestBrailleColumn() throws Exception {
        var terminal = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 12, terminal)) {
            double[] samples = ramp(10);
            LineChart.testDraw(screen.newTextGraphics(), 0, 0, 40, 12, "CPU", "%",
                    samples, 100, Theme.cpuSeries(), samples.length - 1, null, true);
            screen.refresh();

            assertEquals('●',
                    terminal[0].getCharacter(CHART_X + CHART_W - 1, CHART_Y).getCharacter());
            assertEquals('┆',
                    terminal[0].getCharacter(CHART_X + CHART_W - 1, CHART_Y + 2).getCharacter());
        }
    }

    @Test
    void xAxisDrawsTimeLabelsBelowThePlot() throws Exception {
        var terminal = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 12, terminal)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 12, "CPU", "%",
                    ramp(40), 100, Theme.cpuSeries(), -1, null,
                    new String[]{"-15m", "-10m", "-5m", "now"}, true);
            screen.refresh();

            StringBuilder bottom = new StringBuilder();
            for (int col = 0; col < 40; col++) {
                bottom.append(terminal[0].getCharacter(col, 11).getCharacter());
            }
            String labels = bottom.toString();
            assertTrue(labels.contains("-15m"));
            assertTrue(labels.contains("now"));
        }
    }

    @Test
    void hiddenCursorDrawsNoCrosshairInMultiSeriesCharts() throws Exception {
        var terminal = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 12, terminal)) {
            double[] samples = ramp(20);
            LineChart.testDrawMulti(screen.newTextGraphics(), 0, 0, 40, 12, "RAM", "%",
                    List.of(new LineChart.Series("used", samples, Theme.memorySeries(), false),
                            new LineChart.Series("swap", samples, Theme.swapSeries(), true)),
                    100, -1, null, true);
            screen.refresh();

            for (int row = 0; row < 12; row++) {
                for (int col = 0; col < 40; col++) {
                    char character = terminal[0].getCharacter(col, row).getCharacter();
                    assertFalse(character == '┆' || character == '●',
                            "a hidden cursor must not draw a crosshair");
                }
            }
        }
    }

    @Test
    void drawCompactSupportsAxisAndAxislessCollageModes() throws Exception {
        var terminal = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 10, terminal)) {
            LineChart.drawCompact(screen.newTextGraphics(), 0, 0, 38, 8, "%",
                    ramp(40), 100, Theme.cpuSeries(),
                    new String[]{"-15m", "-10m", "-5m", "now"}, true);
            screen.refresh();
            StringBuilder row7 = new StringBuilder();
            for (int col = 0; col < 38; col++) {
                row7.append(terminal[0].getCharacter(col, 7).getCharacter());
            }
            assertTrue(row7.toString().contains("-15m"));
            assertTrue(row7.toString().contains("now"));
        }

        var miniTerminal = new DefaultVirtualTerminal[1];
        try (TerminalScreen miniScreen = screen(21, 2, miniTerminal)) {
            LineChart.drawCompact(miniScreen.newTextGraphics(), 0, 0, 21, 2, "%",
                    ramp(20), 100, Theme.cpuSeries(), null, true);
            miniScreen.refresh();
            int braille = 0;
            for (int row = 0; row < 2; row++) {
                for (int col = 0; col < 21; col++) {
                    char ch = miniTerminal[0].getCharacter(col, row).getCharacter();
                    if (ch >= 0x2800 && ch <= 0x28FF) {
                        braille++;
                    }
                }
            }
            assertTrue(braille > 0, "axisless compact chart should draw braille dots");
            assertEquals(42, LineChart.compactSampleCapacity(21, 2, true));
        }
    }

    @Test
    void drawCompactMultiDrawsBothSeriesWithAndWithoutAxes() throws Exception {
        var terminal = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 10, terminal)) {
            LineChart.drawCompactMulti(screen.newTextGraphics(), 0, 0, 38, 8, "M/s",
                    List.of(new LineChart.Series("rx", ramp(40), Theme.netRxSeries(), false),
                            new LineChart.Series("tx", ramp(40), Theme.netTxSeries(), true)),
                    100, new String[]{"-15m", "now"}, true);
            screen.refresh();
            StringBuilder row7 = new StringBuilder();
            for (int col = 0; col < 38; col++) {
                row7.append(terminal[0].getCharacter(col, 7).getCharacter());
            }
            assertTrue(row7.toString().contains("-15m"));
            assertTrue(row7.toString().contains("now"));
        }

        var mini = new DefaultVirtualTerminal[1];
        try (TerminalScreen miniScreen = screen(21, 2, mini)) {
            LineChart.drawCompactMulti(miniScreen.newTextGraphics(), 0, 0, 21, 2, "M/s",
                    List.of(new LineChart.Series("rx", ramp(20), Theme.netRxSeries(), false)),
                    100, null, true);
            miniScreen.refresh();
            int braille = 0;
            for (int row = 0; row < 2; row++) {
                for (int col = 0; col < 21; col++) {
                    char ch = mini[0].getCharacter(col, row).getCharacter();
                    if (ch >= 0x2800 && ch <= 0x28FF) {
                        braille++;
                    }
                }
            }
            assertTrue(braille > 0);
        }
    }

    private static TerminalScreen screen(int width, int height, DefaultVirtualTerminal[] terminal)
            throws Exception {
        terminal[0] = new DefaultVirtualTerminal(new TerminalSize(width, height));
        TerminalScreen screen = new TerminalScreen(terminal[0]);
        screen.startScreen();
        return screen;
    }

    private static double[] ramp(int length) {
        double[] samples = new double[length];
        for (int index = 0; index < length; index++) {
            samples[index] = index * 100.0 / Math.max(1, length - 1);
        }
        return samples;
    }
}
