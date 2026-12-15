package com.ricky.thyme.ui.widgets;

import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.graphics.TextGraphics;
import com.ricky.thyme.ui.Theme;
import java.util.List;
import java.util.Locale;

/**
 * An area chart widget drawn as a btop-style braille dot matrix, with a
 * solid block fallback for terminals without braille.
 *
 * <p>Features:
 * <ul>
 *   <li>Labelled Y-axis on the left.</li>
 *   <li>Labelled X-axis with time labels ({@code -15m … now}) on the bottom.</li>
 *   <li>Movable crosshair: a dotted column with a {@code ●} marker on the
 *       sample's value row.</li>
 *   <li>Coverage note ("history covers Xm of 15M") when fewer samples than
 *       the selected interval are available.</li>
 * </ul>
 *
 * <p>This widget is <em>render-only</em> and holds no domain state.
 */
public final class LineChart {

    /** A render-only series for a multi-line chart. Dashed series draw a dotted line. */
    public record Series(
            String label,
            double[] samples,
            TextColor color,
            boolean dashed,
            Theme.Gradient gradient) {
        public Series(String label, double[] samples, TextColor color, boolean dashed) {
            this(label, samples, color, dashed, null);
        }
    }

    private static final int Y_AXIS_WIDTH = 5; // "100% " or " n/a "
    private static final int X_AXIS_HEIGHT = 1;
    private static final int X_LABEL_HEIGHT = 1;
    private static final char GUIDE_CHAR = '┈';

    /** Braille bits for the left and right column of a 2x4 cell, bottom-up. */
    private static final int[] LEFT_DOTS = {0x40, 0x04, 0x02, 0x01};
    private static final int[] RIGHT_DOTS = {0x80, 0x20, 0x10, 0x08};

    /** Braille bits for the left and right column of a 2x4 cell, top-down (mirrored). */
    private static final int[] LEFT_DOTS_DOWN = {0x01, 0x02, 0x04, 0x40};
    private static final int[] RIGHT_DOTS_DOWN = {0x08, 0x10, 0x20, 0x80};

    private LineChart() {}

    /**
     * Draws the chart inside the given rectangle.
     *
     * @param g            graphics context
     * @param x            left column of the whole chart area (including axes)
     * @param y            top row of the chart area
     * @param w            total width  (must be ≥ 8)
     * @param h            total height (must be ≥ 4)
     * @param title        chart title placed in the top-left
     * @param unit         unit string for Y-axis labels (e.g. {@code "%"} or {@code "M/s"})
     * @param samples      data samples in [0, 100]; most recent last
     * @param maxValue     maximum value that maps to 100 % on Y (use 100 for %-metrics)
     * @param color        line/fill colour
     * @param cursorIndex  logical cursor position (0 = oldest visible, samples.length-1 = newest);
     *                     negative to hide the crosshair
     * @param coverageNote optional note drawn below the title (may be {@code null})
     * @param braille      whether to use braille glyphs for higher resolution
     */
    public static void testDraw(
            TextGraphics g,
            int x, int y, int w, int h,
            String title,
            String unit,
            double[] samples,
            double maxValue,
            TextColor color,
            int cursorIndex,
            String coverageNote,
            boolean braille) {
        draw(g, x, y, w, h, title, unit, samples, maxValue, color, cursorIndex,
                coverageNote, null, braille);
    }

    /**
     * Draws the chart with optional x-axis time labels (for example
     * {@code -15m}, {@code -10m}, {@code now}).  Labels are dropped when the
     * chart is too short, so the plot keeps its minimum height.
     */
    public static void draw(
            TextGraphics g,
            int x, int y, int w, int h,
            String title,
            String unit,
            double[] samples,
            double maxValue,
            TextColor color,
            int cursorIndex,
            String coverageNote,
            String[] xLabels,
            boolean braille) {
        draw(g, x, y, w, h, title, unit, samples, maxValue, color, null, cursorIndex,
                coverageNote, xLabels, braille);
    }

    /**
     * Draws the chart with a vertical 3-stop gradient and optional x-axis time labels.
     */
    public static void draw(
            TextGraphics g,
            int x, int y, int w, int h,
            String title,
            String unit,
            double[] samples,
            double maxValue,
            TextColor color,
            Theme.Gradient gradient,
            int cursorIndex,
            String coverageNote,
            String[] xLabels,
            boolean braille) {

        if (w < 8 || h < 2) return;

        // ── Layout ──────────────────────────────────────────────────────────
        int axisW = yAxisWidth(maxValue, unit, w);
        int plotX = x + axisW;
        int plotY = y + 1; // row 0 = title
        int plotW = w - axisW;
        boolean showXLabels = xLabels != null && xLabels.length > 0 && h >= 6;
        int plotH = h - 1 - X_AXIS_HEIGHT - (showXLabels ? X_LABEL_HEIGHT : 0);
        if (plotW < 2 || plotH < 1) return;

        // ── Title row ───────────────────────────────────────────────────────
        Theme.put(g, x, y, w, title != null ? title : "", Theme.ink(), true);
        if (coverageNote != null && w > (title != null ? title.length() : 0) + 2) {
            int noteX = x + (title != null ? title.length() : 0) + 2;
            Theme.put(g, noteX, y, w - (noteX - x), coverageNote, Theme.inkMuted());
        }

        // ── Y-axis ──────────────────────────────────────────────────────────
        boolean[] guideRows = drawYAxis(g, x, plotY, plotH, axisW, maxValue, unit, true);

        // ── Plot area ───────────────────────────────────────────────────────
        drawPlot(g, plotX, plotY, plotW, plotH, samples, maxValue, color, gradient, cursorIndex, braille, guideRows, true);

        // ── X-axis ──────────────────────────────────────────────────────────
        drawXAxis(g, plotX, plotY + plotH, plotW, showXLabels ? xLabels : null);
    }

    /**
     * Draws a compact chart without an internal title row for border-titled collage tiles.
     * Falls back to an axisless mini-plot when height is under 4 rows or width is under 10 cols.
     */
    public static void drawCompact(
            TextGraphics g,
            int x, int y, int w, int h,
            String unit,
            double[] samples,
            double maxValue,
            TextColor color,
            String[] xLabels,
            boolean braille) {
        drawCompact(g, x, y, w, h, unit, samples, maxValue, color, null, xLabels, braille);
    }

    /**
     * Draws a compact chart with a vertical 3-stop gradient.
     */
    public static void drawCompact(
            TextGraphics g,
            int x, int y, int w, int h,
            String unit,
            double[] samples,
            double maxValue,
            TextColor color,
            Theme.Gradient gradient,
            String[] xLabels,
            boolean braille) {
        if (w < 2 || h < 1) return;

        if (h < 4 || w < 10) {
            if (samples == null || samples.length == 0) {
                String placeholder = w >= 20 ? "waiting for samples" : "waiting";
                int px = x + Math.max(0, (w - placeholder.length()) / 2);
                Theme.put(g, px, y + h / 2, w - (px - x), placeholder, Theme.inkMuted());
                return;
            }
            drawPlot(g, x, y, w, h, samples, maxValue, color, gradient, -1, braille, null, false);
            return;
        }

        int axisW = yAxisWidth(maxValue, unit, w);
        int plotX = x + axisW;
        int plotY = y;
        int plotW = w - axisW;
        boolean showXLabels = xLabels != null && xLabels.length > 0 && h >= 7;
        int plotH = h - X_AXIS_HEIGHT - (showXLabels ? X_LABEL_HEIGHT : 0);
        if (plotW < 2 || plotH < 1) return;

        drawYAxis(g, x, plotY, plotH, axisW, maxValue, unit, false);
        drawPlot(g, plotX, plotY, plotW, plotH, samples, maxValue, color, gradient, -1, braille, null, true);
        drawXAxis(g, plotX, plotY + plotH, plotW, showXLabels ? xLabels : null);
    }

    /** Draws several series in a compact, border-titled collage tile. */
    public static void drawCompactMulti(
            TextGraphics g,
            int x, int y, int w, int h,
            String unit,
            List<Series> series,
            double maxValue,
            String[] xLabels,
            boolean braille) {
        if (w < 2 || h < 1 || series == null || series.isEmpty()) return;

        if (h < 4 || w < 10) {
            if (braille) {
                drawBrailleMulti(g, x, y, w, h, series, maxValue, null, false);
            } else {
                for (Series value : series)
                    drawSeries(g, x, y, w, h, value, maxValue, false, false);
            }
            return;
        }

        int axisW = yAxisWidth(maxValue, unit, w);
        int plotX = x + axisW;
        int plotW = w - axisW;
        boolean showXLabels = xLabels != null && xLabels.length > 0 && h >= 7;
        int plotH = h - X_AXIS_HEIGHT - (showXLabels ? X_LABEL_HEIGHT : 0);
        if (plotW < 2 || plotH < 1) return;

        drawYAxis(g, x, y, plotH, axisW, maxValue, unit, false);
        if (braille) {
            drawBrailleMulti(g, plotX, y, plotW, plotH, series, maxValue, null, true);
        } else {
            for (Series value : series)
                drawSeries(g, plotX, y, plotW, plotH, value, maxValue, false, true);
        }
        drawXAxis(g, plotX, y + plotH, plotW, showXLabels ? xLabels : null);
    }

    private static void drawSeries(TextGraphics g, int x, int y, int w, int h,
            Series value, double maxValue, boolean braille, boolean alignToAxis) {
        if (value.dashed())
            drawDashedLine(g, x, y, w, h, value.samples(), maxValue, value.color());
        else
            drawPlot(g, x, y, w, h, value.samples(), maxValue, value.color(), value.gradient(), -1, braille, null, alignToAxis);
    }

    /**
     * Number of samples a compact border-titled chart can display.
     */
    public static int compactSampleCapacity(int chartWidth, int chartHeight, boolean braille) {
        return compactSampleCapacity(chartWidth, chartHeight, null, braille);
    }

    /**
     * Number of samples a compact border-titled chart with the given unit can display.
     */
    public static int compactSampleCapacity(int chartWidth, int chartHeight, String unit, boolean braille) {
        int axisW = estimatedAxisWidth(unit, chartWidth);
        int plotWidth = chartHeight >= 4 && chartWidth >= 10
                ? Math.max(1, chartWidth - axisW)
                : Math.max(1, chartWidth);
        return Math.max(1, braille ? plotWidth * 2 : plotWidth);
    }

    /** Draws multiple series sharing one axis and one crosshair. */
    public static void testDrawMulti(TextGraphics g, int x, int y, int w, int h,
            String title, String unit, List<Series> series, double maxValue,
            int cursorIndex, String coverageNote, boolean braille) {
        drawMulti(g, x, y, w, h, title, unit, series, maxValue, cursorIndex,
                coverageNote, null, braille);
    }

    /** Draws multiple series with optional x-axis time labels. */
    public static void drawMulti(TextGraphics g, int x, int y, int w, int h,
            String title, String unit, List<Series> series, double maxValue,
            int cursorIndex, String coverageNote, String[] xLabels, boolean braille) {
        if (w < 8 || h < 2 || series == null || series.isEmpty()) return;
        int axisW = yAxisWidth(maxValue, unit, w);
        int plotX = x + axisW;
        int plotY = y + 1;
        int plotW = w - axisW;
        boolean showXLabels = xLabels != null && xLabels.length > 0 && h >= 6;
        int plotH = h - 1 - X_AXIS_HEIGHT - (showXLabels ? X_LABEL_HEIGHT : 0);
        if (plotW < 2 || plotH < 1) return;
        Theme.put(g, x, y, w, title == null ? "" : title, Theme.ink(), true);
        if (coverageNote != null) {
            int noteX = Math.max(x + (title == null ? 0 : title.length()) + 1,
                    x + w - coverageNote.length());
            Theme.put(g, noteX, y, Math.max(0, x + w - noteX), coverageNote, Theme.inkMuted());
        }
        boolean[] guideRows = drawYAxis(g, x, plotY, plotH, axisW, maxValue, unit, true);
        if (braille) {
            drawBrailleMulti(g, plotX, plotY, plotW, plotH, series, maxValue, guideRows, true);
        } else {
            drawGuideRows(g, plotX, plotY, plotW, plotH, guideRows);
            for (Series value : series) {
                if (value.dashed())
                    drawDashedLine(g, plotX, plotY, plotW, plotH, value.samples(), maxValue, value.color());
                else
                    drawPlot(g, plotX, plotY, plotW, plotH, value.samples(), maxValue,
                            value.color(), value.gradient(), -1, false, null, true);
            }
        }
        int column = cursorColumn(series.get(0).samples(), cursorIndex, plotW, braille);
        if (column >= 0)
            drawMultiCrosshair(g, plotX + column, plotY, plotH, series, cursorIndex, maxValue);
        drawXAxis(g, plotX, plotY + plotH, plotW, showXLabels ? xLabels : null);
    }

    /**
     * Draws two series mirrored vertically (btop-style butterfly chart) sharing a
     * single synchronized scale: {@code top} grows upward from the center and
     * {@code bottom} grows downward from the center.
     */
    public static void drawMirrored(TextGraphics g, int x, int y, int w, int h,
            String title, String unit, Series top, Series bottom, double maxValue,
            int cursorIndex, String coverageNote, String[] xLabels, boolean braille) {
        if (w < 8 || h < 2 || (top == null && bottom == null)) return;
        int axisW = yAxisWidth(maxValue, unit, w);
        int plotX = x + axisW;
        int plotY = y + 1;
        int plotW = w - axisW;
        boolean showXLabels = xLabels != null && xLabels.length > 0 && h >= 6;
        int plotH = h - 1 - X_AXIS_HEIGHT - (showXLabels ? X_LABEL_HEIGHT : 0);
        if (plotW < 2 || plotH < 1) return;
        Theme.put(g, x, y, w, title == null ? "" : title, Theme.ink(), true);
        if (coverageNote != null) {
            int noteX = Math.max(x + (title == null ? 0 : title.length()) + 1,
                    x + w - coverageNote.length());
            Theme.put(g, noteX, y, Math.max(0, x + w - noteX), coverageNote, Theme.inkMuted());
        }
        drawMirroredArea(g, x, plotX, plotY, plotW, plotH, axisW, unit, top, bottom, maxValue, braille, true, true);
        double[] refSamples = top != null && top.samples() != null && top.samples().length > 0
                ? top.samples() : (bottom != null ? bottom.samples() : null);
        int column = cursorColumn(refSamples, cursorIndex, plotW, braille);
        if (column >= 0) {
            boolean hasMidline = plotH >= 5 && (plotH % 2 == 1);
            int topH = hasMidline ? plotH / 2 : (plotH == 1 ? 1 : (plotH + 1) / 2);
            int botY = plotY + topH + (hasMidline ? 1 : 0);
            int botH = plotH - topH - (hasMidline ? 1 : 0);
            drawMirroredCrosshair(g, plotX + column, plotY, plotH, plotY, topH, botY, botH,
                    top, bottom, cursorIndex, maxValue);
        }
        drawXAxis(g, plotX, plotY + plotH, plotW, showXLabels ? xLabels : null);
    }

    /**
     * Draws two series mirrored vertically in a compact border-titled collage tile
     * sharing a single synchronized scale.
     */
    public static void drawCompactMirrored(TextGraphics g, int x, int y, int w, int h,
            String unit, Series top, Series bottom, double maxValue,
            String[] xLabels, boolean braille) {
        if (w < 2 || h < 1 || (top == null && bottom == null)) return;
        if (h < 4 || w < 10) {
            drawMirroredArea(g, x, x, y, w, h, 0, unit, top, bottom, maxValue, braille, false, false);
            return;
        }
        int axisW = yAxisWidth(maxValue, unit, w);
        int plotX = x + axisW;
        int plotW = w - axisW;
        boolean showXLabels = xLabels != null && xLabels.length > 0 && h >= 7;
        int plotH = h - X_AXIS_HEIGHT - (showXLabels ? X_LABEL_HEIGHT : 0);
        if (plotW < 2 || plotH < 1) return;
        drawMirroredArea(g, x, plotX, y, plotW, plotH, axisW, unit, top, bottom, maxValue, braille, true, false);
        drawXAxis(g, plotX, y + plotH, plotW, showXLabels ? xLabels : null);
    }

    private static void drawMirroredArea(TextGraphics g, int axisX, int plotX, int plotY,
            int plotW, int plotH, int axisW, String unit, Series top, Series bottom,
            double maxValue, boolean braille, boolean drawAxis, boolean detailed) {
        boolean hasMidline = drawAxis && plotH >= 5 && (plotH % 2 == 1);
        int topH = hasMidline ? plotH / 2 : (plotH == 1 ? 1 : (plotH + 1) / 2);
        int midRow = hasMidline ? topH : -1;
        int botY = plotY + topH + (hasMidline ? 1 : 0);
        int botH = plotH - topH - (hasMidline ? 1 : 0);

        boolean[] topGuides = detailed && topH > 0 ? new boolean[topH] : null;
        boolean[] botGuides = detailed && botH > 0 ? new boolean[botH] : null;

        if (drawAxis)
            drawMirroredYAxis(g, axisX, plotY, plotH, topH, botY, botH, axisW, maxValue, unit,
                    midRow, detailed, topGuides, botGuides);
        if (topH > 0)
            drawMirroredHalf(g, plotX, plotY, plotW, topH, top, maxValue, braille, true, topGuides, drawAxis);
        if (hasMidline) {
            g.setForegroundColor(Theme.baseline());
            g.putString(plotX, plotY + midRow, "─".repeat(plotW));
        }
        if (botH > 0)
            drawMirroredHalf(g, plotX, botY, plotW, botH, bottom, maxValue, braille, false, botGuides, drawAxis);
    }

    private static void drawMirroredYAxis(TextGraphics g, int x, int y, int plotH,
            int topH, int botY, int botH, int axisW, double maxValue, String unit,
            int midRow, boolean detailed, boolean[] topGuides, boolean[] botGuides) {
        String maxLabel = formatAxisLabel(maxValue, unit);
        Theme.put(g, x, y, axisW, maxLabel, Theme.inkMuted());
        if (topGuides != null && topH > 0)
            topGuides[0] = true;
        if (midRow >= 0)
            Theme.put(g, x, y + midRow, axisW, formatAxisLabel(0, unit), Theme.inkMuted());
        if (plotH > 1) {
            Theme.put(g, x, y + plotH - 1, axisW, maxLabel, Theme.inkMuted());
            if (botGuides != null && botH > 0)
                botGuides[botH - 1] = true;
        }
        if (!detailed || topH < 3)
            return;
        for (double f : intermediateTickFractions(maxValue, topH, true)) {
            String label = formatAxisLabel(maxValue * f, unit);
            int rTop = (int) Math.round((1.0 - f) * (topH - 1));
            if (rTop > 0 && rTop < topH) {
                Theme.put(g, x, y + rTop, axisW, label, Theme.inkMuted());
                if (topGuides != null)
                    topGuides[rTop] = true;
            }
            if (botH > 1) {
                int rBot = botH == topH ? (botH - 1 - rTop) : (int) Math.round(f * (botH - 1));
                if (rBot >= 0 && rBot < botH - 1) {
                    Theme.put(g, x, botY + rBot, axisW, label, Theme.inkMuted());
                    if (botGuides != null)
                        botGuides[rBot] = true;
                }
            }
        }
    }

    private static void drawMirroredHalf(TextGraphics g, int x, int y, int w, int h,
            Series series, double maxValue, boolean braille, boolean upward, boolean[] guideRows,
            boolean alignToAxis) {
        if (series == null || series.samples() == null || series.samples().length == 0 || maxValue <= 0) {
            String blank = " ".repeat(w);
            String guide = String.valueOf(GUIDE_CHAR).repeat(w);
            for (int row = 0; row < h; row++) {
                if (guideRows != null && row < guideRows.length && guideRows[row]) {
                    g.setForegroundColor(Theme.gridline());
                    g.putString(x, y + row, guide);
                } else {
                    g.putString(x, y + row, blank);
                }
            }
            return;
        }
        if (upward) {
            if (braille)
                drawBraillePlot(g, x, y, w, h, series.samples(), maxValue, series.color(), series.gradient(), guideRows, alignToAxis);
            else
                drawBlockPlot(g, x, y, w, h, series.samples(), maxValue, series.color(), series.gradient(), guideRows);
        } else {
            if (braille)
                drawBraillePlotDown(g, x, y, w, h, series.samples(), maxValue, series.color(), series.gradient(), guideRows, alignToAxis);
            else
                drawBlockPlotDown(g, x, y, w, h, series.samples(), maxValue, series.color(), series.gradient(), guideRows);
        }
    }

    private static void drawBraillePlotDown(TextGraphics g, int x, int y, int w, int h,
            double[] samples, double maxValue, TextColor color, Theme.Gradient gradient,
            boolean[] guideRows, boolean alignToAxis) {
        int capacity = w * 2;
        int count = Math.min(samples.length, capacity);
        int pad = capacity - count;
        if (gradient != null && h == 1) {
            boolean isGuide = guideRows != null && guideRows.length > 0 && guideRows[0];
            for (int col = 0; col < w; col++) {
                double left = sampleAt(samples, col * 2, pad, count);
                double right = sampleAt(samples, col * 2 + 1, pad, count);
                int leftDots = brailleDotsDown(left, 0, 1, maxValue, alignToAxis);
                int rightDots = brailleDotsDown(right, 0, 1, maxValue, alignToAxis);
                if (leftDots == 0 && rightDots == 0) {
                    if (isGuide) {
                        g.setForegroundColor(Theme.gridline());
                        g.putString(x + col, y, String.valueOf(GUIDE_CHAR));
                    }
                    continue;
                }
                double peak = Math.max(finiteOrZero(left), finiteOrZero(right));
                double ratio = maxValue > 0 ? Math.max(0.0, Math.min(1.0, peak / maxValue)) : 0.0;
                g.setForegroundColor(gradient.at(ratio));
                g.putString(x + col, y, String.valueOf(brailleCharDown(leftDots, rightDots)));
            }
            return;
        }
        char[] rowChars = new char[w];
        for (int row = 0; row < h; row++) {
            TextColor rowColor = gradient != null ? gradient.at((double) row / (h - 1)) : color;
            boolean isGuide = guideRows != null && row < guideRows.length && guideRows[row];
            if (isGuide) {
                for (int col = 0; col < w; col++) {
                    double left = sampleAt(samples, col * 2, pad, count);
                    double right = sampleAt(samples, col * 2 + 1, pad, count);
                    int leftDots = brailleDotsDown(left, row, h, maxValue, alignToAxis);
                    int rightDots = brailleDotsDown(right, row, h, maxValue, alignToAxis);
                    if (leftDots == 0 && rightDots == 0) {
                        g.setForegroundColor(Theme.gridline());
                        g.putString(x + col, y + row, String.valueOf(GUIDE_CHAR));
                    } else {
                        g.setForegroundColor(rowColor);
                        g.putString(x + col, y + row, String.valueOf(brailleCharDown(leftDots, rightDots)));
                    }
                }
            } else {
                g.setForegroundColor(rowColor);
                for (int col = 0; col < w; col++) {
                    double left = sampleAt(samples, col * 2, pad, count);
                    double right = sampleAt(samples, col * 2 + 1, pad, count);
                    int leftDots = brailleDotsDown(left, row, h, maxValue, alignToAxis);
                    int rightDots = brailleDotsDown(right, row, h, maxValue, alignToAxis);
                    rowChars[col] = leftDots == 0 && rightDots == 0
                            ? ' ' : brailleCharDown(leftDots, rightDots);
                }
                g.putString(x, y + row, new String(rowChars));
            }
        }
    }

    private static int brailleSubHeight(int height, boolean alignToAxis) {
        return alignToAxis ? Math.max(2, height * 4 - 2) : height * 4;
    }

    private static int brailleDotsDown(double value, int row, int height, double maxValue, boolean alignToAxis) {
        if (!Double.isFinite(value) || maxValue <= 0) return 0;
        double ratio = Math.max(0.0, Math.min(1.0, value / maxValue));
        int maxDots = brailleSubHeight(height, alignToAxis);
        int total = alignToAxis
                ? 1 + (int) Math.round(ratio * (maxDots - 1))
                : Math.max(1, (int) Math.round(ratio * maxDots));
        int fromTop = row * 4;
        return Math.max(0, Math.min(4, total - fromTop));
    }

    private static char brailleCharDown(int leftDots, int rightDots) {
        int bits = 0;
        for (int i = 0; i < leftDots; i++) bits |= LEFT_DOTS_DOWN[i];
        for (int i = 0; i < rightDots; i++) bits |= RIGHT_DOTS_DOWN[i];
        return (char) (0x2800 + bits);
    }

    private static void drawBlockPlotDown(TextGraphics g, int x, int y, int w, int h,
            double[] samples, double maxValue, TextColor color, Theme.Gradient gradient, boolean[] guideRows) {
        drawGuideRows(g, x, y, w, h, guideRows);
        int start = Math.max(0, samples.length - w);
        for (int col = 0; col < w; col++) {
            int si = start + col;
            if (si >= samples.length) break;
            if (Double.isFinite(samples[si])) {
                double v = Math.max(0, Math.min(maxValue, samples[si]));
                int screenCol = samples.length < w ? w - samples.length + si : col;
                drawBlockColumnDown(g, x + screenCol, y, h, v, maxValue, color, gradient);
            }
        }
    }

    private static void drawBlockColumnDown(TextGraphics g, int x, int y, int h,
            double value, double maxValue, TextColor color, Theme.Gradient gradient) {
        if (maxValue <= 0) return;
        double ratio = Math.max(0, Math.min(1.0, value / maxValue));
        int filledRows = (int) Math.round(ratio * h);
        if (gradient == null)
            g.setForegroundColor(color);
        for (int row = 0; row < filledRows && row < h; row++) {
            if (gradient != null) {
                double rowRatio = h <= 1 ? ratio : (double) row / (h - 1);
                g.setForegroundColor(gradient.at(rowRatio));
            }
            g.putString(x, y + row, "█");
        }
    }

    private static void drawMirroredCrosshair(TextGraphics g, int x, int plotY, int plotH,
            int topY, int topH, int botY, int botH,
            Series top, Series bottom, int cursorIndex, double maxValue) {
        g.setForegroundColor(Theme.accent());
        for (int row = plotY; row < plotY + plotH; row++) g.putString(x, row, "┆");
        if (maxValue <= 0) return;
        if (top != null && topH > 0) {
            double v = cursorValue(top.samples(), cursorIndex);
            if (Double.isFinite(v)) {
                double ratio = Math.max(0, Math.min(1.0, v / maxValue));
                int row = topY + topH - 1 - (int) Math.round(ratio * (topH - 1));
                g.setForegroundColor(top.color());
                g.putString(x, row, "●");
            }
        }
        if (bottom != null && botH > 0) {
            double v = cursorValue(bottom.samples(), cursorIndex);
            if (Double.isFinite(v)) {
                double ratio = Math.max(0, Math.min(1.0, v / maxValue));
                int row = botY + (int) Math.round(ratio * (botH - 1));
                g.setForegroundColor(bottom.color());
                g.putString(x, row, "●");
            }
        }
    }

    // -------------------------------------------------------------------------
    // Internal helpers
    // -------------------------------------------------------------------------

    static int yAxisWidth(double maxValue, String unit, int totalWidth) {
        if (unit == null || unit.length() <= 1 || totalWidth < 16)
            return Y_AXIS_WIDTH;
        int cap = totalWidth >= 24 ? 10 : (totalWidth >= 18 ? 9 : 8);
        int maxLen = formatAxisLabel(maxValue, unit).length();
        maxLen = Math.max(maxLen, formatAxisLabel(maxValue * 0.5, unit).length());
        for (double f : intermediateTickFractions(maxValue, 12, false))
            maxLen = Math.max(maxLen, formatAxisLabel(maxValue * f, unit).length());
        maxLen = Math.max(maxLen, formatAxisLabel(0, unit).length());
        return Math.max(Y_AXIS_WIDTH, Math.min(cap, maxLen + 1));
    }

    private static double[] intermediateTickFractions(double maxValue, int rows, boolean mirroredHalf) {
        if (rows < 3)
            return new double[0];
        if (rows < (mirroredHalf ? 8 : 9))
            return new double[]{0.5};
        if (isRoundTickStep(maxValue / 4.0))
            return new double[]{0.75, 0.5, 0.25};
        if (isRoundTickStep(maxValue / 3.0))
            return new double[]{2.0 / 3.0, 1.0 / 3.0};
        if (isRoundTickStep(maxValue / 5.0))
            return new double[]{0.8, 0.6, 0.4, 0.2};
        return new double[]{0.5};
    }

    private static boolean isRoundTickStep(double step) {
        if (!Double.isFinite(step) || step <= 0)
            return false;
        if (step >= 1000)
            return Math.abs(step - Math.rint(step)) < 1e-9 && Math.round(step) % 500 == 0;
        if (step >= 10)
            return Math.abs(step - Math.rint(step)) < 1e-9 && Math.round(step) % 5 == 0;
        return step >= 1 && Math.abs(step - Math.rint(step)) < 1e-9;
    }

    private static int estimatedAxisWidth(String unit, int totalWidth) {
        if (unit == null || unit.length() <= 1 || totalWidth < 16)
            return Y_AXIS_WIDTH;
        int cap = totalWidth >= 24 ? 10 : (totalWidth >= 18 ? 9 : 8);
        return Math.max(Y_AXIS_WIDTH, Math.min(cap, unit.length() + 5));
    }

    private static boolean[] drawYAxis(
            TextGraphics g, int x, int y, int plotH, int axisW, double maxValue, String unit, boolean detailed) {
        boolean[] guides = detailed ? new boolean[plotH] : new boolean[0];
        // Top label
        String top = formatAxisLabel(maxValue, unit);
        Theme.put(g, x, y, axisW, top, Theme.inkMuted());
        if (guides.length > 1)
            guides[0] = true;
        // Intermediate labels
        if (detailed && plotH >= 3) {
            for (double f : intermediateTickFractions(maxValue, plotH, false)) {
                int r = (int) Math.round((1.0 - f) * (plotH - 1));
                if (r > 0 && r < plotH - 1) {
                    Theme.put(g, x, y + r, axisW, formatAxisLabel(maxValue * f, unit), Theme.inkMuted());
                    guides[r] = true;
                }
            }
        } else if (plotH > 2) {
            int r = plotH / 2;
            Theme.put(g, x, y + r, axisW, formatAxisLabel(maxValue / 2, unit), Theme.inkMuted());
        }
        // Bottom label (0)
        Theme.put(g, x, y + plotH - 1, axisW, formatAxisLabel(0, unit), Theme.inkMuted());
        return guides;
    }

    private static void drawGuideRows(TextGraphics g, int x, int y, int w, int h, boolean[] guideRows) {
        if (guideRows == null || guideRows.length == 0 || w < 1)
            return;
        String line = String.valueOf(GUIDE_CHAR).repeat(w);
        g.setForegroundColor(Theme.gridline());
        for (int row = 0; row < h && row < guideRows.length; row++) {
            if (guideRows[row])
                g.putString(x, y + row, line);
        }
    }

    private static String formatAxisLabel(double value, String unit) {
        String rawUnit = unit != null ? unit : "";
        String suffix = rawUnit.length() > 1 ? " " + rawUnit : rawUnit;
        if (value == 0) return "0" + suffix;
        if (value >= 1000) {
            double scaled = value / 1000.0;
            if ("Mbps".equals(rawUnit))
                return scaled >= 100 || scaled == Math.rint(scaled)
                        ? String.format(Locale.ROOT, "%.0f Gbps", scaled)
                        : String.format(Locale.ROOT, "%.1f Gbps", scaled);
            if ("MB/s".equals(rawUnit))
                return scaled >= 100 || scaled == Math.rint(scaled)
                        ? String.format(Locale.ROOT, "%.0f GB/s", scaled)
                        : String.format(Locale.ROOT, "%.1f GB/s", scaled);
            return String.format(Locale.ROOT, "%.1fk%s", scaled, suffix);
        }
        if (value >= 10 || value == Math.rint(value))
            return Math.round(value) + suffix;
        if (value >= 1) return String.format(Locale.ROOT, "%.1f%s", value, suffix);
        // Sub-unit maxima with a long unit (e.g. "MB/s" or "Mbps") would overflow the axis column.
        if (rawUnit.length() >= 3) return "<1" + suffix;
        return String.format(Locale.ROOT, "%.2f%s", value, suffix);
    }

    /**
     * Number of samples a chart of the given total width can display.
     * Braille cells hold two samples per terminal column.
     */
    public static int sampleCapacity(int chartWidth, boolean braille) {
        return sampleCapacity(chartWidth, null, braille);
    }

    /**
     * Number of samples a chart with the given unit can display.
     */
    public static int sampleCapacity(int chartWidth, String unit, boolean braille) {
        int plotWidth = Math.max(1, chartWidth - estimatedAxisWidth(unit, chartWidth));
        return Math.max(1, braille ? plotWidth * 2 : plotWidth);
    }

    private static void drawPlot(
            TextGraphics g,
            int x, int y, int w, int h,
            double[] samples,
            double maxValue,
            TextColor color,
            Theme.Gradient gradient,
            int cursorIndex,
            boolean braille,
            boolean[] guideRows,
            boolean alignToAxis) {

        if (samples == null || samples.length == 0) {
            String msg = "waiting for samples";
            int px = x + Math.max(0, (w - msg.length()) / 2);
            Theme.put(g, px, y + h / 2, w - (px - x), msg, Theme.inkMuted());
            return;
        }

        if (braille)
            drawBraillePlot(g, x, y, w, h, samples, maxValue, color, gradient, guideRows, alignToAxis);
        else
            drawBlockPlot(g, x, y, w, h, samples, maxValue, color, gradient, guideRows);

        if (cursorIndex >= 0) {
            int column = cursorColumn(samples, cursorIndex, w, braille);
            if (column >= 0)
                drawCrosshair(g, x + column, y, h,
                        cursorValue(samples, cursorIndex), maxValue);
        }
    }

    /** Solid block fill used when the terminal cannot render braille. */
    private static void drawBlockPlot(TextGraphics g, int x, int y, int w, int h,
            double[] samples, double maxValue, TextColor color, Theme.Gradient gradient, boolean[] guideRows) {
        drawGuideRows(g, x, y, w, h, guideRows);
        int start = Math.max(0, samples.length - w);
        for (int col = 0; col < w; col++) {
            int si = start + col;
            if (si >= samples.length) break;
            if (Double.isFinite(samples[si])) {
                double v = Math.max(0, Math.min(maxValue, samples[si]));
                int screenCol = samples.length < w ? w - samples.length + si : col;
                drawBlockColumn(g, x + screenCol, y, h, v, maxValue, color, gradient);
            }
        }
    }

    /**
     * Draws a btop-style dot matrix: every terminal cell is a 2x4 braille
     * cell with dots filled from the bottom up to the sample value.  Two
     * samples share one terminal column, so the horizontal resolution is
     * doubled.
     */
    private static void drawBraillePlot(TextGraphics g, int x, int y, int w, int h,
            double[] samples, double maxValue, TextColor color, Theme.Gradient gradient,
            boolean[] guideRows, boolean alignToAxis) {
        int capacity = w * 2;
        int count = Math.min(samples.length, capacity);
        int pad = capacity - count;
        if (gradient != null && h == 1) {
            boolean isGuide = guideRows != null && guideRows.length > 0 && guideRows[0];
            for (int col = 0; col < w; col++) {
                double left = sampleAt(samples, col * 2, pad, count);
                double right = sampleAt(samples, col * 2 + 1, pad, count);
                int leftDots = brailleDots(left, 0, 1, maxValue, alignToAxis);
                int rightDots = brailleDots(right, 0, 1, maxValue, alignToAxis);
                if (leftDots == 0 && rightDots == 0) {
                    if (isGuide) {
                        g.setForegroundColor(Theme.gridline());
                        g.putString(x + col, y, String.valueOf(GUIDE_CHAR));
                    }
                    continue;
                }
                double peak = Math.max(finiteOrZero(left), finiteOrZero(right));
                double ratio = maxValue > 0 ? Math.max(0.0, Math.min(1.0, peak / maxValue)) : 0.0;
                g.setForegroundColor(gradient.at(ratio));
                g.putString(x + col, y, String.valueOf(brailleChar(leftDots, rightDots)));
            }
            return;
        }
        char[] rowChars = new char[w];
        for (int row = 0; row < h; row++) {
            TextColor rowColor = gradient != null ? gradient.at((double) (h - 1 - row) / (h - 1)) : color;
            boolean isGuide = guideRows != null && row < guideRows.length && guideRows[row];
            if (isGuide) {
                for (int col = 0; col < w; col++) {
                    double left = sampleAt(samples, col * 2, pad, count);
                    double right = sampleAt(samples, col * 2 + 1, pad, count);
                    int leftDots = brailleDots(left, row, h, maxValue, alignToAxis);
                    int rightDots = brailleDots(right, row, h, maxValue, alignToAxis);
                    if (leftDots == 0 && rightDots == 0) {
                        g.setForegroundColor(Theme.gridline());
                        g.putString(x + col, y + row, String.valueOf(GUIDE_CHAR));
                    } else {
                        g.setForegroundColor(rowColor);
                        g.putString(x + col, y + row, String.valueOf(brailleChar(leftDots, rightDots)));
                    }
                }
            } else {
                g.setForegroundColor(rowColor);
                for (int col = 0; col < w; col++) {
                    double left = sampleAt(samples, col * 2, pad, count);
                    double right = sampleAt(samples, col * 2 + 1, pad, count);
                    int leftDots = brailleDots(left, row, h, maxValue, alignToAxis);
                    int rightDots = brailleDots(right, row, h, maxValue, alignToAxis);
                    rowChars[col] = leftDots == 0 && rightDots == 0
                            ? ' ' : brailleChar(leftDots, rightDots);
                }
                g.putString(x, y + row, new String(rowChars));
            }
        }
    }

    /**
     * Renders multiple series as connected 2x4 braille curves on a single shared
     * time grid (2 samples/column, 4 vertical sub-pixels/row). Cells where two
     * curves intersect bitwise-OR their braille masks and use {@link Theme#blend}
     * so no dots are ever erased and terminal transparency is preserved.
     */
    private static void drawBrailleMulti(TextGraphics g, int x, int y, int w, int h,
            List<Series> series, double maxValue, boolean[] guideRows, boolean alignToAxis) {
        if (w < 1 || h < 1 || series == null || series.isEmpty() || maxValue <= 0)
            return;
        int subW = w * 2;
        int subH = brailleSubHeight(h, alignToAxis);
        int[][] masks = new int[series.size()][w * h];
        for (int sIdx = 0; sIdx < series.size(); sIdx++) {
            Series s = series.get(sIdx);
            double[] samples = s.samples();
            if (samples == null || samples.length == 0)
                continue;
            boolean suppressFlatZero = s.dashed();
            int count = Math.min(samples.length, subW);
            int pad = subW - count;
            int prevSy = -1;
            for (int sx = 0; sx < subW; sx++) {
                if (sx < pad)
                    continue;
                int si = samples.length - count + sx - pad;
                if (si < 0 || si >= samples.length)
                    continue;
                double v = samples[si];
                if (!Double.isFinite(v)) {
                    prevSy = -1;
                    continue;
                }
                if (suppressFlatZero) {
                    boolean positive = v > 0;
                    boolean touchesPositive = hasPositiveSample(samples, si - 1)
                            || hasPositiveSample(samples, si + 1);
                    if (!positive && !touchesPositive) {
                        prevSy = -1;
                        continue;
                    }
                }
                double ratio = Math.max(0.0, Math.min(1.0, v / maxValue));
                int sy = (int) Math.round(ratio * (subH - 1));
                setBrailleDot(masks[sIdx], w, h, sx, sy);
                if (prevSy >= 0) {
                    if (sy > prevSy + 1) {
                        for (int py = prevSy + 1; py < sy; py++)
                            setBrailleDot(masks[sIdx], w, h, sx, py);
                    } else if (sy < prevSy - 1) {
                        for (int py = sy + 1; py < prevSy; py++)
                            setBrailleDot(masks[sIdx], w, h, sx, py);
                    }
                }
                prevSy = sy;
            }
        }

        for (int row = 0; row < h; row++) {
            double rowRatio = h <= 1 ? 0.5 : (double) (h - 1 - row) / (h - 1);
            for (int col = 0; col < w; col++) {
                int idx = row * w + col;
                int combined = 0;
                int activeCount = 0;
                TextColor firstColor = null;
                TextColor secondColor = null;
                for (int sIdx = 0; sIdx < series.size(); sIdx++) {
                    int m = masks[sIdx][idx];
                    if (m != 0) {
                        combined |= m;
                        Series s = series.get(sIdx);
                        TextColor c = s.gradient() != null ? s.gradient().at(rowRatio) : s.color();
                        if (activeCount == 0)
                            firstColor = c;
                        else if (activeCount == 1)
                            secondColor = c;
                        activeCount++;
                    }
                }
                if (activeCount == 0) {
                    if (guideRows != null && row < guideRows.length && guideRows[row]) {
                        g.setForegroundColor(Theme.gridline());
                        g.putString(x + col, y + row, String.valueOf(GUIDE_CHAR));
                    } else {
                        g.setForegroundColor(Theme.inkMuted());
                        g.putString(x + col, y + row, " ");
                    }
                } else if (activeCount == 1) {
                    g.setForegroundColor(firstColor);
                    g.putString(x + col, y + row, String.valueOf((char) (0x2800 + combined)));
                } else {
                    g.setForegroundColor(Theme.blend(firstColor, secondColor));
                    g.putString(x + col, y + row, String.valueOf((char) (0x2800 + combined)));
                }
            }
        }
    }

    private static void setBrailleDot(int[] mask, int w, int h, int sx, int sy) {
        int col = sx / 2;
        int row = h - 1 - (sy / 4);
        if (col < 0 || col >= w || row < 0 || row >= h)
            return;
        int dot = sy % 4;
        int bit = (sx & 1) == 0 ? LEFT_DOTS[dot] : RIGHT_DOTS[dot];
        mask[row * w + col] |= bit;
    }

    private static double finiteOrZero(double value) {
        return Double.isFinite(value) ? value : 0.0;
    }

    /** Right-aligned sample lookup over the braille half-columns. */
    private static double sampleAt(double[] samples, int position, int pad, int count) {
        if (position < pad) return Double.NaN;
        int index = samples.length - count + position - pad;
        return index >= 0 && index < samples.length ? samples[index] : Double.NaN;
    }

    /** Number of lit dots (0-4) in one braille cell for the given value and row. */
    private static int brailleDots(double value, int row, int height, double maxValue, boolean alignToAxis) {
        if (!Double.isFinite(value) || maxValue <= 0) return 0;
        double ratio = Math.max(0.0, Math.min(1.0, value / maxValue));
        int maxDots = brailleSubHeight(height, alignToAxis);
        int total = alignToAxis
                ? 1 + (int) Math.round(ratio * (maxDots - 1))
                : Math.max(1, (int) Math.round(ratio * maxDots));
        int fromBottom = (height - 1 - row) * 4;
        return Math.max(0, Math.min(4, total - fromBottom));
    }

    private static char brailleChar(int leftDots, int rightDots) {
        int bits = 0;
        for (int i = 0; i < leftDots; i++) bits |= LEFT_DOTS[i];
        for (int i = 0; i < rightDots; i++) bits |= RIGHT_DOTS[i];
        return (char) (0x2800 + bits);
    }

    /** Maps a logical cursor sample to a terminal column, or -1 when hidden/off-screen. */
    private static int cursorColumn(double[] samples, int cursor, int w, boolean braille) {
        if (cursor < 0 || samples == null || samples.length == 0) return -1;
        int capacity = braille ? w * 2 : w;
        int count = Math.min(samples.length, capacity);
        int pad = capacity - count;
        int clamped = Math.max(0, Math.min(samples.length - 1, cursor));
        int position = pad + clamped - (samples.length - count);
        int column = braille ? position / 2 : position;
        return column >= 0 && column < w ? column : -1;
    }

    private static void drawDashedLine(TextGraphics g, int x, int y, int w, int h,
            double[] samples, double maxValue, TextColor color) {
        if (samples == null || samples.length == 0 || maxValue <= 0) return;
        int start = Math.max(0, samples.length - w);
        g.setForegroundColor(color);
        for (int col = 0; col < w; col++) {
            int si = start + col;
            if (si >= samples.length) break;
            double value = samples[si];
            if (!Double.isFinite(value)) continue;
            boolean positive = value > 0;
            boolean touchesPositive = hasPositiveSample(samples, si - 1)
                    || hasPositiveSample(samples, si + 1);
            if (!positive && !touchesPositive) continue;
            double ratio = Math.max(0.0, Math.min(1.0, value / maxValue));
            int filledRows = Math.max(1, (int) Math.round(ratio * h));
            int screenCol = samples.length < w ? w - samples.length + si : col;
            g.putString(x + screenCol, y + h - filledRows, "·");
        }
    }

    /** Whether the sample at {@code index} is present and above zero. */
    private static boolean hasPositiveSample(double[] samples, int index) {
        return index >= 0 && index < samples.length && samples[index] > 0;
    }

    /** Draws the crosshair: dotted column plus a dot on each series's value row. */
    private static void drawMultiCrosshair(TextGraphics g, int x, int y, int h,
            List<Series> series, int cursorIndex, double maxValue) {
        g.setForegroundColor(Theme.accent());
        for (int row = y; row < y + h; row++) g.putString(x, row, "┆");
        if (maxValue <= 0 || h <= 0) return;
        boolean[] dotted = new boolean[h];
        for (Series s : series) {
            double value = cursorValue(s.samples(), cursorIndex);
            if (!Double.isFinite(value)) continue;
            double ratio = Math.max(0, Math.min(1.0, value / maxValue));
            int relRow = h - 1 - (int) Math.round(ratio * (h - 1));
            TextColor markerColor = dotted[relRow] || series.size() == 1 ? Theme.accent() : s.color();
            g.setForegroundColor(markerColor);
            g.putString(x, y + relRow, "●");
            dotted[relRow] = true;
        }
    }

    /** Draws the crosshair: dotted column plus a dot on the sample's value row. */
    private static void drawCrosshair(TextGraphics g, int x, int y, int h,
            double value, double maxValue) {
        g.setForegroundColor(Theme.accent());
        for (int row = y; row < y + h; row++) g.putString(x, row, "┆");
        if (!Double.isNaN(value) && maxValue > 0 && h > 0) {
            double ratio = Math.max(0, Math.min(1.0, value / maxValue));
            int row = y + h - 1 - (int) Math.round(ratio * (h - 1));
            g.putString(x, row, "●");
        }
    }

    private static double cursorValue(double[] samples, int cursor) {
        return samples == null || cursor < 0 || cursor >= samples.length
                ? Double.NaN : samples[cursor];
    }

    /**
     * Draws the x-axis baseline and, when {@code labels} is not null, evenly
     * spaced time labels below it.  Labels that would overlap are skipped.
     */
    private static void drawXAxis(TextGraphics g, int x, int y, int w, String[] labels) {
        g.setForegroundColor(Theme.baseline());
        for (int col = x; col < x + w; col++) g.putString(col, y, "─");
        g.putString(x, y, "└");
        if (labels == null || labels.length == 0 || w < 2) return;
        int lastEnd = x - 2;
        for (int index = 0; index < labels.length; index++) {
            String label = labels[index];
            int anchor = x + Math.round((float) index * (w - 1)
                    / Math.max(1, labels.length - 1));
            int labelX = labelPosition(anchor, label.length(), index, labels.length, x, w);
            if (labelX <= lastEnd + 1) continue;
            Theme.put(g, labelX, y + 1, x + w - labelX, label, Theme.inkMuted());
            g.setForegroundColor(Theme.baseline());
            g.putString(anchor, y, "┴");
            lastEnd = labelX + label.length() - 1;
        }
    }

    /** Aligns the first label left, the last right, and the middle ones centred. */
    private static int labelPosition(int anchor, int length, int index, int count,
            int left, int width) {
        int position;
        if (index == 0)
            position = anchor;
        else if (index == count - 1)
            position = anchor - length + 1;
        else
            position = anchor - length / 2;
        int right = left + width - length;
        return Math.max(left, Math.min(right, position));
    }

    private static void drawBlockColumn(
            TextGraphics g, int x, int y, int h, double value, double maxValue,
            TextColor color, Theme.Gradient gradient) {
        if (maxValue <= 0) return;
        double ratio = Math.max(0, Math.min(1.0, value / maxValue));
        int filledRows = (int) Math.round(ratio * h);
        if (gradient == null)
            g.setForegroundColor(color);
        for (int row = 0; row < h; row++) {
            int plotRow = y + h - 1 - row; // bottom-up
            if (row < filledRows) {
                if (gradient != null) {
                    double rowRatio = h <= 1 ? ratio : (double) row / (h - 1);
                    g.setForegroundColor(gradient.at(rowRatio));
                }
                g.putString(x, plotRow, "█");
            }
        }
    }

}
