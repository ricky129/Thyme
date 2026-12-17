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
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 12,
                    LineChart.ChartSpec.single(ramp(40), Theme.cpuSeries())
                            .title("CPU").unit("%").maxValue(100).braille(true).build());
            screen.refresh();

            int braille = 0;
            for (int row = CHART_Y; row < CHART_Y + CHART_H; row++) {
                for (int col = CHART_X; col < CHART_X + CHART_W; col++) {
                    char character = terminal[0].getCharacter(col, row).getCharacter();
                    if (character >= 0x2800 && character <= 0x28FF)
                        braille++;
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
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 12,
                    LineChart.ChartSpec.single(ramp(40), Theme.cpuSeries(), Theme.cpuGradient())
                            .title("CPU").unit("%").maxValue(100).braille(true).build());
            screen.refresh();
            int braille = 0;
            for (int row = CHART_Y; row < CHART_Y + CHART_H; row++) {
                for (int col = CHART_X; col < CHART_X + CHART_W; col++) {
                    char c = terminal[0].getCharacter(col, row).getCharacter();
                    if (c >= 0x2800 && c <= 0x28FF)
                        braille++;
                }
            }
            assertTrue(braille > 0);
        }
    }

    @Test
    void blockFallbackStillDrawsSolidColumns() throws Exception {
        var terminal = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 12, terminal)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 12,
                    LineChart.ChartSpec.single(ramp(40), Theme.cpuSeries())
                            .title("CPU").unit("%").maxValue(100).braille(false).build());
            screen.refresh();

            boolean block = false;
            for (int row = CHART_Y; row < CHART_Y + CHART_H; row++) {
                for (int col = CHART_X; col < CHART_X + CHART_W; col++)
                    block |= terminal[0].getCharacter(col, row).getCharacter() == '█';
            }
            assertTrue(block, "block fallback should draw solid columns");
        }
    }

    @Test
    void zeroSeriesKeepsADottedBaseline() throws Exception {
        var terminal = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 12, terminal)) {
            double[] zeros = new double[40];
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 12,
                    LineChart.ChartSpec.single(zeros, Theme.cpuSeries())
                            .title("CPU").unit("%").maxValue(100).braille(true).build());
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
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 12,
                    LineChart.ChartSpec.single(samples, Theme.cpuSeries())
                            .title("CPU").unit("%").maxValue(100)
                            .cursor(samples.length - 1).braille(true).build());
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
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 12,
                    LineChart.ChartSpec.single(ramp(40), Theme.cpuSeries())
                            .title("CPU").unit("%").maxValue(100)
                            .xLabels(new String[]{"-15m", "-10m", "-5m", "now"}).braille(true).build());
            screen.refresh();

            StringBuilder bottom = new StringBuilder();
            for (int col = 0; col < 40; col++)
                bottom.append(terminal[0].getCharacter(col, 11).getCharacter());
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
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 12,
                    LineChart.ChartSpec.multi(List.of(
                                    new LineChart.Series("used", samples, Theme.memorySeries(), false),
                                    new LineChart.Series("swap", samples, Theme.swapSeries(), true)))
                            .title("RAM").unit("%").maxValue(100).cursor(-1).braille(true).build());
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
            LineChart.draw(screen.newTextGraphics(), 0, 0, 38, 8,
                    LineChart.ChartSpec.single(ramp(40), Theme.cpuSeries())
                            .compact().unit("%").maxValue(100)
                            .xLabels(new String[]{"-15m", "-10m", "-5m", "now"}).braille(true).build());
            screen.refresh();
            StringBuilder row7 = new StringBuilder();
            for (int col = 0; col < 38; col++)
                row7.append(terminal[0].getCharacter(col, 7).getCharacter());
            assertTrue(row7.toString().contains("-15m"));
            assertTrue(row7.toString().contains("now"));
        }

        var miniTerminal = new DefaultVirtualTerminal[1];
        try (TerminalScreen miniScreen = screen(21, 2, miniTerminal)) {
            LineChart.draw(miniScreen.newTextGraphics(), 0, 0, 21, 2,
                    LineChart.ChartSpec.single(ramp(20), Theme.cpuSeries())
                            .compact().unit("%").maxValue(100).braille(true).build());
            miniScreen.refresh();
            int braille = 0;
            for (int row = 0; row < 2; row++) {
                for (int col = 0; col < 21; col++) {
                    char ch = miniTerminal[0].getCharacter(col, row).getCharacter();
                    if (ch >= 0x2800 && ch <= 0x28FF)
                        braille++;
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
            LineChart.draw(screen.newTextGraphics(), 0, 0, 38, 8,
                    LineChart.ChartSpec.multi(List.of(
                                    new LineChart.Series("rx", ramp(40), Theme.netRxSeries(), false),
                                    new LineChart.Series("tx", ramp(40), Theme.netTxSeries(), true)))
                            .compact().unit("M/s").maxValue(100)
                            .xLabels(new String[]{"-15m", "now"}).braille(true).build());
            screen.refresh();
            StringBuilder row7 = new StringBuilder();
            for (int col = 0; col < 38; col++)
                row7.append(terminal[0].getCharacter(col, 7).getCharacter());
            assertTrue(row7.toString().contains("-15m"));
            assertTrue(row7.toString().contains("now"));
        }

        var mini = new DefaultVirtualTerminal[1];
        try (TerminalScreen miniScreen = screen(21, 2, mini)) {
            LineChart.draw(miniScreen.newTextGraphics(), 0, 0, 21, 2,
                    LineChart.ChartSpec.multi(List.of(
                                    new LineChart.Series("rx", ramp(20), Theme.netRxSeries(), false)))
                            .compact().unit("M/s").maxValue(100).braille(true).build());
            miniScreen.refresh();
            int braille = 0;
            for (int row = 0; row < 2; row++) {
                for (int col = 0; col < 21; col++) {
                    char ch = mini[0].getCharacter(col, row).getCharacter();
                    if (ch >= 0x2800 && ch <= 0x28FF)
                        braille++;
                }
            }
            assertTrue(braille > 0);
        }
    }

    @Test
    void brailleMultiAlignsBothSeriesOnSameHorizontalTimeGrid() throws Exception {
        var terminal = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(42, 12, terminal)) {
            double[] primary = new double[20];
            double[] secondary = new double[20];
            for (int i = 0; i < 20; i++) {
                primary[i] = 80.0;
                secondary[i] = 40.0;
            }
            LineChart.draw(screen.newTextGraphics(), 0, 0, 42, 12,
                    LineChart.ChartSpec.multi(List.of(
                                    new LineChart.Series("down", primary, Theme.netRxSeries(), false),
                                    new LineChart.Series("up", secondary, Theme.netTxSeries(), true)))
                            .title("Network").unit("M/s").maxValue(100.0).braille(true).build());
            screen.refresh();

            int axisW = LineChart.yAxisWidth(100.0, "M/s", 42);
            int plotW = 42 - axisW;
            // 20 samples at 2 samples/col = rightmost 10 columns only.
            int firstOccupiedCol = Integer.MAX_VALUE;
            for (int row = 1; row < 11; row++) {
                for (int col = axisW; col < 42; col++) {
                    char ch = terminal[0].getCharacter(col, row).getCharacter();
                    if (ch >= 0x2800 && ch <= 0x28FF)
                        firstOccupiedCol = Math.min(firstOccupiedCol, col);
                    assertFalse(ch == '·', "braille multi-series must not overwrite cells with '·'");
                }
            }
            assertEquals(axisW + plotW - 10, firstOccupiedCol,
                    "both series must align to the exact same rightmost 10 braille columns");
        }
    }

    @Test
    void brailleMultiPreservesOverlapDotsAndVerticalContinuity() throws Exception {
        var terminal = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 12, terminal)) {
            double[] step = new double[20];
            double[] flat = new double[20];
            for (int i = 0; i < 20; i++) {
                step[i] = i < 10 ? 0.0 : 100.0;
                flat[i] = 50.0;
            }
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 12,
                    LineChart.ChartSpec.multi(List.of(
                                    new LineChart.Series("a", step, Theme.netRxSeries(), false),
                                    new LineChart.Series("b", flat, Theme.netTxSeries(), true)))
                            .title("Net").unit("%").maxValue(100.0).braille(true).build());
            screen.refresh();

            // At the step transition column, vertical continuity must light dots across every plot row.
            int stepCol = 5 + 35 - 5; // 20 samples -> 10 cols; index 10 is at col 5 of those 10
            int litRows = 0;
            for (int row = 1; row < 11; row++) {
                char ch = terminal[0].getCharacter(stepCol, row).getCharacter();
                if (ch >= 0x2800 && ch <= 0x28FF)
                    litRows++;
            }
            assertEquals(10, litRows, "0->100 step jump must connect continuously across all plot rows");
        }
    }

    @Test
    void dynamicYAxisPreventsTruncationForMbpsAndMbPerSecondLabels() throws Exception {
        for (String unit : List.of("Mbps", "MB/s")) {
            var terminal = new DefaultVirtualTerminal[1];
            try (TerminalScreen screen = screen(50, 12, terminal)) {
                LineChart.draw(screen.newTextGraphics(), 0, 0, 50, 12,
                        LineChart.ChartSpec.multi(List.of(
                                        new LineChart.Series("primary", ramp(20), Theme.netRxSeries(), false)))
                                .title("Throughput").unit(unit).maxValue(150.0).braille(true).build());
                screen.refresh();

                StringBuilder all = new StringBuilder();
                for (int row = 0; row < 12; row++) {
                    for (int col = 0; col < 50; col++)
                        all.append(terminal[0].getCharacter(col, row).getCharacter());
                }
                String text = all.toString();
                assertTrue(text.contains("150 " + unit), "top Y-axis label must not be truncated for " + unit);
                assertTrue(text.contains("100 " + unit) && text.contains("50 " + unit),
                        "round thirds Y-axis labels must not be truncated for " + unit);
                assertFalse(text.contains("150 …"), "Y-axis must not show ellipsis for " + unit);
            }
        }
    }

    @Test
    void multiSeriesCrosshairPlotsMarkersForBothSeries() throws Exception {
        var terminal = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 12, terminal)) {
            double[] high = new double[10];
            double[] low = new double[10];
            for (int i = 0; i < 10; i++) {
                high[i] = 100.0;
                low[i] = 0.0;
            }
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 12,
                    LineChart.ChartSpec.multi(List.of(
                                    new LineChart.Series("down", high, Theme.netRxSeries(), false),
                                    new LineChart.Series("up", low, Theme.netTxSeries(), true)))
                            .title("Net").unit("%").maxValue(100.0).cursor(9).braille(true).build());
            screen.refresh();

            int newestCol = CHART_X + CHART_W - 1;
            assertEquals('●', terminal[0].getCharacter(newestCol, CHART_Y).getCharacter(),
                    "crosshair must mark series 0 at top row");
            assertEquals('●', terminal[0].getCharacter(newestCol, CHART_Y + CHART_H - 1).getCharacter(),
                    "crosshair must mark series 1 at bottom row");
        }
    }

    @Test
    void drawMirroredSynchronizesTopAndBottomScalesAndFillsOppositeDirections() throws Exception {
        var terminal = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(50, 12, terminal)) {
            double[] top = new double[20];
            double[] bottom = new double[20];
            for (int i = 0; i < 20; i++) {
                top[i] = 150.0;
                bottom[i] = 0.0;
            }
            LineChart.draw(screen.newTextGraphics(), 0, 0, 50, 12,
                    LineChart.ChartSpec.mirrored(
                                    new LineChart.Series("up", top, Theme.netTxSeries(), false),
                                    new LineChart.Series("down", bottom, Theme.netRxSeries(), false))
                            .title("Network").unit("Mbps").maxValue(150.0).braille(true).build());
            screen.refresh();

            StringBuilder topRow = new StringBuilder();
            StringBuilder botRow = new StringBuilder();
            for (int col = 0; col < 50; col++) {
                topRow.append(terminal[0].getCharacter(col, 1).getCharacter());
                botRow.append(terminal[0].getCharacter(col, 10).getCharacter());
            }
            assertTrue(topRow.toString().contains("150 Mbps"), "top Y-axis must show synchronized scale");
            assertTrue(botRow.toString().contains("150 Mbps"), "bottom Y-axis must mirror synchronized scale");

            // Top half (row 1..5) must have braille at row 1 (top=150), bottom half (row 6..10) must be empty at row 10 (bottom=0)
            int axisW = LineChart.yAxisWidth(150.0, "Mbps", 50);
            int rightCol = 49;
            char topCell = terminal[0].getCharacter(rightCol, 1).getCharacter();
            char seamBotCell = terminal[0].getCharacter(rightCol, 6).getCharacter();
            char farBotCell = terminal[0].getCharacter(rightCol, 10).getCharacter();
            assertTrue(topCell >= 0x2800 && topCell <= 0x28FF, "top half must grow upward to row 1");
            assertTrue(seamBotCell >= 0x2800 && seamBotCell <= 0x28FF, "bottom zero baseline must sit at center seam");
            assertTrue(farBotCell == ' ' || farBotCell == '┈',
                    "bottom zero value must not fill bottom row with data dots");
            assertTrue(axisW >= 9, "axis width must accommodate '150 Mbps '");
        }
    }

    @Test
    void drawMirroredSupportsCrosshairBlockFallbackAndCompactMini() throws Exception {
        // Crosshair marks both top and bottom halves
        var terminal = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 12, terminal)) {
            double[] top = new double[10];
            double[] bottom = new double[10];
            for (int i = 0; i < 10; i++) {
                top[i] = 100.0;
                bottom[i] = 100.0;
            }
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 12,
                    LineChart.ChartSpec.mirrored(
                                    new LineChart.Series("used", top, Theme.memorySeries(), false),
                                    new LineChart.Series("swap", bottom, Theme.swapSeries(), false))
                            .title("RAM").unit("%").maxValue(100.0).cursor(9).braille(true).build());
            screen.refresh();
            int newestCol = CHART_X + CHART_W - 1;
            assertEquals('●', terminal[0].getCharacter(newestCol, 1).getCharacter(),
                    "crosshair must mark top series at top row");
            assertEquals('●', terminal[0].getCharacter(newestCol, 10).getCharacter(),
                    "crosshair must mark bottom series at bottom row");
        }

        // Non-braille block fallback fills downward on bottom half
        var blockTerm = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 12, blockTerm)) {
            double[] top = new double[10];
            double[] bottom = new double[10];
            for (int i = 0; i < 10; i++) {
                top[i] = 100.0;
                bottom[i] = 100.0;
            }
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 12,
                    LineChart.ChartSpec.mirrored(
                                    new LineChart.Series("used", top, Theme.memorySeries(), false),
                                    new LineChart.Series("swap", bottom, Theme.swapSeries(), false))
                            .title("RAM").unit("%").maxValue(100.0).braille(false).build());
            screen.refresh();
            assertEquals('█', blockTerm[0].getCharacter(39, 1).getCharacter());
            assertEquals('█', blockTerm[0].getCharacter(39, 10).getCharacter());
        }

        // Compact axisless mini mirrored (h = 2) renders both row 0 and row 1
        var mini = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(20, 2, mini)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 20, 2,
                    LineChart.ChartSpec.mirrored(
                                    new LineChart.Series("up", ramp(10), Theme.netTxSeries(), false),
                                    new LineChart.Series("down", ramp(10), Theme.netRxSeries(), false))
                            .compact().unit("Mbps").maxValue(100.0).braille(true).build());
            screen.refresh();
            char r0 = mini[0].getCharacter(19, 0).getCharacter();
            char r1 = mini[0].getCharacter(19, 1).getCharacter();
            assertTrue(r0 >= 0x2800 && r0 <= 0x28FF, "compact mini top row must draw braille");
            assertTrue(r1 >= 0x2800 && r1 <= 0x28FF, "compact mini bottom row must draw braille");
        }
    }

    @Test
    void promotesGbpsAndGbPerSecondInsteadOfKiloPrefix() throws Exception {
        var netTerm = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(50, 14, netTerm)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 50, 14,
                    LineChart.ChartSpec.single(new double[]{300.0, 900.0, 1200.0}, Theme.netRxSeries())
                            .title("Network").unit("Mbps").maxValue(1200.0).braille(true).build());
            screen.refresh();
            String text = terminalText(netTerm[0], 50, 14);
            assertTrue(text.contains("1.2 Gbps"), "1200 Mbps must promote to 1.2 Gbps");
            assertTrue(text.contains("900 Mbps"), "75% quarter tick must render 900 Mbps");
            assertTrue(text.contains("600 Mbps"), "50% midpoint tick must render 600 Mbps");
            assertTrue(text.contains("300 Mbps"), "25% quarter tick must render 300 Mbps");
            assertFalse(text.contains("kMbps") || text.contains("k Mbps"), "must never render kMbps");
        }

        var diskTerm = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(50, 14, diskTerm)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 50, 14,
                    LineChart.ChartSpec.single(new double[]{400.0, 1200.0}, Theme.ioSeries())
                            .title("Disk").unit("MB/s").maxValue(1200.0).braille(true).build());
            screen.refresh();
            String text = terminalText(diskTerm[0], 50, 14);
            assertTrue(text.contains("1.2 GB/s"), "1200 MB/s must promote to 1.2 GB/s");
            assertFalse(text.contains("kMB/s") || text.contains("k MB/s"), "must never render kMB/s");
        }

        // Whole-number Gbps / GB/s tiers omit trailing .0 while fractional quarter ticks keep it
        var wholeNetTerm = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(50, 14, wholeNetTerm)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 50, 14,
                    LineChart.ChartSpec.single(new double[]{500.0, 2000.0}, Theme.netRxSeries())
                            .title("Network").unit("Mbps").maxValue(2000.0).braille(true).build());
            screen.refresh();
            String text = terminalText(wholeNetTerm[0], 50, 14);
            assertTrue(text.contains("2 Gbps") && text.contains("1.5 Gbps")
                    && text.contains("1 Gbps") && text.contains("500 Mbps"),
                    "2000 Mbps axis must show 2 Gbps / 1.5 Gbps / 1 Gbps / 500 Mbps");
            assertFalse(text.contains("2.0 Gbps") || text.contains("1.0 Gbps"));
        }

        var wholeDiskTerm = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(50, 14, wholeDiskTerm)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 50, 14,
                    LineChart.ChartSpec.single(new double[]{1000.0, 4000.0}, Theme.ioSeries())
                            .title("Disk").unit("MB/s").maxValue(4000.0).braille(true).build());
            screen.refresh();
            String text = terminalText(wholeDiskTerm[0], 50, 14);
            assertTrue(text.contains("4 GB/s") && text.contains("3 GB/s")
                    && text.contains("2 GB/s") && text.contains("1 GB/s"),
                    "4000 MB/s axis must show 4/3/2/1 GB/s");
            assertFalse(text.contains("4.0 GB/s"));
        }
    }

    @Test
    void drillInDrawsGuideLinesAndCompactOmitsThem() throws Exception {
        // Tall mirrored drill-in has intermediate ticks and '┈' guide lines without overwriting braille
        var drillTerm = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(50, 21, drillTerm)) {
            double[] up = new double[]{100.0, 100.0};
            double[] down = new double[]{100.0, 100.0};
            LineChart.draw(screen.newTextGraphics(), 0, 0, 50, 21,
                    LineChart.ChartSpec.mirrored(
                                    new LineChart.Series("up", up, Theme.netTxSeries(), false),
                                    new LineChart.Series("down", down, Theme.netRxSeries(), false))
                            .title("Network").unit("Mbps").maxValue(100.0).braille(true).build());
            screen.refresh();
            String text = terminalText(drillTerm[0], 50, 21);
            assertTrue(text.contains("75 Mbps") && text.contains("50 Mbps") && text.contains("25 Mbps"),
                    "tall mirrored drill-in must render quarter ticks");
            assertTrue(text.contains("┈"), "drill-in must draw horizontal guide lines");
            // Rightmost column has 100% samples -> braille must not be overwritten by guide line
            char topRight = drillTerm[0].getCharacter(49, 1).getCharacter();
            assertTrue(topRight >= 0x2800 && topRight <= 0x28FF,
                    "guide lines must not overwrite braille data cells");
        }

        // Compact charts must never draw '┈' guide lines
        var compactTerm = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 12, compactTerm)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 12,
                    LineChart.ChartSpec.mirrored(
                                    new LineChart.Series("up", ramp(10), Theme.netTxSeries(), false),
                                    new LineChart.Series("down", ramp(10), Theme.netRxSeries(), false))
                            .compact().unit("Mbps").maxValue(100.0).braille(true).build());
            screen.refresh();
            String text = terminalText(compactTerm[0], 40, 12);
            assertFalse(text.contains("┈"), "compact mirrored chart must not draw guide lines");
        }
    }

    @Test
    void choosesRoundIntermediateTicksForNonQuarterDivisibleMaxima() throws Exception {
        var disk250 = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(50, 21, disk250)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 50, 21,
                    LineChart.ChartSpec.mirrored(
                                    new LineChart.Series("read", new double[]{100.0}, Theme.ioSeries(), false),
                                    new LineChart.Series("write", new double[]{200.0}, Theme.swapSeries(), false))
                            .title("Disk").unit("MB/s").maxValue(250.0).braille(true).build());
            screen.refresh();
            String text = terminalText(disk250[0], 50, 21);
            assertTrue(text.contains("200 MB/s") && text.contains("150 MB/s")
                    && text.contains("100 MB/s") && text.contains("50 MB/s"),
                    "250 MB/s scale must use round 200/150/100/50 MB/s fifths");
            assertFalse(text.contains("63 MB/s") || text.contains("188 MB/s"));
        }

        var net10 = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(50, 21, net10)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 50, 21,
                    LineChart.ChartSpec.mirrored(
                                    new LineChart.Series("up", new double[]{4.0}, Theme.netTxSeries(), false),
                                    new LineChart.Series("down", new double[]{6.0}, Theme.netRxSeries(), false))
                            .title("Network").unit("Mbps").maxValue(10.0).braille(true).build());
            screen.refresh();
            String text = terminalText(net10[0], 50, 21);
            assertTrue(text.contains("8 Mbps") && text.contains("6 Mbps")
                    && text.contains("4 Mbps") && text.contains("2 Mbps"),
                    "10 Mbps scale must use whole-number 8/6/4/2 Mbps ticks");
        }
    }

    @Test
    void braillePlotsNeverExtendPastMaxLineAcrossAllChartModes() throws Exception {
        final int upperHalfMask = 0x01 | 0x02 | 0x08 | 0x10;
        final int lowerHalfMask = 0x04 | 0x40 | 0x20 | 0x80;
        double[] atAndOverMax = {100.0, 125.0, 100.0, 150.0};

        // 1. Standard titled area chart (draw)
        var drawTerm = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 12, drawTerm)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 12,
                    LineChart.ChartSpec.single(atAndOverMax, Theme.cpuSeries(), Theme.cpuGradient())
                            .title("CPU").unit("%").maxValue(100.0).braille(true).build());
            screen.refresh();
            char topRight = drawTerm[0].getCharacter(39, CHART_Y).getCharacter();
            assertTrue(topRight >= 0x2800 && topRight <= 0x28FF, "100% sample must draw braille on top row");
            int bits = topRight - 0x2800;
            assertEquals(0, bits & upperHalfMask, "draw() must not light dots above the 100% guide line");
            assertTrue((bits & lowerHalfMask) != 0, "draw() must reach the 100% guide line");
        }

        // 2. Compact chart with Y-axis vs axisless mini-plot
        var compactTerm = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 8, compactTerm)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 8,
                    LineChart.ChartSpec.single(atAndOverMax, Theme.cpuSeries())
                            .compact().unit("%").maxValue(100.0).braille(true).build());
            screen.refresh();
            char topRight = compactTerm[0].getCharacter(39, 0).getCharacter();
            assertTrue(topRight >= 0x2800 && topRight <= 0x28FF);
            assertEquals(0, (topRight - 0x2800) & upperHalfMask,
                    "drawCompact() with Y-axis must not light dots above the 100% label midline");
        }
        var miniTerm = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(20, 2, miniTerm)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 20, 2,
                    LineChart.ChartSpec.single(atAndOverMax, Theme.cpuSeries())
                            .compact().unit("%").maxValue(100.0).braille(true).build());
            screen.refresh();
            assertEquals('⣿', miniTerm[0].getCharacter(19, 0).getCharacter(),
                    "axisless mini-plot should still use the full braille cell height");
        }

        // 3. Multi-series braille curves (multi and compact multi) + block dashed clamping
        var multiTerm = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 12, multiTerm)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 12,
                    LineChart.ChartSpec.multi(List.of(
                                    new LineChart.Series("gpu", atAndOverMax, Theme.gpuSeries(), false),
                                    new LineChart.Series("vram", atAndOverMax, Theme.memorySeries(), true)))
                            .title("GPU").unit("%").maxValue(100.0).braille(true).build());
            screen.refresh();
            char topRight = multiTerm[0].getCharacter(39, CHART_Y).getCharacter();
            assertTrue(topRight >= 0x2800 && topRight <= 0x28FF);
            assertEquals(0, (topRight - 0x2800) & upperHalfMask,
                    "drawMulti() must not light dots above the 100% guide line");
        }
        var compactMultiTerm = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 8, compactMultiTerm)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 8,
                    LineChart.ChartSpec.multi(List.of(
                                    new LineChart.Series("a", atAndOverMax, Theme.gpuSeries(), false)))
                            .compact().unit("%").maxValue(100.0).braille(true).build());
            screen.refresh();
            char topRight = compactMultiTerm[0].getCharacter(39, 0).getCharacter();
            assertTrue(topRight >= 0x2800 && topRight <= 0x28FF);
            assertEquals(0, (topRight - 0x2800) & upperHalfMask,
                    "drawCompactMulti() with Y-axis must not light dots above the 100% midline");
        }
        var dashedTerm = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 12, dashedTerm)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 12,
                    LineChart.ChartSpec.multi(List.of(
                                    new LineChart.Series("vram", new double[]{150.0}, Theme.memorySeries(), true)))
                            .title("GPU").unit("%").maxValue(100.0).braille(false).build());
            screen.refresh();
            assertFalse(dashedTerm[0].getCharacter(39, 0).getCharacter() == '·',
                    "block dashed series over maxValue must not draw above the plot onto the title row");
        }

        // 4. Mirrored charts (mirrored and compact mirrored): neither top nor bottom exceeds max line
        var mirroredTerm = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(50, 21, mirroredTerm)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 50, 21,
                    LineChart.ChartSpec.mirrored(
                                    new LineChart.Series("up", atAndOverMax, Theme.netTxSeries(), false),
                                    new LineChart.Series("down", atAndOverMax, Theme.netRxSeries(), false))
                            .title("Network").unit("Mbps").maxValue(100.0).braille(true).build());
            screen.refresh();
            char topRight = mirroredTerm[0].getCharacter(49, 1).getCharacter();
            char botRight = mirroredTerm[0].getCharacter(49, 19).getCharacter();
            assertTrue(topRight >= 0x2800 && topRight <= 0x28FF);
            assertTrue(botRight >= 0x2800 && botRight <= 0x28FF);
            assertEquals(0, (topRight - 0x2800) & upperHalfMask,
                    "drawMirrored() top half must not extend above the top max guide line");
            assertEquals(0, (botRight - 0x2800) & lowerHalfMask,
                    "drawMirrored() bottom half must not extend below the bottom max guide line");
            assertTrue(((botRight - 0x2800) & upperHalfMask) != 0,
                    "drawMirrored() bottom half must reach the bottom max guide line");
        }
        var compactMirroredTerm = new DefaultVirtualTerminal[1];
        try (TerminalScreen screen = screen(40, 10, compactMirroredTerm)) {
            LineChart.draw(screen.newTextGraphics(), 0, 0, 40, 10,
                    LineChart.ChartSpec.mirrored(
                                    new LineChart.Series("up", atAndOverMax, Theme.netTxSeries(), false),
                                    new LineChart.Series("down", atAndOverMax, Theme.netRxSeries(), false))
                            .compact().unit("Mbps").maxValue(100.0).braille(true).build());
            screen.refresh();
            char topRight = compactMirroredTerm[0].getCharacter(39, 0).getCharacter();
            char botRight = compactMirroredTerm[0].getCharacter(39, 8).getCharacter();
            assertTrue(topRight >= 0x2800 && topRight <= 0x28FF);
            assertTrue(botRight >= 0x2800 && botRight <= 0x28FF);
            assertEquals(0, (topRight - 0x2800) & upperHalfMask,
                    "drawCompactMirrored() top half must not extend above the top max midline");
            assertEquals(0, (botRight - 0x2800) & lowerHalfMask,
                    "drawCompactMirrored() bottom half must not extend below the bottom max midline");
        }
    }

    private static String terminalText(DefaultVirtualTerminal terminal, int width, int height) {
        StringBuilder sb = new StringBuilder();
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++)
                sb.append(terminal.getCharacter(col, row).getCharacter());
        }
        return sb.toString();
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
        for (int index = 0; index < length; index++)
            samples[index] = index * 100.0 / Math.max(1, length - 1);
        return samples;
    }
}
