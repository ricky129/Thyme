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

    /** Braille bits for the left and right column of a 2x4 cell, bottom-up. */
    private static final int[] LEFT_DOTS = {0x40, 0x04, 0x02, 0x01};
    private static final int[] RIGHT_DOTS = {0x80, 0x20, 0x10, 0x08};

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
        int plotX = x + Y_AXIS_WIDTH;
        int plotY = y + 1; // row 0 = title
        int plotW = w - Y_AXIS_WIDTH;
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
        drawYAxis(g, x, plotY, plotH, maxValue, unit);

        // ── Plot area ───────────────────────────────────────────────────────
        drawPlot(g, plotX, plotY, plotW, plotH, samples, maxValue, color, gradient, cursorIndex, braille);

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
            drawPlot(g, x, y, w, h, samples, maxValue, color, gradient, -1, braille);
            return;
        }

        int plotX = x + Y_AXIS_WIDTH;
        int plotY = y;
        int plotW = w - Y_AXIS_WIDTH;
        boolean showXLabels = xLabels != null && xLabels.length > 0 && h >= 7;
        int plotH = h - X_AXIS_HEIGHT - (showXLabels ? X_LABEL_HEIGHT : 0);
        if (plotW < 2 || plotH < 1) return;

        drawYAxis(g, x, plotY, plotH, maxValue, unit);
        drawPlot(g, plotX, plotY, plotW, plotH, samples, maxValue, color, gradient, -1, braille);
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
            for (Series value : series) {
                drawSeries(g, x, y, w, h, value, maxValue, braille);
            }
            return;
        }

        int plotX = x + Y_AXIS_WIDTH;
        int plotW = w - Y_AXIS_WIDTH;
        boolean showXLabels = xLabels != null && xLabels.length > 0 && h >= 7;
        int plotH = h - X_AXIS_HEIGHT - (showXLabels ? X_LABEL_HEIGHT : 0);
        if (plotW < 2 || plotH < 1) return;

        drawYAxis(g, x, y, plotH, maxValue, unit);
        for (Series value : series) {
            drawSeries(g, plotX, y, plotW, plotH, value, maxValue, braille);
        }
        drawXAxis(g, plotX, y + plotH, plotW, showXLabels ? xLabels : null);
    }

    private static void drawSeries(TextGraphics g, int x, int y, int w, int h,
            Series value, double maxValue, boolean braille) {
        if (value.dashed()) {
            drawDashedLine(g, x, y, w, h, value.samples(), maxValue, value.color());
        } else {
            drawPlot(g, x, y, w, h, value.samples(), maxValue, value.color(), value.gradient(), -1, braille);
        }
    }

    /**
     * Number of samples a compact border-titled chart can display.
     */
    public static int compactSampleCapacity(int chartWidth, int chartHeight, boolean braille) {
        int plotWidth = chartHeight >= 4 && chartWidth >= 10
                ? Math.max(1, chartWidth - Y_AXIS_WIDTH)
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
        int plotX = x + Y_AXIS_WIDTH;
        int plotY = y + 1;
        int plotW = w - Y_AXIS_WIDTH;
        boolean showXLabels = xLabels != null && xLabels.length > 0 && h >= 6;
        int plotH = h - 1 - X_AXIS_HEIGHT - (showXLabels ? X_LABEL_HEIGHT : 0);
        if (plotW < 2 || plotH < 1) return;
        Theme.put(g, x, y, w, title == null ? "" : title, Theme.ink(), true);
        if (coverageNote != null) {
            int noteX = Math.max(x + (title == null ? 0 : title.length()) + 1,
                    x + w - coverageNote.length());
            Theme.put(g, noteX, y, Math.max(0, x + w - noteX), coverageNote, Theme.inkMuted());
        }
        drawYAxis(g, x, plotY, plotH, maxValue, unit);
        for (Series value : series) {
            if (value.dashed()) {
                drawDashedLine(g, plotX, plotY, plotW, plotH, value.samples(), maxValue, value.color());
            } else {
                drawPlot(g, plotX, plotY, plotW, plotH, value.samples(), maxValue,
                        value.color(), value.gradient(), -1, braille);
            }
        }
        int column = cursorColumn(series.get(0).samples(), cursorIndex, plotW, braille);
        if (column >= 0) {
            drawCrosshair(g, plotX + column, plotY, plotH,
                    cursorValue(series.get(0).samples(), cursorIndex), maxValue);
        }
        drawXAxis(g, plotX, plotY + plotH, plotW, showXLabels ? xLabels : null);
    }

    // -------------------------------------------------------------------------
    // Internal helpers
    // -------------------------------------------------------------------------

    private static void drawYAxis(
            TextGraphics g, int x, int y, int plotH, double maxValue, String unit) {
        // Top label
        String top = formatAxisLabel(maxValue, unit);
        Theme.put(g, x, y, Y_AXIS_WIDTH, top, Theme.inkMuted());
        // Middle label
        if (plotH > 2) {
            String mid = formatAxisLabel(maxValue / 2, unit);
            Theme.put(g, x, y + plotH / 2, Y_AXIS_WIDTH, mid, Theme.inkMuted());
        }
        // Bottom label (0)
        Theme.put(g, x, y + plotH - 1, Y_AXIS_WIDTH, "0" + unit, Theme.inkMuted());
    }

    private static String formatAxisLabel(double value, String unit) {
        String suffix = unit != null ? unit : "";
        if (value >= 1000) return String.format(Locale.ROOT, "%.1fk%s", value / 1000, suffix);
        if (value >= 10 || value == Math.rint(value)) {
            return Math.round(value) + suffix;
        }
        if (value >= 1) return String.format(Locale.ROOT, "%.1f%s", value, suffix);
        // Sub-unit maxima with a long unit (e.g. "M/s") would overflow the axis column.
        if (suffix.length() >= 3) return "<1" + suffix;
        return String.format(Locale.ROOT, "%.2f%s", value, suffix);
    }

    /**
     * Number of samples a chart of the given total width can display.
     * Braille cells hold two samples per terminal column.
     */
    public static int sampleCapacity(int chartWidth, boolean braille) {
        int plotWidth = Math.max(1, chartWidth - Y_AXIS_WIDTH);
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
            boolean braille) {

        if (samples == null || samples.length == 0) {
            String msg = "waiting for samples";
            int px = x + Math.max(0, (w - msg.length()) / 2);
            Theme.put(g, px, y + h / 2, w - (px - x), msg, Theme.inkMuted());
            return;
        }

        if (braille) {
            drawBraillePlot(g, x, y, w, h, samples, maxValue, color, gradient);
        } else {
            drawBlockPlot(g, x, y, w, h, samples, maxValue, color, gradient);
        }

        if (cursorIndex >= 0) {
            int column = cursorColumn(samples, cursorIndex, w, braille);
            if (column >= 0) {
                drawCrosshair(g, x + column, y, h,
                        cursorValue(samples, cursorIndex), maxValue);
            }
        }
    }

    /** Solid block fill used when the terminal cannot render braille. */
    private static void drawBlockPlot(TextGraphics g, int x, int y, int w, int h,
            double[] samples, double maxValue, TextColor color, Theme.Gradient gradient) {
        int start = Math.max(0, samples.length - w);
        for (int col = 0; col < w; col++) {
            int si = start + col;
            if (si >= samples.length) break;
            if (!Double.isNaN(samples[si])) {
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
            double[] samples, double maxValue, TextColor color, Theme.Gradient gradient) {
        int capacity = w * 2;
        int count = Math.min(samples.length, capacity);
        int pad = capacity - count;
        if (gradient != null && h == 1) {
            for (int col = 0; col < w; col++) {
                double left = sampleAt(samples, col * 2, pad, count);
                double right = sampleAt(samples, col * 2 + 1, pad, count);
                int leftDots = brailleDots(left, 0, 1, maxValue);
                int rightDots = brailleDots(right, 0, 1, maxValue);
                if (leftDots == 0 && rightDots == 0) {
                    continue;
                }
                double peak = Math.max(finiteOrZero(left), finiteOrZero(right));
                double ratio = maxValue > 0 ? Math.max(0.0, Math.min(1.0, peak / maxValue)) : 0.0;
                g.setForegroundColor(gradient.at(ratio));
                g.putString(x + col, y, String.valueOf(brailleChar(leftDots, rightDots)));
            }
            return;
        }
        if (gradient == null) {
            g.setForegroundColor(color);
        }
        char[] rowChars = new char[w];
        for (int row = 0; row < h; row++) {
            if (gradient != null) {
                double rowRatio = (double) (h - 1 - row) / (h - 1);
                g.setForegroundColor(gradient.at(rowRatio));
            }
            for (int col = 0; col < w; col++) {
                double left = sampleAt(samples, col * 2, pad, count);
                double right = sampleAt(samples, col * 2 + 1, pad, count);
                int leftDots = brailleDots(left, row, h, maxValue);
                int rightDots = brailleDots(right, row, h, maxValue);
                rowChars[col] = leftDots == 0 && rightDots == 0
                        ? ' ' : brailleChar(leftDots, rightDots);
            }
            g.putString(x, y + row, new String(rowChars));
        }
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
    private static int brailleDots(double value, int row, int height, double maxValue) {
        if (Double.isNaN(value) || maxValue <= 0) return 0;
        double ratio = Math.max(0, Math.min(1.0, value / maxValue));
        int total = Math.max(1, (int) Math.round(ratio * height * 4));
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
            if (Double.isNaN(value)) continue;
            boolean positive = value > 0;
            boolean touchesPositive = hasPositiveSample(samples, si - 1)
                    || hasPositiveSample(samples, si + 1);
            if (!positive && !touchesPositive) continue;
            int filledRows = Math.max(1, (int) Math.round(value / maxValue * h));
            int screenCol = samples.length < w ? w - samples.length + si : col;
            g.putString(x + screenCol, y + h - filledRows, "·");
        }
    }

    /** Whether the sample at {@code index} is present and above zero. */
    private static boolean hasPositiveSample(double[] samples, int index) {
        return index >= 0 && index < samples.length && samples[index] > 0;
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
        if (index == 0) {
            position = anchor;
        } else if (index == count - 1) {
            position = anchor - length + 1;
        } else {
            position = anchor - length / 2;
        }
        int right = left + width - length;
        return Math.max(left, Math.min(right, position));
    }

    private static void drawBlockColumn(
            TextGraphics g, int x, int y, int h, double value, double maxValue,
            TextColor color, Theme.Gradient gradient) {
        if (maxValue <= 0) return;
        double ratio = Math.max(0, Math.min(1.0, value / maxValue));
        int filledRows = (int) Math.round(ratio * h);
        if (gradient == null) {
            g.setForegroundColor(color);
        }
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
