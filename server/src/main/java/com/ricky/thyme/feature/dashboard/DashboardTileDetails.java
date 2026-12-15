package com.ricky.thyme.feature.dashboard;

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.graphics.TextGraphics;
import com.ricky.thyme.feature.cpu.RCpuSnapshot;
import com.ricky.thyme.feature.gpu.RGpuSnapshot;
import com.ricky.thyme.feature.memory.RMemorySnapshot;
import com.ricky.thyme.feature.telemetry.TimeSeriesBuffer;
import com.ricky.thyme.ui.Theme;
import com.ricky.thyme.ui.widgets.Gauge;
import com.ricky.thyme.ui.widgets.LineChart;
import com.ricky.thyme.ui.widgets.Panel;
import com.ricky.thyme.ui.widgets.Sparkline;
import java.util.List;
import java.util.Locale;

/**
 * Render-only Variant A homepage tile renderers (CPU, RAM, GPU) and the rich
 * multi-panel GPU drill-in overlay.
 */
final class DashboardTileDetails {

    private static final double BYTES_PER_KIB = 1024.0;
    private static final double BYTES_PER_MIB = 1024.0 * 1024.0;
    private static final double BYTES_PER_GIB = 1024.0 * 1024.0 * 1024.0;

    private DashboardTileDetails() {
        // Render-only utility class.
    }

    static void drawCpuTile(
            TextGraphics graphics,
            DashboardOverviewRenderer.TileRect tile,
            RDashboardSnapshot snapshot,
            TimeSeriesBuffer cpuHistory,
            List<TimeSeriesBuffer> coreHistories,
            String error,
            boolean selected,
            String[] timeLabels) {
        int x = tile.x();
        int y = tile.y();
        int width = tile.width();
        int height = tile.height();
        graphics.setBackgroundColor(Theme.page());
        Panel.draw(graphics, x, y, width, height, null, selected ? Theme.accent() : Theme.hairline());

        RCpuSnapshot cpu = snapshot == null ? null : snapshot.cpu();
        int ix = Panel.interiorX(x);
        int iy = Panel.interiorY(y);
        int iw = Panel.interiorW(width);
        int ih = Panel.interiorH(height);
        int padX = iw >= 28 ? 1 : 0;
        int px = ix + padX;
        int pw = iw - padX * 2;

        String freqText = formatFrequencyHz(cpu == null ? null : cpu.highestFrequencyHz());
        Double usage = cpu == null ? null : cpu.totalUsagePercent();
        Double temp = cpu == null ? null : cpu.temperatureCelsius();
        String model = cpu == null ? "" : shortCpuModel(cpu.model());
        drawMetricTitle(graphics, x, y, width, "CPU", model, usage, temp,
                null, null, freqText, Theme.cpuSeries(), selected);

        if (pw < 2 || ih < 1)
            return;
        String tileErr = tileError(snapshot, error, "CPU", cpu == null, true);
        if (tileErr != null) {
            Theme.put(graphics, px, iy, pw, tileErr, Theme.critical());
            return;
        }
        if (cpu == null) {
            drawCenteredMuted(graphics, px, iy + ih / 2, pw, pw >= 20 ? "waiting for samples" : "waiting");
            return;
        }

        List<RCpuSnapshot.Core> cores = cpu.cores();
        if (ih <= 2) {
            if (!cores.isEmpty())
                drawTinyPerCoreRows(graphics, ix, iy, iw, ih, cores, coreHistories);
            else {
                double[] samples = cpuHistory.samples(TimeSeriesBuffer.Range.FIFTEEN_MINUTES);
                LineChart.drawCompact(graphics, ix, iy, iw, ih, "%", samples, 100.0,
                        Theme.cpuSeries(), Theme.cpuGradient(), timeLabels, Theme.BRAILLE);
            }
            return;
        }

        int loadY = iy + ih - 1;
        int gridH = Math.max(1, loadY - iy);
        int shownCores = drawPerCoreCardGrid(graphics, px, iy, pw, gridH, cores, coreHistories);
        int hiddenCores = Math.max(0, cores.size() - shownCores);
        drawLoadAverageRow(graphics, px, loadY, pw, cpu.packagePowerWatts(), cpu.loadAverage(), hiddenCores);
    }

    static void drawRamTile(
            TextGraphics graphics,
            DashboardOverviewRenderer.TileRect tile,
            RDashboardSnapshot snapshot,
            TimeSeriesBuffer memoryHistory,
            TimeSeriesBuffer swapHistory,
            String error,
            boolean selected,
            String[] timeLabels) {
        int x = tile.x();
        int y = tile.y();
        int width = tile.width();
        int height = tile.height();
        graphics.setBackgroundColor(Theme.page());
        Panel.draw(graphics, x, y, width, height, null, selected ? Theme.accent() : Theme.hairline());

        RMemorySnapshot mem = snapshot == null ? null : snapshot.memory();
        int ix = Panel.interiorX(x);
        int iy = Panel.interiorY(y);
        int iw = Panel.interiorW(width);
        int ih = Panel.interiorH(height);
        int padX = iw >= 28 ? 1 : 0;
        int px = ix + padX;
        int pw = iw - padX * 2;

        Double usedPct = mem == null ? null : ratio(mem.usedBytes(), mem.totalBytes());
        String rightText = null;
        if (mem != null) {
            String totalStr = formatGiBShort(mem.totalBytes());
            int gibW = Math.max(4, totalStr.length());
            rightText = formatGiBPadded(mem.usedBytes(), gibW) + "/" + totalStr + " GiB";
        }
        drawSplitTitle(graphics, x, y, width, "RAM", percent(usedPct), Theme.utilizationColor(usedPct),
                rightText, Theme.memorySeries(), selected);

        if (iw < 2 || ih < 1)
            return;
        String tileErr = tileError(snapshot, error, "RAM", mem == null, false);
        if (tileErr != null) {
            Theme.put(graphics, px, iy, pw, tileErr, Theme.critical());
            return;
        }

        double[] memSamples = memoryHistory.samples(TimeSeriesBuffer.Range.FIFTEEN_MINUTES);
        if (!hasFiniteSample(memSamples)) {
            drawCenteredMuted(graphics, px, iy + ih / 2, pw,
                    pw >= 20 ? "waiting for samples" : "waiting");
            return;
        }
        LineChart.drawCompact(graphics, ix, iy, iw, ih, "%", memSamples,
                100.0, Theme.memorySeries(), null, timeLabels, Theme.BRAILLE);
    }

    static void drawGpuTile(
            TextGraphics graphics,
            DashboardOverviewRenderer.TileRect tile,
            RDashboardSnapshot snapshot,
            RGpuSeries gpuSeries,
            String error,
            boolean selected,
            String[] timeLabels) {
        int x = tile.x();
        int y = tile.y();
        int width = tile.width();
        int height = tile.height();
        graphics.setBackgroundColor(Theme.page());
        Panel.draw(graphics, x, y, width, height, null, selected ? Theme.accent() : Theme.hairline());

        List<RGpuSnapshot> gpus = snapshot == null ? null : snapshot.gpu();
        RGpuSnapshot gpu = gpus == null || gpus.isEmpty() ? null : gpus.getFirst();
        int ix = Panel.interiorX(x);
        int iy = Panel.interiorY(y);
        int iw = Panel.interiorW(width);
        int ih = Panel.interiorH(height);
        int padX = iw >= 28 ? 1 : 0;
        int px = ix + padX;
        int pw = iw - padX * 2;

        String clockText = gpu != null && gpu.graphicsClockMhz() != null
                ? formatMhz(gpu.graphicsClockMhz()) : null;
        String model = gpu != null && iw >= 34 && !gpu.name().isBlank() ? shortGpuName(gpu.name()) : "";
        Double util = gpu == null ? null : gpu.utilizationPercent();
        Double temp = gpu == null ? null : gpu.temperatureCelsius();
        String vramText = gpu != null && (gpu.memoryUsedBytes() != null || gpu.memoryTotalBytes() != null)
                ? formatVramPairNoPercent(gpu) : null;
        Double vramPct = gpu != null && gpu.memoryUsedBytes() != null && gpu.memoryTotalBytes() != null
                && gpu.memoryTotalBytes() > 0
                ? ratio(gpu.memoryUsedBytes(), gpu.memoryTotalBytes()) : null;
        drawMetricTitle(graphics, x, y, width, "GPU", model, util, temp,
                vramText, Theme.filesystemColor(vramPct),
                clockText, Theme.gpuSeries(), selected);

        if (iw < 2 || ih < 1)
            return;
        String tileErr = tileError(snapshot, error, "GPU", gpus == null || gpus.isEmpty(), false);
        if (tileErr != null) {
            Theme.put(graphics, px, iy, pw, tileErr, Theme.critical());
            return;
        }
        if (gpus != null && gpus.isEmpty()) {
            drawCenteredMuted(graphics, px, iy + ih / 2, pw,
                    pw >= 16 ? "no GPU detected" : "no GPU");
            return;
        }

        RGpuSeries series = gpuSeries == null ? RGpuSeries.empty() : gpuSeries;
        double[] samples = series.utilization().samples(TimeSeriesBuffer.Range.FIFTEEN_MINUTES);
        if (!hasFiniteSample(samples)) {
            drawCenteredMuted(graphics, px, iy + ih / 2, pw,
                    pw >= 20 ? "waiting for samples" : "waiting");
            return;
        }
        LineChart.drawCompact(graphics, ix, iy, iw, ih, "%", samples,
                100.0, Theme.gpuSeries(), Theme.gpuGradient(), timeLabels, Theme.BRAILLE);
    }

    static void drawFilesystemTile(
            TextGraphics graphics,
            DashboardOverviewRenderer.TileRect tile,
            ROverviewCard card,
            RDashboardSnapshot snapshot,
            RFilesystemSeries fs,
            String error,
            boolean selected,
            String[] timeLabels) {
        int x = tile.x();
        int y = tile.y();
        int width = tile.width();
        int height = tile.height();
        graphics.setBackgroundColor(Theme.page());
        Panel.draw(graphics, x, y, width, height, null, selected ? Theme.accent() : Theme.hairline());

        int ix = Panel.interiorX(x);
        int iy = Panel.interiorY(y);
        int iw = Panel.interiorW(width);
        int ih = Panel.interiorH(height);
        int padX = iw >= 28 ? 1 : 0;
        int px = ix + padX;
        int pw = iw - padX * 2;

        String label = "Disk " + card.mountPoint();
        Double readMib = fs == null ? null : toMib(fs.readBytesPerSecond());
        Double writeMib = fs == null ? null : toMib(fs.writeBytesPerSecond());
        Double latencyMs = null;
        if (readMib != null || writeMib != null) {
            double readLat = readMib != null && fs.averageReadLatencyMillis() != null
                    ? fs.averageReadLatencyMillis() : 0.0;
            double writeLat = writeMib != null && fs.averageWriteLatencyMillis() != null
                    ? fs.averageWriteLatencyMillis() : 0.0;
            latencyMs = Math.max(readLat, writeLat);
        }
        Double usedPercent = fs != null && fs.totalBytes() > 0
                ? ratio(fs.usedBytes(), fs.totalBytes()) : null;
        String storageBadge = formatStorageBadge(fs);
        drawFilesystemTitle(graphics, x, y, width, label, readMib, writeMib,
                latencyMs, storageBadge, usedPercent, selected);

        if (iw < 2 || ih < 1)
            return;
        String tileErr = tileError(snapshot, error, "Disks",
                fs == null && (snapshot == null || snapshot.disk() == null), false);
        if (tileErr != null) {
            Theme.put(graphics, px, iy, pw, tileErr, Theme.critical());
            return;
        }

        TimeSeriesBuffer.Range range = TimeSeriesBuffer.Range.FIFTEEN_MINUTES;
        double[] readSamples = fs == null ? new double[0] : fs.readHistory().samples(range);
        double[] writeSamples = fs == null ? new double[0] : fs.writeHistory().samples(range);
        if (!hasFiniteSample(readSamples) && !hasFiniteSample(writeSamples)) {
            String waiting = pw >= 20 ? "waiting for samples" : "waiting";
            String empty = snapshot != null && snapshot.disk() != null ? "no I/O data" : waiting;
            drawCenteredMuted(graphics, px, iy + ih / 2, pw, empty);
            return;
        }

        int capacity = LineChart.compactSampleCapacity(iw, ih, "MB/s", Theme.BRAILLE);
        double maxValue = DashboardOverviewRenderer.diskScaleOver(readSamples, writeSamples, capacity);
        LineChart.drawCompactMirrored(graphics, ix, iy, iw, ih, "MB/s",
                new LineChart.Series("read", readSamples, Theme.ioSeries(), false, Theme.ioGradient()),
                new LineChart.Series("write", writeSamples, Theme.swapSeries(), false),
                maxValue, timeLabels, Theme.BRAILLE);
    }

    private static void drawFilesystemTitle(
            TextGraphics g, int x, int y, int width,
            String label, Double readMib, Double writeMib,
            Double latencyMs, String rightBadge, Double usedPercent, boolean selected) {
        int budget = width - 4;
        if (budget <= 0)
            return;
        TextColor labelColor = selected ? Theme.accent() : Theme.inkSecondary();
        TextColor arrowColor = selected ? Theme.accent() : Theme.inkMuted();
        TextColor badgeColor = Theme.filesystemColor(usedPercent);
        boolean badgeBold = usedPercent != null && usedPercent >= Theme.FS_WARN;
        String prefix = selected ? " ▸ " : " ";
        String arrow = " › ";
        int maxCol = x + width - 2;

        if (readMib == null && writeMib == null) {
            drawSplitTitle(g, x, y, width, label, "n/a", Theme.inkMuted(),
                    rightBadge, badgeColor, selected);
            return;
        }

        String readFull = "▲" + formatMibRate(readMib);
        String writeFull = "▼" + formatMibRate(writeMib);
        String latText = formatLatencyMs(latencyMs);
        int latBlockLen = latText != null ? 7 + latText.length() : 0;
        TextColor readColor = readMib == null ? Theme.inkMuted() : Theme.ioSeries();
        TextColor writeColor = writeMib == null ? Theme.inkMuted() : Theme.swapSeries();

        String rightBlock = rightBadge != null ? " " + rightBadge + arrow : null;
        if (rightBlock != null) {
            String rwSep = " · ";
            int fixedWithBadge = prefix.length() + 3 + readFull.length() + 3 + writeFull.length()
                    + rightBlock.length();
            int compactFixedWithBadge = prefix.length() + 3 + readFull.length() + 1 + writeFull.length()
                    + rightBlock.length();
            String chosenLabel = null;
            boolean showLat = false;
            // Pass 1: prioritize showing Lat, shortening label and/or R/W separator if needed
            if (latText != null) {
                chosenLabel = fitDiskLabel(label, budget - fixedWithBadge - latBlockLen);
                if (chosenLabel == null) {
                    chosenLabel = fitDiskLabel(label, budget - compactFixedWithBadge - latBlockLen);
                    if (chosenLabel != null)
                        rwSep = " ";
                }
                showLat = chosenLabel != null;
            }
            // Pass 2: fallback without Lat only when Lat cannot fit at all
            if (chosenLabel == null) {
                rwSep = " · ";
                chosenLabel = fitDiskLabel(label, budget - fixedWithBadge);
                if (chosenLabel == null || !chosenLabel.equals(label)) {
                    String compactLabel = fitDiskLabel(label, budget - compactFixedWithBadge);
                    if (compactLabel != null && (chosenLabel == null || compactLabel.length() > chosenLabel.length())) {
                        chosenLabel = compactLabel;
                        rwSep = " ";
                    }
                }
            }
            if (chosenLabel != null) {
                int col = x + 2;
                col = putSegment(g, col, y, maxCol, prefix, labelColor, true);
                col = putSegment(g, col, y, maxCol, chosenLabel, labelColor, true);
                col = putSegment(g, col, y, maxCol, " · ", Theme.inkMuted(), false);
                col = putSegment(g, col, y, maxCol, readFull, readColor, true);
                col = putSegment(g, col, y, maxCol, rwSep, Theme.inkMuted(), false);
                col = putSegment(g, col, y, maxCol, writeFull, writeColor, true);
                if (showLat) {
                    col = putSegment(g, col, y, maxCol, " · Lat ", Theme.inkMuted(), false);
                    putSegment(g, col, y, maxCol, latText,
                            Theme.latencyColor(latencyMs), latencyMs >= Theme.LATENCY_WARN);
                }
                int rx = maxCol - rightBlock.length();
                String badge = " " + rightBadge;
                Theme.put(g, rx, y, badge.length(), badge, badgeColor, badgeBold);
                Theme.put(g, rx + badge.length(), y, arrow.length(), arrow, arrowColor, selected);
                return;
            }
        }
        int fullLeftLen = prefix.length() + label.length() + 3 + readFull.length() + 3 + writeFull.length();
        if (fullLeftLen + arrow.length() <= budget) {
            boolean showLat = latText != null && fullLeftLen + latBlockLen + arrow.length() <= budget;
            int col = x + 2;
            col = putSegment(g, col, y, maxCol, prefix, labelColor, true);
            col = putSegment(g, col, y, maxCol, label, labelColor, true);
            col = putSegment(g, col, y, maxCol, " · ", Theme.inkMuted(), false);
            col = putSegment(g, col, y, maxCol, readFull, readColor, true);
            col = putSegment(g, col, y, maxCol, " · ", Theme.inkMuted(), false);
            col = putSegment(g, col, y, maxCol, writeFull, writeColor, true);
            if (showLat) {
                col = putSegment(g, col, y, maxCol, " · Lat ", Theme.inkMuted(), false);
                col = putSegment(g, col, y, maxCol, latText,
                        Theme.latencyColor(latencyMs), latencyMs >= Theme.LATENCY_WARN);
            }
            putSegment(g, col, y, maxCol, arrow, arrowColor, selected);
            return;
        }
        int spaceLeftLen = prefix.length() + label.length() + 1 + readFull.length() + 1 + writeFull.length();
        if (spaceLeftLen + 1 <= budget) {
            String tierArrow = spaceLeftLen + arrow.length() <= budget ? arrow : "›";
            int col = x + 2;
            col = putSegment(g, col, y, maxCol, prefix, labelColor, true);
            col = putSegment(g, col, y, maxCol, label, labelColor, true);
            col = putSegment(g, col, y, maxCol, " ", Theme.inkMuted(), false);
            col = putSegment(g, col, y, maxCol, readFull, readColor, true);
            col = putSegment(g, col, y, maxCol, " ", Theme.inkMuted(), false);
            col = putSegment(g, col, y, maxCol, writeFull, writeColor, true);
            putSegment(g, col, y, maxCol, tierArrow, arrowColor, selected);
            return;
        }
        String readCompact = "▲" + formatMibRateCompact(readMib);
        String writeCompact = "▼" + formatMibRateCompact(writeMib);
        int compactFixed = prefix.length() + 1 + readCompact.length() + 1 + writeCompact.length() + arrow.length();
        String compactLabel = fitDiskLabel(label, budget - compactFixed);
        if (compactLabel != null) {
            int col = x + 2;
            col = putSegment(g, col, y, maxCol, prefix, labelColor, true);
            col = putSegment(g, col, y, maxCol, compactLabel, labelColor, true);
            col = putSegment(g, col, y, maxCol, " ", Theme.inkMuted(), false);
            col = putSegment(g, col, y, maxCol, readCompact, readColor, true);
            col = putSegment(g, col, y, maxCol, " ", Theme.inkMuted(), false);
            col = putSegment(g, col, y, maxCol, writeCompact, writeColor, true);
            putSegment(g, col, y, maxCol, arrow, arrowColor, selected);
            return;
        }
        String fallbackLabel = Theme.clipToWidth(label, Math.max(0, budget - prefix.length() - arrow.length()));
        int col = x + 2;
        col = putSegment(g, col, y, maxCol, prefix, labelColor, true);
        col = putSegment(g, col, y, maxCol, fallbackLabel, labelColor, true);
        putSegment(g, col, y, maxCol, arrow, arrowColor, selected);
    }

    private static String fitDiskLabel(String label, int maxLen) {
        if (maxLen <= 0)
            return null;
        if (label.length() <= maxLen)
            return label;
        String stripped = label.startsWith("Disk ") ? label.substring(5) : label;
        if (stripped.length() <= maxLen)
            return stripped;
        int slash = stripped.lastIndexOf('/');
        if (slash > 0 && slash < stripped.length() - 1) {
            String leaf = stripped.substring(slash + 1);
            String ellipsized = "…/" + leaf;
            if (ellipsized.length() <= maxLen)
                return ellipsized;
            if (leaf.length() <= maxLen)
                return leaf;
        }
        return null;
    }

    private static Double toMib(Double bytesPerSecond) {
        return bytesPerSecond == null ? null : bytesPerSecond / BYTES_PER_MIB;
    }

    static String formatScaledRate(Double value, String baseUnit, String kiloUnit) {
        if (value == null || !Double.isFinite(value))
            return "n/a";
        if (value >= 999.5) {
            double scaled = value / 1000.0;
            return scaled >= 99.95
                    ? String.format(Locale.US, "%4.0f %s", scaled, kiloUnit)
                    : String.format(Locale.US, "%4.1f %s", scaled, kiloUnit);
        }
        return value >= 99.95
                ? String.format(Locale.US, "%4.0f %s", value, baseUnit)
                : String.format(Locale.US, "%4.1f %s", value, baseUnit);
    }

    private static String formatMibRate(Double mebibytesPerSecond) {
        return formatScaledRate(mebibytesPerSecond, "MB/s", "GB/s");
    }

    private static String formatMibRateCompact(Double mebibytesPerSecond) {
        if (mebibytesPerSecond == null || !Double.isFinite(mebibytesPerSecond))
            return "n/a";
        if (mebibytesPerSecond >= 999.5) {
            double gbs = mebibytesPerSecond / 1000.0;
            return gbs >= 99.95
                    ? String.format(Locale.US, "%4.0fG", gbs)
                    : String.format(Locale.US, "%4.1fG", gbs);
        }
        return mebibytesPerSecond >= 99.95
                ? String.format(Locale.US, "%4.0fM", mebibytesPerSecond)
                : String.format(Locale.US, "%4.1fM", mebibytesPerSecond);
    }

    private static String formatLatencyMs(Double millis) {
        if (millis == null || !Double.isFinite(millis))
            return null;
        return millis >= 99.95
                ? String.format(Locale.US, "%4.0fms", millis)
                : String.format(Locale.US, "%4.1fms", millis);
    }

    private static String formatStorageBadge(RFilesystemSeries fs) {
        if (fs == null || fs.totalBytes() <= 0)
            return null;
        double totalGib = fs.totalBytes() / BYTES_PER_GIB;
        if (totalGib >= 1024.0) {
            double totalTib = totalGib / 1024.0;
            double usedTib = fs.usedBytes() / (BYTES_PER_GIB * 1024.0);
            return totalTib >= 100.0
                    ? String.format(Locale.US, "%.0f/%.0fT", usedTib, totalTib)
                    : String.format(Locale.US, "%.1f/%.1fT", usedTib, totalTib);
        }
        if (totalGib >= 100.0) {
            return String.format(Locale.US, "%.0f/%.0fG",
                    fs.usedBytes() / BYTES_PER_GIB, totalGib);
        }
        if (totalGib >= 1.0) {
            return String.format(Locale.US, "%.1f/%.1fG",
                    fs.usedBytes() / BYTES_PER_GIB, totalGib);
        }
        return formatBytesCompact(fs.usedBytes()) + "/" + formatBytesCompact(fs.totalBytes());
    }

    // -------------------------------------------------------------------------
    // Rich Multi-Panel GPU Drill-In Overlay
    // -------------------------------------------------------------------------

    static void drawGpuDetail(
            TextGraphics graphics,
            int termWidth,
            int termHeight,
            RDashboardSnapshot snapshot,
            RGpuSeries gpuSeries,
            TimeSeriesBuffer.Range range,
            int cursor,
            boolean explainer,
            String rangeTabsText,
            String[] timeLabels) {
        DashboardOverviewRenderer.OverlayRect rect =
                DashboardOverviewRenderer.computeOverlayRect(new TerminalSize(termWidth, termHeight + 1));
        if (rect == null)
            return;
        boolean fullWidth = termWidth < 100;
        int ox = rect.x();
        int oy = rect.y();
        int ow = rect.width();
        int oh = rect.height();
        graphics.setBackgroundColor(Theme.surface());
        int fillHeight = fullWidth ? termHeight - oy : oh;
        graphics.fillRectangle(new TerminalPosition(ox, oy), new TerminalSize(ow, Math.max(1, fillHeight)), ' ');
        Panel.draw(graphics, ox, oy, ow, oh, "GPU  ·  Esc close", Theme.overlayBorder());

        int ix = ox + 2;
        int iw = ow - 4;
        List<RGpuSnapshot> gpus = snapshot == null ? null : snapshot.gpu();
        RGpuSnapshot gpu = gpus == null || gpus.isEmpty() ? null : gpus.getFirst();
        if (gpu == null) {
            Theme.put(graphics, ix, oy + 2, iw, "No GPU detected", Theme.inkMuted());
            Theme.put(graphics, ix, oy + oh - 1, iw, "←/→ drill-in   Esc close", Theme.inkMuted());
            return;
        }

        RGpuSeries series = gpuSeries == null ? RGpuSeries.empty() : gpuSeries;
        // Row oy + 2: identity + clocks + temp + power
        int col = ix;
        int limit = ix + iw;
        col = putSegment(graphics, col, oy + 2, limit, shortGpuName(gpu.name()), Theme.ink(), true);
        col = putSegment(graphics, col, oy + 2, limit, "  ·  " + gpu.vendor(), Theme.inkMuted(), false);
        if (!gpu.pciAddress().isBlank())
            col = putSegment(graphics, col, oy + 2, limit, "  " + gpu.pciAddress(), Theme.inkMuted(), false);
        if (gpus.size() > 1)
            col = putSegment(graphics, col, oy + 2, limit, "  (1/" + gpus.size() + ")", Theme.inkMuted(), false);
        String rightMeta = "Core " + formatMhz(gpu.graphicsClockMhz())
                + "  ·  Mem " + formatMhz(gpu.memoryClockMhz())
                + "  ·  Temp " + temperature(gpu.temperatureCelsius())
                + (gpu.powerWatts() != null
                        ? "  ·  Power " + formatPowerPair(gpu.powerWatts(), gpu.powerLimitWatts()) : "");
        if (limit - rightMeta.length() >= col + 2)
            Theme.put(graphics, limit - rightMeta.length(), oy + 2, rightMeta.length(), rightMeta, Theme.inkSecondary());

        // Row oy + 3: range tabs + GPU current / avg / peak
        double[] gpuSamples = series.utilization().samples(range);
        double[] vramSamples = series.vramPercent().samples(range);
        String coverage = series.utilization().coverageNote(range);
        String statsText = "Current " + formatDoublePercent(series.utilization().current(range))
                + "   Avg " + formatDoublePercent(series.utilization().average(range))
                + "   Peak " + formatDoublePercent(series.utilization().peak(range));
        String tabLine = rangeTabsText + "     " + statsText;
        Theme.put(graphics, ix, oy + 3, iw, tabLine, Theme.inkSecondary());

        boolean compact = oh < 20;
        int telemetryPanelH = compact ? 0 : (oh >= 24 ? 6 : 5);
        int explainerH = explainer && !compact ? 4 : 0;
        int cursorH = cursor >= 0 && cursor < gpuSamples.length && Double.isFinite(gpuSamples[cursor]) ? 1 : 0;
        int legendH = compact ? 0 : 1;
        int chartY = oy + 4;
        int reservedBelow = legendH + cursorH + explainerH + telemetryPanelH + 2;
        int chartH = Math.max(4, oh - 4 - reservedBelow);

        LineChart.drawMulti(graphics, ox + 1, chartY, ow - 2, chartH, "GPU", "%", List.of(
                new LineChart.Series("gpu", gpuSamples, Theme.gpuSeries(), false, Theme.gpuGradient()),
                new LineChart.Series("vram", vramSamples, Theme.memorySeries(), true)),
                100.0, cursor, compact ? coverage : null, timeLabels, Theme.BRAILLE);

        int curY = chartY + chartH;
        if (!compact) {
            int lcol = ix;
            lcol = putSegment(graphics, lcol, curY, ix + iw, "● gpu", Theme.gpuSeries(), false);
            lcol = putSegment(graphics, lcol, curY, ix + iw, "   ", Theme.inkMuted(), false);
            lcol = putSegment(graphics, lcol, curY, ix + iw, "○ vram", Theme.memorySeries(), false);
            if (coverage != null) {
                int nx = Math.max(lcol + 2, ix + iw - coverage.length());
                Theme.put(graphics, nx, curY, Math.max(0, ix + iw - nx), coverage, Theme.inkMuted());
            }
            curY++;
        }

        if (cursor >= 0 && cursor < gpuSamples.length && Double.isFinite(gpuSamples[cursor])) {
            String readout = "▸ cursor GPU " + formatDoublePercent(gpuSamples[cursor]);
            if (cursor < vramSamples.length && Double.isFinite(vramSamples[cursor]))
                readout = readout + "   VRAM " + formatDoublePercent(vramSamples[cursor]);
            Theme.put(graphics, ix, curY, iw, readout, Theme.accent(), true);
            curY++;
        }

        if (explainer && !compact && curY + 3 < oy + oh - 1) {
            Panel.draw(graphics, ix, curY, iw, 3, "What is GPU?");
            Theme.put(graphics, ix + 1, curY + 1, iw - 2,
                    "GPU core load, video encode/decode engines, VRAM usage & controller load, clocks, and PCIe I/O.",
                    Theme.inkSecondary());
            curY += 4;
        }

        int remainingH = oy + oh - 1 - curY;
        if (remainingH >= 5 && iw >= 64) {
            int panelH = Math.min(6, remainingH);
            int leftW = (iw - 1) / 2;
            int rightX = ix + leftW + 1;
            int rightW = iw - leftW - 1;
            drawGpuEnginesPanel(graphics, ix, curY, leftW, panelH, gpu, series, range);
            drawGpuVramPciePanel(graphics, rightX, curY, rightW, panelH, gpu, series, range);
        } else if (remainingH >= 1) {
            String flat = "VRAM " + formatVramUsed(gpu) + " / " + formatBytesBinary(gpu.memoryTotalBytes())
                    + "  Util " + percent(gpu.memoryUtilizationPercent())
                    + "  ENC " + percent(gpu.encoderUtilizationPercent())
                    + "  DEC " + percent(gpu.decoderUtilizationPercent())
                    + "  TX " + formatByteRate(gpu.pcieTxBytesPerSecond())
                    + "  RX " + formatByteRate(gpu.pcieRxBytesPerSecond());
            Theme.put(graphics, ix, curY, iw, flat, Theme.inkSecondary());
        }

        String footer = iw >= 60
                ? "←/→ drill-in   h/l cursor   [ ] range   e explain   Esc close"
                : "←/→ drill  h/l cur  [ ]  e  Esc";
        Theme.put(graphics, ix, oy + oh - 1, iw, footer, Theme.inkMuted());
    }

    private static void drawGpuEnginesPanel(
            TextGraphics g, int x, int y, int w, int h,
            RGpuSnapshot gpu, RGpuSeries series, TimeSeriesBuffer.Range range) {
        Panel.draw(g, x, y, w, h, "Video Engines & Clocks", Theme.hairline());
        int ix = Panel.interiorX(x) + 1;
        int iy = Panel.interiorY(y);
        int iw = Math.max(1, Panel.interiorW(w) - 2);
        int ih = Panel.interiorH(h);
        if (ih < 1)
            return;

        drawEncDecGauge(g, ix, iy, iw, "ENC", gpu.encoderUtilizationPercent(),
                series.encoder().samples(range));
        if (ih >= 2)
            drawEncDecGauge(g, ix, iy + 1, iw, "DEC", gpu.decoderUtilizationPercent(),
                    series.decoder().samples(range));
        if (ih >= 3) {
            int col = ix;
            int lim = ix + iw;
            col = putSegment(g, col, iy + 2, lim, "Core ", Theme.inkMuted(), false);
            col = putSegment(g, col, iy + 2, lim, formatMhz(gpu.graphicsClockMhz()), Theme.ink(), true);
            col = putSegment(g, col, iy + 2, lim, "   Mem ", Theme.inkMuted(), false);
            putSegment(g, col, iy + 2, lim, formatMhz(gpu.memoryClockMhz()), Theme.inkSecondary(), false);
        }
        if (ih >= 4) {
            int col = ix;
            int lim = ix + iw;
            col = putSegment(g, col, iy + 3, lim, "Temp ", Theme.inkMuted(), false);
            Double temp = gpu.temperatureCelsius();
            TextColor tempColor = Theme.temperatureColor(temp);
            col = putSegment(g, col, iy + 3, lim, temperature(temp), tempColor, temp != null && temp >= Theme.TEMP_WARN);
            col = putSegment(g, col, iy + 3, lim, "   Power ", Theme.inkMuted(), false);
            putSegment(g, col, iy + 3, lim, formatPowerPair(gpu.powerWatts(), gpu.powerLimitWatts()),
                    Theme.inkSecondary(), false);
        }
    }

    private static void drawGpuVramPciePanel(
            TextGraphics g, int x, int y, int w, int h,
            RGpuSnapshot gpu, RGpuSeries series, TimeSeriesBuffer.Range range) {
        Panel.draw(g, x, y, w, h, "VRAM & PCIe", Theme.hairline());
        int ix = Panel.interiorX(x) + 1;
        int iy = Panel.interiorY(y);
        int iw = Math.max(1, Panel.interiorW(w) - 2);
        int ih = Panel.interiorH(h);
        if (ih < 1)
            return;

        Double vramPct = gpu.memoryTotalBytes() != null && gpu.memoryTotalBytes() > 0
                && gpu.memoryUsedBytes() != null
                ? ratio(gpu.memoryUsedBytes(), gpu.memoryTotalBytes()) : null;
        String vramRight = gpu.memoryUsedBytes() != null && gpu.memoryTotalBytes() != null
                ? formatBytesCompact(gpu.memoryUsedBytes()) + "/" + formatBytesCompact(gpu.memoryTotalBytes())
                + " (" + percent(vramPct) + ")"
                : "n/a";
        Gauge.draw(g, ix, iy, iw, "VRAM", vramPct, vramRight, Theme.memoryGradient(), Theme.ink());

        if (ih >= 2) {
            int col = ix;
            int lim = ix + iw;
            Double memUtil = gpu.memoryUtilizationPercent();
            TextColor utilColor = memUtil != null && memUtil >= Theme.CPU_RAM_GPU_WARN
                    ? Theme.utilizationColor(memUtil) : Theme.inkSecondary();
            col = putSegment(g, col, iy + 1, lim, "Mem Controller Util  ", Theme.inkMuted(), false);
            putSegment(g, col, iy + 1, lim, percent(memUtil), utilColor, memUtil != null && memUtil >= Theme.CPU_RAM_GPU_WARN);
        }
        if (ih >= 3)
            drawPcieRow(g, ix, iy + 2, iw, "PCIe TX", gpu.pcieTxBytesPerSecond(),
                    series.pcieTxKib().samples(range));
        if (ih >= 4)
            drawPcieRow(g, ix, iy + 3, iw, "PCIe RX", gpu.pcieRxBytesPerSecond(),
                    series.pcieRxKib().samples(range));
    }

    private static void drawPcieRow(
            TextGraphics g, int x, int y, int w, String label, Long bytesPerSec, double[] kibSamples) {
        String rate = formatByteRate(bytesPerSec);
        boolean active = bytesPerSec != null && bytesPerSec > 0L;
        int sparkW = Math.max(0, w - label.length() - rate.length() - 3);
        Theme.put(g, x, y, label.length(), label, Theme.inkMuted());
        if (sparkW >= 3 && hasFiniteSample(kibSamples)) {
            double[] normalized = normalizeToPercent(kibSamples);
            Sparkline.draw(g, x + label.length() + 1, y, sparkW, normalized, Theme.gpuGradient(), Theme.BRAILLE);
        }
        int rx = Math.max(x + label.length() + 1, x + w - rate.length());
        Theme.put(g, rx, y, Math.max(0, x + w - rx), rate, active ? Theme.warm() : Theme.inkMuted(), active);
    }

    // -------------------------------------------------------------------------
    // CPU tile helpers
    // -------------------------------------------------------------------------

    private static void drawLoadAverageRow(
            TextGraphics g, int x, int y, int w, Double powerWatts,
            RCpuSnapshot.LoadAverage load, int hiddenCores) {
        String fullValues = formatLoadAverage(load);
        String extra = hiddenCores > 0 ? " (+" + hiddenCores + ")" : "";
        String label = null;
        String values = null;
        if ("Load avg: ".length() + fullValues.length() + extra.length() <= w) {
            label = "Load avg: ";
            values = fullValues + extra;
        } else if ("Load avg: ".length() + fullValues.length() <= w) {
            label = "Load avg: ";
            values = fullValues;
        } else if ("Load ".length() + fullValues.length() <= w) {
            label = "Load ";
            values = fullValues;
        } else if (load != null) {
            String oneMin = formatLoadPart(load.oneMinute());
            if ("Load ".length() + oneMin.length() <= w) {
                label = "Load ";
                values = oneMin;
            }
        }
        int totalLen = label != null ? label.length() + values.length() : 0;
        if (powerWatts != null) {
            String pwr = formatWatts(powerWatts);
            if ((totalLen == 0 && pwr.length() <= w) || (totalLen > 0 && pwr.length() + 2 + totalLen <= w))
                Theme.put(g, x, y, pwr.length(), pwr, Theme.inkSecondary());
        }
        if (label != null) {
            int drawX = x + w - totalLen;
            int lim = x + w;
            int col = putSegment(g, drawX, y, lim, label, Theme.inkMuted(), false);
            putSegment(g, col, y, lim, values, Theme.inkSecondary(), false);
        }
    }

    private static void drawTinyPerCoreRows(
            TextGraphics g, int x, int y, int w, int h,
            List<RCpuSnapshot.Core> cores, List<TimeSeriesBuffer> coreHistories) {
        int cols = cores.size() >= 2 && w >= 18 ? 2 : 1;
        int colW = cols == 2 ? (w - 1) / 2 : w;
        int rightX = x + colW + 1;
        int rightW = w - colW - 1;
        for (int row = 0; row < h; row++) {
            if (row < cores.size())
                drawInlineCoreRow(g, x, y + row, colW, cores.get(row),
                        coreSamples(coreHistories, row, cores.get(row)));
            if (cols == 2) {
                Theme.put(g, x + colW, y + row, 1, String.valueOf(Theme.V), Theme.baseline());
                int rightIdx = row + h;
                if (rightIdx < cores.size())
                    drawInlineCoreRow(g, rightX, y + row, rightW, cores.get(rightIdx),
                            coreSamples(coreHistories, rightIdx, cores.get(rightIdx)));
            }
        }
    }

    private static int drawPerCoreCardGrid(
            TextGraphics g, int x, int y, int w, int h,
            List<RCpuSnapshot.Core> cores, List<TimeSeriesBuffer> coreHistories) {
        if (cores.isEmpty() || h < 1 || w < 8)
            return 0;
        int cols = w >= 64 && cores.size() > 8 ? 4 : (w >= 22 && cores.size() > 1 ? 2 : 1);
        int maxRows = Math.min(h, (cores.size() + cols - 1) / cols);
        int cellH = Math.max(1, h / maxRows);
        int visibleGridRows = Math.min(maxRows, h / cellH);
        int shown = 0;

        int sepWidth = cols > 1 && w >= cols * 17 + (cols - 1) * 3 ? 3 : 1;
        int totalSep = (cols - 1) * sepWidth;
        int baseColW = Math.max(4, (w - totalSep) / cols);

        for (int r = 0; r < visibleGridRows; r++) {
            int cy = y + r * cellH;
            int ch = r == visibleGridRows - 1 ? Math.max(1, y + h - cy) : cellH;
            int cx = x;
            for (int c = 0; c < cols; c++) {
                int cw = c == cols - 1 ? Math.max(1, x + w - cx) : baseColW;
                int coreIdx = c * visibleGridRows + r;
                if (coreIdx < cores.size()) {
                    RCpuSnapshot.Core core = cores.get(coreIdx);
                    double[] samples = coreSamples(coreHistories, coreIdx, core);
                    drawCoreCardCell(g, cx, cy, cw, ch, core, samples);
                    shown++;
                }
                if (c < cols - 1) {
                    int divX = cx + cw + sepWidth / 2;
                    for (int dy = 0; dy < ch; dy++)
                        Theme.put(g, divX, cy + dy, 1, String.valueOf(Theme.V), Theme.hairline());
                    cx = cx + cw + sepWidth;
                }
            }
        }
        return shown;
    }

    private static void drawCoreCardCell(
            TextGraphics g, int x, int y, int w, int h,
            RCpuSnapshot.Core core, double[] samples) {
        if (h <= 1) {
            drawInlineCoreRow(g, x, y, w, core, samples);
            return;
        }
        String id = "C" + core.index();
        String pct = percent(core.usagePercent());
        Double celsius = core.temperatureCelsius();
        String tmp = celsius != null ? temperature(celsius) : null;
        Theme.put(g, x, y, id.length(), id, Theme.cpuSeries(), true);
        boolean showPct = id.length() + 1 + pct.length() <= w;
        boolean showTmp = showPct && tmp != null && id.length() + 1 + pct.length() + 1 + tmp.length() <= w;
        int rightW = (showPct ? pct.length() : 0) + (showTmp ? 1 + tmp.length() : 0);
        int rx = x + w - rightW;
        int freqBudget = rx - (x + id.length() + 1) - 1;
        String freq = fitFrequencyHz(core.frequencyHz(), freqBudget);
        if (freq != null)
            Theme.put(g, x + id.length() + 1, y, freq.length(), freq, Theme.inkSecondary(), false);
        if (showPct) {
            Theme.put(g, rx, y, pct.length(), pct,
                    Theme.utilizationColor(core.usagePercent()), true);
            if (showTmp) {
                TextColor tempColor = Theme.temperatureColor(celsius);
                Theme.put(g, rx + pct.length() + 1, y, tmp.length(), tmp,
                        tempColor, celsius >= Theme.TEMP_WARN);
            }
        }
        int graphH = h - 1;
        if (graphH == 1)
            Sparkline.draw(g, x, y + 1, w, samples, Theme.cpuGradient(), Theme.BRAILLE);
        else {
            int plotH = Math.min(graphH, 3);
            LineChart.drawCompact(g, x, y + 1, w, plotH, "%", samples, 100.0,
                    Theme.cpuSeries(), Theme.cpuGradient(), null, Theme.BRAILLE);
        }
    }

    private static void drawInlineCoreRow(
            TextGraphics g, int x, int y, int w, RCpuSnapshot.Core core, double[] samples) {
        String id = "C" + core.index();
        String pct = percent(core.usagePercent());
        Double celsius = core.temperatureCelsius();
        boolean showPct = id.length() + 1 + pct.length() <= w;
        String tmp = showPct && celsius != null && w >= 17
                && id.length() + 1 + pct.length() + 1 + temperature(celsius).length() <= w
                ? temperature(celsius) : null;
        int tailLen = (showPct ? pct.length() : 0) + (tmp != null ? 1 + tmp.length() : 0);
        int baseSparkW = w - id.length() - 1 - tailLen - 1;
        String freq = null;
        String fullFreq = formatFrequencyHz(core.frequencyHz());
        if (fullFreq != null && baseSparkW - (fullFreq.length() + 1) >= 6)
            freq = fullFreq;
        else {
            String compactFreq = formatFrequencyCompactHz(core.frequencyHz());
            if (compactFreq != null && baseSparkW - (compactFreq.length() + 1) >= 3)
                freq = compactFreq;
        }
        Theme.put(g, x, y, id.length(), id, Theme.cpuSeries(), true);
        int sparkX = x + id.length() + 1;
        if (freq != null) {
            Theme.put(g, sparkX, y, freq.length(), freq, Theme.inkSecondary(), false);
            sparkX += freq.length() + 1;
        }
        int sparkW = Math.max(0, x + w - tailLen - 1 - sparkX);
        if (sparkW >= 2)
            Sparkline.draw(g, sparkX, y, sparkW, samples, Theme.cpuGradient(), Theme.BRAILLE);
        if (showPct) {
            int rx = x + w - tailLen;
            Theme.put(g, rx, y, pct.length(), pct,
                    Theme.utilizationColor(core.usagePercent()), true);
            if (tmp != null) {
                TextColor tempColor = Theme.temperatureColor(celsius);
                Theme.put(g, rx + pct.length() + 1, y, tmp.length(), tmp,
                        tempColor, celsius >= Theme.TEMP_WARN);
            }
        }
    }

    private static double[] coreSamples(List<TimeSeriesBuffer> coreHistories, int index, RCpuSnapshot.Core core) {
        if (coreHistories != null && index >= 0 && index < coreHistories.size()) {
            double[] samples = coreHistories.get(index).samples(TimeSeriesBuffer.Range.FIFTEEN_MINUTES);
            if (hasFiniteSample(samples))
                return samples;
        }
        if (core.usagePercent() != null)
            return new double[]{core.usagePercent(), core.usagePercent()};
        return new double[0];
    }

    private static void drawEncDecGauge(
            TextGraphics g, int x, int y, int w, String label, Double value, double[] history) {
        String pctStr = percent(value);
        int barW = w - label.length() - pctStr.length() - 2;
        Theme.put(g, x, y, label.length(), label, Theme.inkMuted(), false);
        if (barW >= 3) {
            int barX = x + label.length() + 1;
            int filled = value == null ? 0
                    : (int) Math.round(barW * Math.max(0.0, Math.min(100.0, value)) / 100.0);
            if (filled > 0) {
                Theme.Gradient gradient = Theme.gpuGradient();
                for (int i = 0; i < filled; i++) {
                    double ratio = barW <= 1 ? 0.5 : (double) i / (barW - 1);
                    Theme.put(g, barX + i, y, 1, "━", gradient.at(ratio));
                }
            }
            int remaining = barW - filled;
            if (remaining > 0) {
                if (hasPositiveFiniteSample(history))
                    Sparkline.draw(g, barX + filled, y, remaining, history, Theme.baseline(), Theme.BRAILLE);
                else
                    Theme.put(g, barX + filled, y, remaining, "─".repeat(remaining), Theme.baseline());
            }
        }
        if (label.length() + 1 + pctStr.length() <= w) {
            int rx = x + w - pctStr.length();
            boolean active = value != null && value > 0.0;
            Theme.put(g, rx, y, pctStr.length(), pctStr,
                    active ? Theme.utilizationColor(value) : Theme.inkMuted(), active);
        }
    }

    private static void drawCenteredMuted(TextGraphics g, int x, int y, int w, String text) {
        if (w <= 0 || text == null || text.isEmpty())
            return;
        int cx = x + Math.max(0, (w - text.length()) / 2);
        Theme.put(g, cx, y, Math.max(0, x + w - cx), text, Theme.inkMuted());
    }

    // -------------------------------------------------------------------------
    // Shared border title & formatting helpers
    // -------------------------------------------------------------------------

    private static void drawMetricTitle(
            TextGraphics graphics, int x, int y, int width,
            String label, String modelName, Double usage, Double temp,
            String extraText, TextColor extraColor,
            String rightText, TextColor rightColor, boolean selected) {
        int budget = width - 4;
        if (budget <= 0)
            return;
        TextColor labelColor = selected ? Theme.accent()
                : (rightColor != null ? rightColor : Theme.inkSecondary());
        String prefix = selected ? " ▸ " : " ";
        String arrow = " › ";
        int maxCol = x + width - 2;

        String rightBadge = rightText != null ? (rightText.startsWith(" ") ? rightText : " " + rightText) : null;
        String rightBlock = rightBadge != null ? rightBadge + arrow : arrow;
        boolean showRight = rightBadge != null && budget - rightBlock.length() >= 10;
        int leftLimit = showRight ? maxCol - rightBlock.length() : maxCol - arrow.length();
        int leftBudget = leftLimit - (x + 2);

        String usageText = usage != null ? percent(usage) : null;
        String tempText = temp != null ? temperature(temp) : null;
        int compactStatsLen = (usageText != null ? usageText.length() : 0)
                + (usageText != null && tempText != null ? 1 : 0)
                + (tempText != null ? tempText.length() : 0);
        int baseLen = prefix.length() + label.length();
        int statsExtra = compactStatsLen > 0 ? 1 + compactStatsLen : 0;
        boolean includeModelWide = modelName != null && !modelName.isEmpty()
                && baseLen + 3 + modelName.length() + statsExtra <= leftBudget;
        boolean includeModel = includeModelWide
                || (modelName != null && !modelName.isEmpty()
                        && baseLen + 1 + modelName.length() + statsExtra <= leftBudget);

        int col = x + 2;
        col = putSegment(graphics, col, y, leftLimit, prefix, labelColor, true);
        col = putSegment(graphics, col, y, leftLimit, label, labelColor, true);
        if (includeModel) {
            col = putSegment(graphics, col, y, leftLimit, includeModelWide ? " · " : " ", Theme.inkMuted(), false);
            col = putSegment(graphics, col, y, leftLimit, modelName, Theme.ink(), true);
        }
        if (usageText == null && tempText == null) {
            if (!includeModel && col + 1 < leftLimit) {
                String sep = col + 3 + 3 <= leftLimit ? " · " : " ";
                col = putSegment(graphics, col, y, leftLimit, sep, Theme.inkMuted(), false);
                col = putSegment(graphics, col, y, leftLimit, "n/a", Theme.inkMuted(), true);
            }
        } else {
            if (usageText != null && col + 1 < leftLimit) {
                String sep = col + 3 + compactStatsLen <= leftLimit ? " · " : " ";
                if (col + sep.length() + usageText.length() <= leftLimit) {
                    col = putSegment(graphics, col, y, leftLimit, sep, Theme.inkMuted(), false);
                    col = putSegment(graphics, col, y, leftLimit, usageText, Theme.utilizationColor(usage), true);
                }
            }
            if (tempText != null && col + 1 < leftLimit) {
                String sep = (includeModel || usageText == null) && col + 3 + tempText.length() <= leftLimit
                        ? " · " : " ";
                if (col + sep.length() + tempText.length() <= leftLimit) {
                    col = putSegment(graphics, col, y, leftLimit, sep, Theme.inkMuted(), false);
                    col = putSegment(graphics, col, y, leftLimit, tempText, Theme.temperatureColor(temp), true);
                }
            }
            if (extraText != null && col + 1 < leftLimit) {
                String sep = col + 3 + extraText.length() <= leftLimit ? " · " : " ";
                if (col + sep.length() + extraText.length() <= leftLimit) {
                    col = putSegment(graphics, col, y, leftLimit, sep, Theme.inkMuted(), false);
                    col = putSegment(graphics, col, y, leftLimit, extraText,
                            extraColor != null ? extraColor : Theme.ink(), true);
                }
            }
        }

        if (showRight) {
            int rx = maxCol - rightBlock.length();
            Theme.put(graphics, rx, y, rightBadge.length(), rightBadge,
                    rightColor != null ? rightColor : Theme.ink(), false);
            Theme.put(graphics, rx + rightBadge.length(), y, arrow.length(), arrow,
                    selected ? Theme.accent() : Theme.inkMuted(), selected);
        } else {
            int ax = Math.min(col, maxCol - arrow.length());
            Theme.put(graphics, ax, y, arrow.length(), arrow,
                    selected ? Theme.accent() : Theme.inkMuted(), selected);
        }
    }

    static void drawSplitTitle(
            TextGraphics graphics, int x, int y, int width,
            String label, String valueText, TextColor valueColor,
            String rightText, TextColor rightColor, boolean selected) {
        int budget = width - 4;
        if (budget <= 0)
            return;
        TextColor labelColor = selected ? Theme.accent()
                : (rightColor != null ? rightColor : Theme.inkSecondary());
        String prefix = selected ? " ▸ " : " ";
        String arrow = " › ";
        int maxCol = x + width - 2;

        String rightBlock = rightText != null ? " " + rightText + arrow : arrow;
        boolean showRight = rightText != null && budget - rightBlock.length() >= 10;
        int leftLimit = showRight ? maxCol - rightBlock.length() - 1 : maxCol - arrow.length();

        int col = x + 2;
        col = putSegment(graphics, col, y, leftLimit, prefix, labelColor, true);
        col = putSegment(graphics, col, y, leftLimit, label, labelColor, true);
        if (valueText != null && !valueText.isEmpty() && col + 1 < leftLimit) {
            String sep = col + 3 + valueText.length() <= leftLimit ? " · " : " ";
            col = putSegment(graphics, col, y, leftLimit, sep, Theme.inkMuted(), false);
            col = putSegment(graphics, col, y, leftLimit, valueText, valueColor, true);
        }

        if (showRight) {
            int rx = maxCol - rightBlock.length();
            String badge = " " + rightText;
            Theme.put(graphics, rx, y, badge.length(), badge, rightColor != null ? rightColor : Theme.ink(), false);
            Theme.put(graphics, rx + badge.length(), y, arrow.length(), arrow,
                    selected ? Theme.accent() : Theme.inkMuted(), selected);
        } else {
            int ax = Math.min(col, maxCol - arrow.length());
            Theme.put(graphics, ax, y, arrow.length(), arrow,
                    selected ? Theme.accent() : Theme.inkMuted(), selected);
        }
    }

    static String shortGpuName(String rawName) {
        if (rawName == null || rawName.isBlank())
            return "GPU";
        String trimmed = rawName.trim();
        int open = trimmed.indexOf('[');
        int close = trimmed.indexOf(']', open + 1);
        if (open >= 0 && close > open + 1) {
            String inside = trimmed.substring(open + 1, close).trim();
            if (!inside.isEmpty())
                return inside;
        }
        return trimmed;
    }

    static String formatFrequencyHz(Long hz) {
        if (hz == null || hz <= 0)
            return null;
        if (hz >= 1_000_000_000L)
            return String.format(Locale.US, "%.1f GHz", hz / 1_000_000_000.0);
        return String.format(Locale.US, "%3d MHz", hz / 1_000_000L);
    }

    private static String formatFrequencyCompactHz(Long hz) {
        if (hz == null || hz <= 0)
            return null;
        if (hz >= 1_000_000_000L)
            return String.format(Locale.US, "%.1fG", hz / 1_000_000_000.0);
        return String.format(Locale.US, "%3dM", hz / 1_000_000L);
    }

    static String fitFrequencyHz(Long hz, int maxWidth) {
        if (hz == null || hz <= 0 || maxWidth <= 0)
            return null;
        String full = formatFrequencyHz(hz);
        if (full != null && full.length() <= maxWidth)
            return full;
        String compact = formatFrequencyCompactHz(hz);
        if (compact != null && compact.length() <= maxWidth)
            return compact;
        return null;
    }

    static String formatWatts(Double watts) {
        if (watts == null)
            return "n/a";
        return watts < 99.995
                ? String.format(Locale.US, "%5.2fW", watts)
                : String.format(Locale.US, "%5.1fW", watts);
    }

    static String formatLoadAverage(RCpuSnapshot.LoadAverage load) {
        if (load == null)
            return "n/a";
        return formatLoadPart(load.oneMinute()) + " "
                + formatLoadPart(load.fiveMinutes()) + " "
                + formatLoadPart(load.fifteenMinutes());
    }

    static String formatByteRate(Long bytesPerSecond) {
        if (bytesPerSecond == null)
            return "n/a";
        if (bytesPerSecond >= BYTES_PER_GIB) {
            double g = bytesPerSecond / BYTES_PER_GIB;
            return g >= 99.95
                    ? String.format(Locale.US, "%4.0f GiB/s", g)
                    : String.format(Locale.US, "%4.1f GiB/s", g);
        }
        if (bytesPerSecond >= BYTES_PER_MIB) {
            double m = bytesPerSecond / BYTES_PER_MIB;
            return m >= 99.95
                    ? String.format(Locale.US, "%4.0f MiB/s", m)
                    : String.format(Locale.US, "%4.1f MiB/s", m);
        }
        double k = bytesPerSecond / BYTES_PER_KIB;
        return k >= 99.95
                ? String.format(Locale.US, "%4.0f KiB/s", k)
                : String.format(Locale.US, "%4.1f KiB/s", k);
    }

    static String formatBytesBinary(Long bytes) {
        if (bytes == null)
            return "n/a";
        if (bytes >= BYTES_PER_GIB)
            return String.format(Locale.US, "%.2f GiB", bytes / BYTES_PER_GIB);
        if (bytes >= BYTES_PER_MIB)
            return String.format(Locale.US, "%.0f MiB", bytes / BYTES_PER_MIB);
        return String.format(Locale.US, "%.0f KiB", bytes / BYTES_PER_KIB);
    }

    static String formatVramUsed(RGpuSnapshot gpu) {
        if (gpu.memoryUsedBytes() == null)
            return "n/a";
        String base = formatBytesBinary(gpu.memoryUsedBytes());
        if (gpu.memoryTotalBytes() != null && gpu.memoryTotalBytes() > 0)
            return base + " (" + percent(ratio(gpu.memoryUsedBytes(), gpu.memoryTotalBytes())) + ")";
        return base;
    }

    static String formatPowerPair(Double watts, Double limitWatts) {
        if (watts == null)
            return "n/a";
        String cur = String.format(Locale.US, "%.1fW", watts);
        return limitWatts != null && limitWatts > 0
                ? cur + "/" + String.format(Locale.US, "%.0fW", limitWatts)
                : cur;
    }

    private static String formatMhz(Long mhz) {
        return mhz == null ? "n/a" : String.format(Locale.US, "%4d MHz", mhz);
    }

    private static String formatVramPairNoPercent(RGpuSnapshot gpu) {
        if (gpu.memoryUsedBytes() == null && gpu.memoryTotalBytes() == null)
            return "n/a";
        String used = gpu.memoryUsedBytes() == null ? "n/a" : formatBytesCompact(gpu.memoryUsedBytes());
        String total = gpu.memoryTotalBytes() == null ? "n/a" : formatBytesCompact(gpu.memoryTotalBytes()).trim();
        return used + "/" + total;
    }

    private static String formatBytesCompact(long bytes) {
        if (bytes >= BYTES_PER_GIB) {
            double g = bytes / BYTES_PER_GIB;
            return g >= 99.95
                    ? String.format(Locale.US, "%4.0fG", g)
                    : String.format(Locale.US, "%4.1fG", g);
        }
        if (bytes >= BYTES_PER_MIB) {
            double m = bytes / BYTES_PER_MIB;
            return m >= 999.5
                    ? String.format(Locale.US, "%4.1fG", bytes / BYTES_PER_GIB)
                    : String.format(Locale.US, "%4.0fM", m);
        }
        return String.format(Locale.US, "%4.0fK", bytes / BYTES_PER_KIB);
    }

    private static String formatGiBShort(long bytes) {
        return String.format(Locale.US, "%.1f", bytes / BYTES_PER_GIB);
    }

    private static String formatGiBPadded(long bytes, int width) {
        return String.format(Locale.US, "%" + width + ".1f", bytes / BYTES_PER_GIB);
    }

    private static String formatLoadPart(Double value) {
        return value == null ? "n/a" : String.format(Locale.US, "%.2f", value);
    }

    private static String shortCpuModel(String model) {
        if (model == null || model.isBlank())
            return "";
        String trimmed = model.replace("(R)", "").replace("(TM)", "").replace("CPU", "").trim();
        int atIdx = trimmed.indexOf('@');
        if (atIdx > 0)
            trimmed = trimmed.substring(0, atIdx).trim();
        trimmed = trimmed.replaceAll("\\s{2,}", " ");
        if (trimmed.startsWith("Intel Core "))
            trimmed = trimmed.substring("Intel Core ".length()).trim();
        return trimmed;
    }

    private static double[] normalizeToPercent(double[] samples) {
        double max = 1.0;
        for (double value : samples) {
            if (Double.isFinite(value) && value > max)
                max = value;
        }
        double[] out = new double[samples.length];
        for (int index = 0; index < samples.length; index++) {
            double value = samples[index];
            out[index] = Double.isFinite(value) && value > 0 ? Math.min(100.0, value * 100.0 / max) : 0.0;
        }
        return out;
    }

    private static int putSegment(
            TextGraphics g, int col, int y, int limit, String text, TextColor color, boolean bold) {
        if (text == null || text.isEmpty() || col >= limit)
            return col;
        String clipped = Theme.clipToWidth(text, limit - col);
        Theme.put(g, col, y, clipped.length(), clipped, color, bold);
        return col + clipped.length();
    }

    private static String tileError(
            RDashboardSnapshot snapshot, String legacyError,
            String providerKey, boolean missingData, boolean acceptLegacyError) {
        if (snapshot != null && !snapshot.errors().isEmpty()) {
            String err = snapshot.errors().get(providerKey);
            return err != null && missingData ? err : null;
        }
        return acceptLegacyError ? legacyError : null;
    }

    private static boolean hasFiniteSample(double[] samples) {
        if (samples == null)
            return false;
        for (double sample : samples) {
            if (Double.isFinite(sample))
                return true;
        }
        return false;
    }

    private static boolean hasPositiveFiniteSample(double[] samples) {
        if (samples == null)
            return false;
        for (double sample : samples) {
            if (Double.isFinite(sample) && sample > 0)
                return true;
        }
        return false;
    }

    private static String formatDoublePercent(double value) {
        return Double.isFinite(value) ? String.format(Locale.US, "%.0f%%", value) : "n/a";
    }

    private static String percent(Double value) {
        return value == null ? "n/a" : String.format(Locale.US, "%3.0f%%", value);
    }

    private static String temperature(Double value) {
        return value == null ? "n/a" : String.format(Locale.US, "%2.0f°C", value);
    }

    private static double ratio(long used, long total) {
        return total == 0 ? 0 : used * 100.0 / total;
    }
}
