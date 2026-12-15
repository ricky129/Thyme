package com.ricky.thyme.ui;

import com.googlecode.lanterna.SGR;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.graphics.TextGraphics;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Central multi-palette theme, 3-stop RGB gradients, thresholds, border
 * characters and colour-capability detection for the Thyme TUI.
 *
 * <p>All colour constants are defined here once; no other class should
 * instantiate {@link TextColor.RGB} directly.  {@link #page()} and
 * {@link #surface()} default to {@link TextColor.ANSI#DEFAULT} so the
 * terminal's own background and transparency shine through cleanly.
 * When {@code NO_COLOR} is set or the terminal does not advertise truecolor,
 * colours fall back to 256-colour ANSI approximations, then to 16-colour ANSI.</p>
 */
public final class Theme {

    // -------------------------------------------------------------------------
    // Capability detection
    // -------------------------------------------------------------------------

    /** Whether the terminal supports 24-bit (truecolor) colour. */
    public static final boolean TRUECOLOR;
    /** Whether the terminal supports the 256-colour indexed palette. */
    public static final boolean INDEXED_256;
    /** Whether colour output is suppressed (NO_COLOR env var is set). */
    public static final boolean NO_COLOR;
    /**
     * Whether the terminal can render braille characters.  The Linux kernel
     * console and dumb terminals cannot; charts fall back to block glyphs
     * there.
     */
    public static final boolean BRAILLE;

    static {
        NO_COLOR = System.getenv("NO_COLOR") != null;
        String colorterm = System.getenv("COLORTERM");
        String term = System.getenv("TERM");
        String normalizedTerm = term == null ? "" : term.toLowerCase(Locale.ROOT);
        TRUECOLOR = !NO_COLOR
                && ((colorterm != null && ("truecolor".equalsIgnoreCase(colorterm)
                        || "24bit".equalsIgnoreCase(colorterm)))
                        || normalizedTerm.contains("direct"));
        INDEXED_256 = !NO_COLOR && !TRUECOLOR && normalizedTerm.contains("256color");
        BRAILLE = !"dumb".equals(normalizedTerm) && !"linux".equals(normalizedTerm);
    }

    // -------------------------------------------------------------------------
    // Presets & Gradients
    // -------------------------------------------------------------------------

    /** Curated low-glare colour presets selectable via {@code THYME_THEME} or {@code t}. */
    public enum Preset {
        WARM_EARTH("Warm Earth", "warm"),
        BOTANICAL_THYME("Botanical", "thyme"),
        QUIET_INSTRUMENT("Quiet", "quiet");

        private final String label;
        private final String key;

        Preset(String label, String key) {
            this.label = label;
            this.key = key;
        }

        public String label() {
            return label;
        }

        public String key() {
            return key;
        }

        public Preset next() {
            Preset[] values = values();
            return values[(ordinal() + 1) % values.length];
        }

        /**
         * Parses a preset name from {@code THYME_THEME} or user input,
         * defaulting to {@link #WARM_EARTH}.
         */
        public static Preset parse(String raw) {
            if (raw == null || raw.isBlank())
                return WARM_EARTH;
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "thyme", "botanical", "botanical-thyme" -> BOTANICAL_THYME;
                case "quiet", "mono", "monochrome", "quiet-instrument" -> QUIET_INSTRUMENT;
                default -> WARM_EARTH;
            };
        }
    }

    /** RGB colour triplet for gradient stops. */
    public record Rgb(int r, int g, int b) { }

    /** Three-stop colour gradient ({@code low → mid → high}) with 16-colour fallbacks. */
    public record Gradient(
            Rgb low,
            Rgb mid,
            Rgb high,
            TextColor lowFallback,
            TextColor midFallback,
            TextColor highFallback) {

        /** Evaluates the gradient at {@code ratio} in {@code [0.0, 1.0]}. */
        public TextColor at(double ratio) {
            return testGradientColor(this, ratio, TRUECOLOR, INDEXED_256, NO_COLOR);
        }
    }

    private record Palette(
            TextColor page,
            TextColor surface,
            TextColor raised,
            TextColor hairline,
            TextColor baseline,
            TextColor gridline,
            TextColor overlayBorder,
            TextColor ink,
            TextColor inkSecondary,
            TextColor inkMuted,
            TextColor primary,
            TextColor secondary,
            TextColor cpuSeries,
            TextColor memorySeries,
            TextColor gpuSeries,
            TextColor ioSeries,
            TextColor swapSeries,
            TextColor warm,
            TextColor netRxSeries,
            TextColor netTxSeries,
            TextColor accent,
            TextColor good,
            TextColor critical,
            Gradient cpuGradient,
            Gradient memoryGradient,
            Gradient gpuGradient,
            Gradient ioGradient,
            Gradient netRxGradient,
            Gradient severityGradient) { }

    private static final Map<Preset, Palette> PALETTES = buildPalettes();
    private static final AtomicReference<Preset> ACTIVE =
            new AtomicReference<>(Preset.parse(System.getenv("THYME_THEME")));

    private static Map<Preset, Palette> buildPalettes() {
        Map<Preset, Palette> map = new EnumMap<>(Preset.class);
        map.put(Preset.WARM_EARTH, buildWarmEarth());
        map.put(Preset.BOTANICAL_THYME, buildBotanicalThyme());
        map.put(Preset.QUIET_INSTRUMENT, buildQuietInstrument());
        return Map.copyOf(map);
    }

    private static Palette buildWarmEarth() {
        TextColor memory = color(0x8c, 0xb8, 0xd4, TextColor.ANSI.BLUE);
        TextColor io = color(0x8f, 0xc7, 0x83, TextColor.ANSI.GREEN);
        return new Palette(
                TextColor.ANSI.DEFAULT,
                TextColor.ANSI.DEFAULT,
                color(0x2b, 0x29, 0x26, TextColor.ANSI.BLACK_BRIGHT),
                color(0x8c, 0x83, 0x72, TextColor.ANSI.BLACK_BRIGHT),
                color(0x9a, 0x91, 0x81, TextColor.ANSI.BLACK_BRIGHT),
                color(0x52, 0x4d, 0x45, TextColor.ANSI.BLACK_BRIGHT),
                color(0x96, 0x8d, 0x7d, TextColor.ANSI.WHITE),
                color(0xef, 0xe7, 0xd5, TextColor.ANSI.WHITE_BRIGHT),
                color(0xc4, 0xbb, 0xa9, TextColor.ANSI.WHITE),
                color(0xa3, 0x9a, 0x8c, TextColor.ANSI.BLACK_BRIGHT),
                memory,
                io,
                color(0x93, 0xc4, 0x8b, TextColor.ANSI.GREEN),
                memory,
                color(0xb9, 0x9a, 0xd0, TextColor.ANSI.CYAN),
                io,
                color(0xb8, 0xad, 0x98, TextColor.ANSI.WHITE),
                color(0xe8, 0xa0, 0x5f, TextColor.ANSI.YELLOW),
                color(0x6f, 0xc4, 0xb8, TextColor.ANSI.CYAN),
                color(0xe0, 0xa4, 0x70, TextColor.ANSI.YELLOW),
                color(0xe0, 0xc0, 0x70, TextColor.ANSI.YELLOW),
                io,
                color(0xe8, 0x74, 0x74, TextColor.ANSI.RED),
                new Gradient(new Rgb(0x8f, 0xcf, 0x8f), new Rgb(0xdc, 0xc0, 0x70), new Rgb(0xe8, 0x80, 0x5f),
                        TextColor.ANSI.GREEN, TextColor.ANSI.YELLOW, TextColor.ANSI.RED),
                new Gradient(new Rgb(0x7f, 0xb4, 0xd6), new Rgb(0xb4, 0xc8, 0x8f), new Rgb(0xe8, 0x98, 0x5f),
                        TextColor.ANSI.CYAN, TextColor.ANSI.GREEN, TextColor.ANSI.YELLOW),
                new Gradient(new Rgb(0xb4, 0x9a, 0xd8), new Rgb(0xe0, 0xb0, 0x70), new Rgb(0xe8, 0x70, 0x5f),
                        TextColor.ANSI.GREEN, TextColor.ANSI.YELLOW, TextColor.ANSI.RED),
                new Gradient(new Rgb(0x8f, 0xc7, 0x83), new Rgb(0xd8, 0xc0, 0x70), new Rgb(0xe8, 0x8a, 0x60),
                        TextColor.ANSI.GREEN, TextColor.ANSI.YELLOW, TextColor.ANSI.RED),
                new Gradient(new Rgb(0x6f, 0xc4, 0xb8), new Rgb(0xa8, 0xd0, 0x90), new Rgb(0xe0, 0xc0, 0x70),
                        TextColor.ANSI.CYAN, TextColor.ANSI.GREEN, TextColor.ANSI.YELLOW),
                new Gradient(new Rgb(0x8f, 0xc7, 0x83), new Rgb(0xe8, 0xa0, 0x5f), new Rgb(0xe8, 0x74, 0x74),
                        TextColor.ANSI.GREEN, TextColor.ANSI.YELLOW, TextColor.ANSI.RED));
    }

    private static Palette buildBotanicalThyme() {
        TextColor memory = color(0x6a, 0x9f, 0xe0, TextColor.ANSI.BLUE);
        TextColor io = color(0x7f, 0xcf, 0x98, TextColor.ANSI.GREEN);
        return new Palette(
                TextColor.ANSI.DEFAULT,
                TextColor.ANSI.DEFAULT,
                color(0x23, 0x2a, 0x2e, TextColor.ANSI.BLACK_BRIGHT),
                color(0x7f, 0x95, 0xa3, TextColor.ANSI.BLACK_BRIGHT),
                color(0x8f, 0xa3, 0xb0, TextColor.ANSI.BLACK_BRIGHT),
                color(0x43, 0x52, 0x5b, TextColor.ANSI.BLACK_BRIGHT),
                color(0x8c, 0x9a, 0xa6, TextColor.ANSI.WHITE),
                color(0xea, 0xef, 0xf3, TextColor.ANSI.WHITE_BRIGHT),
                color(0xb8, 0xc2, 0xcc, TextColor.ANSI.WHITE),
                color(0x92, 0xa0, 0xab, TextColor.ANSI.BLACK_BRIGHT),
                memory,
                io,
                color(0x6f, 0xcf, 0x9f, TextColor.ANSI.GREEN),
                memory,
                color(0x5f, 0xc4, 0xcc, TextColor.ANSI.CYAN),
                io,
                color(0x9a, 0xae, 0xcc, TextColor.ANSI.BLUE),
                color(0xf0, 0xb0, 0x70, TextColor.ANSI.YELLOW),
                color(0x5f, 0xcf, 0xc6, TextColor.ANSI.CYAN),
                color(0xf0, 0xb0, 0x80, TextColor.ANSI.YELLOW),
                color(0xa6, 0xe0, 0xb8, TextColor.ANSI.GREEN),
                color(0x7f, 0xd4, 0x98, TextColor.ANSI.GREEN),
                color(0xf0, 0x84, 0x94, TextColor.ANSI.RED),
                new Gradient(new Rgb(0x6f, 0xcf, 0x9f), new Rgb(0xa6, 0xdc, 0xb4), new Rgb(0xf0, 0xb0, 0x70),
                        TextColor.ANSI.GREEN, TextColor.ANSI.CYAN, TextColor.ANSI.YELLOW),
                new Gradient(new Rgb(0x6a, 0x9f, 0xe0), new Rgb(0x9c, 0xc4, 0xf0), new Rgb(0xf0, 0xa0, 0x80),
                        TextColor.ANSI.BLUE, TextColor.ANSI.CYAN, TextColor.ANSI.YELLOW),
                new Gradient(new Rgb(0x5f, 0xc4, 0xcc), new Rgb(0x9c, 0xc0, 0xd8), new Rgb(0xf0, 0x8a, 0x7a),
                        TextColor.ANSI.CYAN, TextColor.ANSI.WHITE, TextColor.ANSI.RED),
                new Gradient(new Rgb(0x7f, 0xcf, 0x98), new Rgb(0xb0, 0xdc, 0x94), new Rgb(0xf0, 0xc8, 0x70),
                        TextColor.ANSI.GREEN, TextColor.ANSI.GREEN, TextColor.ANSI.YELLOW),
                new Gradient(new Rgb(0x5f, 0xcf, 0xc6), new Rgb(0x90, 0xe0, 0xc0), new Rgb(0xf0, 0xc8, 0x78),
                        TextColor.ANSI.CYAN, TextColor.ANSI.GREEN, TextColor.ANSI.YELLOW),
                new Gradient(new Rgb(0x7f, 0xd4, 0x98), new Rgb(0xf0, 0xb0, 0x70), new Rgb(0xf0, 0x84, 0x94),
                        TextColor.ANSI.GREEN, TextColor.ANSI.YELLOW, TextColor.ANSI.RED));
    }

    private static Palette buildQuietInstrument() {
        TextColor neutralSeries = color(0xab, 0xb5, 0xae, TextColor.ANSI.WHITE);
        TextColor good = color(0x86, 0xa6, 0x86, TextColor.ANSI.GREEN);
        Gradient thermal = new Gradient(
                new Rgb(0x9c, 0xb0, 0xa6), new Rgb(0xd0, 0xc4, 0x88), new Rgb(0xf0, 0x8a, 0x68),
                TextColor.ANSI.WHITE, TextColor.ANSI.YELLOW, TextColor.ANSI.RED);
        return new Palette(
                TextColor.ANSI.DEFAULT,
                TextColor.ANSI.DEFAULT,
                color(0x29, 0x29, 0x27, TextColor.ANSI.BLACK_BRIGHT),
                color(0x8f, 0x8d, 0x86, TextColor.ANSI.BLACK_BRIGHT),
                color(0x9d, 0x9b, 0x94, TextColor.ANSI.BLACK_BRIGHT),
                color(0x50, 0x4e, 0x4a, TextColor.ANSI.BLACK_BRIGHT),
                color(0x8f, 0x8d, 0x86, TextColor.ANSI.WHITE),
                color(0xe8, 0xe6, 0xe0, TextColor.ANSI.WHITE_BRIGHT),
                color(0xbc, 0xba, 0xb3, TextColor.ANSI.WHITE),
                color(0x98, 0x96, 0x8f, TextColor.ANSI.BLACK_BRIGHT),
                neutralSeries,
                good,
                neutralSeries,
                neutralSeries,
                neutralSeries,
                neutralSeries,
                color(0x7d, 0x7b, 0x76, TextColor.ANSI.BLACK_BRIGHT),
                color(0xcf, 0xa0, 0x65, TextColor.ANSI.YELLOW),
                neutralSeries,
                color(0xb5, 0x9a, 0x78, TextColor.ANSI.YELLOW),
                color(0xe8, 0xe6, 0xe0, TextColor.ANSI.WHITE),
                good,
                color(0xcc, 0x6b, 0x6b, TextColor.ANSI.RED),
                thermal,
                thermal,
                thermal,
                thermal,
                thermal,
                new Gradient(new Rgb(0x86, 0xa6, 0x86), new Rgb(0xcf, 0xa0, 0x65), new Rgb(0xcc, 0x6b, 0x6b),
                        TextColor.ANSI.GREEN, TextColor.ANSI.YELLOW, TextColor.ANSI.RED));
    }

    // -------------------------------------------------------------------------
    // Active preset & role accessors
    // -------------------------------------------------------------------------

    public static Preset preset() {
        return ACTIVE.get();
    }

    public static void setPreset(Preset preset) {
        if (preset != null)
            ACTIVE.set(preset);
    }

    public static Preset nextPreset() {
        return ACTIVE.updateAndGet(Preset::next);
    }

    private static Palette current() {
        return PALETTES.get(ACTIVE.get());
    }

    public static TextColor page()          { return current().page(); }
    public static TextColor surface()       { return current().surface(); }
    public static TextColor raised()        { return current().raised(); }
    public static TextColor hairline()      { return current().hairline(); }
    public static TextColor baseline()      { return current().baseline(); }
    public static TextColor gridline()      { return current().gridline(); }
    public static TextColor overlayBorder() { return current().overlayBorder(); }
    public static TextColor ink()           { return current().ink(); }
    public static TextColor inkSecondary()  { return current().inkSecondary(); }
    public static TextColor inkMuted()      { return current().inkMuted(); }
    public static TextColor primary()       { return current().primary(); }
    public static TextColor secondary()     { return current().secondary(); }
    public static TextColor cpuSeries()     { return current().cpuSeries(); }
    public static TextColor memorySeries()  { return current().memorySeries(); }
    public static TextColor gpuSeries()     { return current().gpuSeries(); }
    public static TextColor ioSeries()      { return current().ioSeries(); }
    public static TextColor swapSeries()    { return current().swapSeries(); }
    public static TextColor warm()          { return current().warm(); }
    public static TextColor netRxSeries()   { return current().netRxSeries(); }
    public static TextColor netTxSeries()   { return current().netTxSeries(); }
    public static TextColor accent()        { return current().accent(); }
    public static TextColor good()          { return current().good(); }
    public static TextColor critical()      { return current().critical(); }

    public static Gradient cpuGradient()    { return current().cpuGradient(); }
    public static Gradient memoryGradient() { return current().memoryGradient(); }
    public static Gradient gpuGradient()    { return current().gpuGradient(); }
    public static Gradient ioGradient()     { return current().ioGradient(); }
    public static Gradient netRxGradient()  { return current().netRxGradient(); }

    // -------------------------------------------------------------------------
    // Thresholds
    // -------------------------------------------------------------------------

    /** Warning threshold for CPU / RAM / GPU utilisation (%). */
    public static final double CPU_RAM_GPU_WARN = 80.0;
    /** Critical threshold for CPU / RAM / GPU utilisation (%). */
    public static final double CPU_RAM_GPU_CRIT = 95.0;

    /** Low baseline for filesystem utilisation (%) below which the colour stays {@link #good()}. */
    public static final double FS_LOW = 50.0;
    /** Warning threshold for filesystem utilisation (%). */
    public static final double FS_WARN = 85.0;
    /** Critical threshold for filesystem utilisation (%). */
    public static final double FS_CRIT = 95.0;

    /** Cool baseline for temperature (°C) below which the colour stays {@link #good()}. */
    public static final double TEMP_COOL = 40.0;
    /** Warning threshold for temperature (°C). */
    public static final double TEMP_WARN = 80.0;
    /** Critical threshold for temperature (°C). */
    public static final double TEMP_CRIT = 90.0;

    /** Low baseline for disk latency (ms) below which the colour stays {@link #good()}. */
    public static final double LATENCY_LOW = 1.0;
    /** Warning threshold for disk latency (ms). */
    public static final double LATENCY_WARN = 15.0;
    /** Critical threshold for disk latency (ms). */
    public static final double LATENCY_CRIT = 50.0;

    // -------------------------------------------------------------------------
    // Border characters (rounded set)
    // -------------------------------------------------------------------------

    public static final char TL = '╭'; // top-left
    public static final char TR = '╮'; // top-right
    public static final char BL = '╰'; // bottom-left
    public static final char BR = '╯'; // bottom-right
    public static final char H  = '─'; // horizontal
    public static final char V  = '│'; // vertical

    // -------------------------------------------------------------------------
    // Semantic colour helpers
    // -------------------------------------------------------------------------

    /**
     * Returns the colour for a CPU / RAM / GPU utilisation value.
     *
     * @param percent utilisation in [0, 100], or {@code null} if unavailable
     * @return {@link #critical()}, {@link #warm()} or {@link #ink()}
     */
    public static TextColor utilizationColor(Double percent) {
        if (percent == null) return inkMuted();
        if (percent >= CPU_RAM_GPU_CRIT) return critical();
        if (percent >= CPU_RAM_GPU_WARN) return warm();
        return good();
    }

    /**
     * Returns a continuous severity colour for a filesystem space usage
     * percentage, smoothly progressing from {@link #good()} at {@link #FS_LOW}
     * through {@link #warm()} at {@link #FS_WARN} to {@link #critical()} at
     * {@link #FS_CRIT}.
     *
     * @param usedPercent used space percentage in [0, 100], or {@code null} if unavailable
     * @return interpolated severity colour, or {@link #inkMuted()} if unavailable
     */
    public static TextColor filesystemColor(Double usedPercent) {
        if (usedPercent == null || !Double.isFinite(usedPercent)) return inkMuted();
        return current().severityGradient().at(severityRatio(usedPercent, FS_LOW, FS_WARN, FS_CRIT));
    }

    static TextColor testFilesystemColor(
            Double usedPercent, boolean truecolor, boolean indexed256, boolean noColor) {
        if (usedPercent == null || !Double.isFinite(usedPercent)) return inkMuted();
        return testGradientColor(current().severityGradient(),
                severityRatio(usedPercent, FS_LOW, FS_WARN, FS_CRIT),
                truecolor, indexed256, noColor);
    }

    /**
     * Returns a continuous severity colour for a temperature value, smoothly
     * progressing from {@link #good()} at {@link #TEMP_COOL} through
     * {@link #warm()} at {@link #TEMP_WARN} to {@link #critical()} at
     * {@link #TEMP_CRIT}.
     *
     * @param celsius temperature in °C, or {@code null} if unavailable
     * @return interpolated severity colour, or {@link #inkMuted()} if unavailable
     */
    public static TextColor temperatureColor(Double celsius) {
        if (celsius == null || !Double.isFinite(celsius)) return inkMuted();
        return current().severityGradient().at(severityRatio(celsius, TEMP_COOL, TEMP_WARN, TEMP_CRIT));
    }

    /**
     * Returns a continuous severity colour for a disk latency value, smoothly
     * progressing from {@link #good()} at {@link #LATENCY_LOW} through
     * {@link #warm()} at {@link #LATENCY_WARN} to {@link #critical()} at
     * {@link #LATENCY_CRIT}.
     *
     * @param millis latency in milliseconds, or {@code null} if unavailable
     * @return interpolated severity colour, or {@link #inkMuted()} if unavailable
     */
    public static TextColor latencyColor(Double millis) {
        if (millis == null || !Double.isFinite(millis)) return inkMuted();
        return current().severityGradient().at(severityRatio(millis, LATENCY_LOW, LATENCY_WARN, LATENCY_CRIT));
    }

    static TextColor testTemperatureColor(
            Double celsius, boolean truecolor, boolean indexed256, boolean noColor) {
        if (celsius == null || !Double.isFinite(celsius)) return inkMuted();
        return testGradientColor(current().severityGradient(),
                severityRatio(celsius, TEMP_COOL, TEMP_WARN, TEMP_CRIT),
                truecolor, indexed256, noColor);
    }

    static TextColor testLatencyColor(
            Double millis, boolean truecolor, boolean indexed256, boolean noColor) {
        if (millis == null || !Double.isFinite(millis)) return inkMuted();
        return testGradientColor(current().severityGradient(),
                severityRatio(millis, LATENCY_LOW, LATENCY_WARN, LATENCY_CRIT),
                truecolor, indexed256, noColor);
    }

    private static double severityRatio(double value, double low, double warn, double crit) {
        if (!Double.isFinite(value) || value <= low) return 0.0;
        if (value >= crit) return 1.0;
        if (value <= warn) return 0.5 * (value - low) / (warn - low);
        return 0.5 + 0.5 * (value - warn) / (crit - warn);
    }

    /**
     * Blends two series colours for cells where two overlapped curves intersect.
     * Uses a lifted RGB midpoint in truecolor/256-colour terminals and falls back
     * to {@link #ink()} in 16-colour mode.
     */
    public static TextColor blend(TextColor a, TextColor b) {
        if (NO_COLOR) return TextColor.ANSI.DEFAULT;
        if (a == null) return b != null ? b : ink();
        if (b == null) return a;
        if (a instanceof TextColor.RGB ra && b instanceof TextColor.RGB rb) {
            int r = Math.min(255, ((ra.getRed() + rb.getRed()) / 2) + 24);
            int g = Math.min(255, ((ra.getGreen() + rb.getGreen()) / 2) + 24);
            int bl = Math.min(255, ((ra.getBlue() + rb.getBlue()) / 2) + 24);
            if (TRUECOLOR) return new TextColor.RGB(r, g, bl);
            if (INDEXED_256) return new TextColor.Indexed(nearest256(r, g, bl));
            return ink();
        }
        return ink();
    }

    // -------------------------------------------------------------------------
    // Drawing helpers
    // -------------------------------------------------------------------------

    /**
     * Writes {@code text} at {@code (x, y)}, clipping to {@code maxWidth}
     * columns.
     */
    public static void put(TextGraphics g, int x, int y, int maxWidth, String text, TextColor color) {
        put(g, x, y, maxWidth, text, color, false);
    }

    /**
     * Like {@link #put(TextGraphics, int, int, int, String, TextColor)} but
     * also applies {@link SGR#BOLD} when {@code bold} is {@code true}.
     */
    public static void put(
            TextGraphics g, int x, int y, int maxWidth, String text, TextColor color, boolean bold) {
        if (maxWidth <= 0 || text == null || text.isEmpty()) return;
        String sanitized = sanitize(text);
        String clipped = clipToWidth(sanitized, maxWidth);
        g.setForegroundColor(color);
        if (bold)
            g.putString(x, y, clipped, SGR.BOLD);
        else
            g.putString(x, y, clipped);
    }

    private static final java.util.regex.Pattern ANSI_ESCAPE =
            java.util.regex.Pattern.compile("\\u001B\\[[;?0-9]*[a-zA-Z]");

    /**
     * Strips ANSI escape sequences and non-printable control characters (except basic space)
     * so that Lanterna does not throw {@link IllegalArgumentException} on control chars like 0x1b.
     */
    public static String sanitize(String text) {
        if (text == null || text.isEmpty())
            return "";
        String stripped = ANSI_ESCAPE.matcher(text).replaceAll("");
        StringBuilder sb = new StringBuilder(stripped.length());
        for (int i = 0; i < stripped.length(); i++) {
            char c = stripped.charAt(i);
            if (c == '\t')
                sb.append("    ");
            else if (c >= 32 && c != 127)
                sb.append(c);
        }
        return sb.toString();
    }

    /**
     * Clips {@code text} to at most {@code maxWidth} terminal columns,
     * appending {@code …} if truncation occurred.
     */
    public static String clipToWidth(String text, int maxWidth) {
        if (text == null) return "";
        if (maxWidth <= 0) return "";
        int[] codePoints = text.codePoints().toArray();
        if (codePoints.length <= maxWidth) return text;
        if (maxWidth == 1) return new String(codePoints, 0, 1);
        int take = maxWidth - 1;
        return new String(codePoints, 0, take) + "…";
    }

    /**
     * Draws a rounded panel border at the given position and size.
     * The interior is not cleared.
     */
    public static void drawPanel(TextGraphics g, int x, int y, int w, int h, TextColor color) {
        if (w < 2 || h < 2) return;
        g.setForegroundColor(color);
        g.putString(x, y, String.valueOf(TL));
        if (w > 2)
            g.putString(x + 1, y, String.valueOf(H).repeat(w - 2));
        g.putString(x + w - 1, y, String.valueOf(TR));
        for (int row = y + 1; row < y + h - 1; row++) {
            g.putString(x, row, String.valueOf(V));
            g.putString(x + w - 1, row, String.valueOf(V));
        }
        g.putString(x, y + h - 1, String.valueOf(BL));
        if (w > 2)
            g.putString(x + 1, y + h - 1, String.valueOf(H).repeat(w - 2));
        g.putString(x + w - 1, y + h - 1, String.valueOf(BR));
    }

    // -------------------------------------------------------------------------
    // Internal helpers
    // -------------------------------------------------------------------------

    static TextColor testGradientColor(
            Gradient gradient, double ratio, boolean truecolor, boolean indexed256, boolean noColor) {
        if (noColor)
            return TextColor.ANSI.DEFAULT;
        double clamped = Double.isFinite(ratio) ? Math.max(0.0, Math.min(1.0, ratio)) : 0.0;
        if (truecolor || indexed256) {
            Rgb a;
            Rgb b;
            double t;
            if (clamped <= 0.5) {
                a = gradient.low();
                b = gradient.mid();
                t = clamped * 2.0;
            } else {
                a = gradient.mid();
                b = gradient.high();
                t = (clamped - 0.5) * 2.0;
            }
            int r = (int) Math.round(a.r() + (b.r() - a.r()) * t);
            int g = (int) Math.round(a.g() + (b.g() - a.g()) * t);
            int bl = (int) Math.round(a.b() + (b.b() - a.b()) * t);
            return truecolor ? new TextColor.RGB(r, g, bl) : new TextColor.Indexed(nearest256(r, g, bl));
        }
        if (clamped < 0.35)
            return gradient.lowFallback();
        if (clamped < 0.75)
            return gradient.midFallback();
        return gradient.highFallback();
    }

    private static TextColor color(int r, int g, int b, TextColor fallback) {
        if (NO_COLOR) return TextColor.ANSI.DEFAULT;
        if (TRUECOLOR) return new TextColor.RGB(r, g, b);
        if (INDEXED_256) return new TextColor.Indexed(nearest256(r, g, b));
        return fallback;
    }

    /** Maps an RGB colour to the nearest xterm-256 index (cube or greyscale ramp). */
    private static int nearest256(int r, int g, int b) {
        int[] levels = {0, 95, 135, 175, 215, 255};
        int redIndex = nearestLevel(levels, r);
        int greenIndex = nearestLevel(levels, g);
        int blueIndex = nearestLevel(levels, b);
        int cubeIndex = 16 + 36 * redIndex + 6 * greenIndex + blueIndex;
        int cubeDistance = distance(r, g, b,
                levels[redIndex], levels[greenIndex], levels[blueIndex]);
        int average = (r + g + b) / 3;
        int grayIndex = Math.max(0, Math.min(23, (average - 3) / 10));
        int grayLevel = 8 + 10 * grayIndex;
        int grayDistance = distance(r, g, b, grayLevel, grayLevel, grayLevel);
        return grayDistance < cubeDistance ? 232 + grayIndex : cubeIndex;
    }

    private static int nearestLevel(int[] levels, int value) {
        int best = 0;
        for (int i = 1; i < levels.length; i++) {
            if (Math.abs(levels[i] - value) < Math.abs(levels[best] - value))
                best = i;
        }
        return best;
    }

    private static int distance(int r, int g, int b, int rr, int gg, int bb) {
        int dr = r - rr;
        int dg = g - gg;
        int db = b - bb;
        return dr * dr + dg * dg + db * db;
    }

    private Theme() {}
}
