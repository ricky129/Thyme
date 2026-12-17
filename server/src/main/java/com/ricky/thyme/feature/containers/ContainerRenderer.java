package com.ricky.thyme.feature.containers;

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.graphics.TextGraphics;
import com.ricky.thyme.ui.PageChrome;
import com.ricky.thyme.ui.Theme;
import com.ricky.thyme.ui.widgets.Overlay;
import com.ricky.thyme.ui.widgets.Panel;
import com.ricky.thyme.ui.widgets.StatCard;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Render-only responsive composition and card hit-testing for {@link ContainerPage}.
 */
public final class ContainerRenderer {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int CARD_HEIGHT = 5;
    private static final int COLUMN_GAP = 1;

    private ContainerRenderer() {
    }

    /** Bounds of one container card in terminal coordinates. */
    public record CardRect(int containerIndex, int x, int y, int width, int height) {
        public boolean contains(int col, int row) {
            return col >= x && col < x + width && row >= y && row < y + height;
        }
    }

    public static int gridColumns(int width) {
        if (width < 78)
            return 2;
        if (width < 112)
            return 3;
        return width < 160 ? 4 : 5;
    }

    private static boolean showsKpis(TerminalSize size) {
        return size.getRows() - 4 >= 14 && size.getColumns() >= 60;
    }

    private static int gridY(TerminalSize size) {
        return showsKpis(size) ? 7 : 2;
    }

    private static int gridHeight(TerminalSize size) {
        return size.getRows() - 1 - gridY(size);
    }

    private static int rowGap(TerminalSize size) {
        return gridHeight(size) >= 18 ? 1 : 0;
    }

    public static int visibleRows(TerminalSize size) {
        int gap = rowGap(size);
        return Math.max(1, (gridHeight(size) + gap) / (CARD_HEIGHT + gap));
    }

    public static List<CardRect> computeCards(TerminalSize size, int containerCount, int scrollRow) {
        if (size == null || size.getColumns() < 48 || size.getRows() < 15)
            return List.of();
        int width = size.getColumns();
        int cols = gridColumns(width);
        int gap = rowGap(size);
        int baseWidth = (width - COLUMN_GAP * (cols - 1)) / cols;
        int first = scrollRow * cols;
        int last = Math.min(containerCount, (scrollRow + visibleRows(size)) * cols);
        List<CardRect> cards = new ArrayList<>();
        for (int index = first; index < last; index++) {
            int column = index % cols;
            int x = column * (baseWidth + COLUMN_GAP);
            int w = column == cols - 1 ? width - x : baseWidth;
            int y = gridY(size) + (index / cols - scrollRow) * (CARD_HEIGHT + gap);
            cards.add(new CardRect(index, x, y, w, CARD_HEIGHT));
        }
        return List.copyOf(cards);
    }

    public static int hitTestCard(TerminalSize size, int containerCount, int scrollRow, int col, int row) {
        for (CardRect card : computeCards(size, containerCount, scrollRow)) {
            if (card.contains(col, row))
                return card.containerIndex();
        }
        return -1;
    }

    public static int clampScroll(TerminalSize size, int itemCount, int selectedIndex, int currentScroll) {
        int cols = gridColumns(size.getColumns());
        int rowsVisible = visibleRows(size);
        int selectedRow = selectedIndex / cols;
        int scroll = currentScroll;
        if (selectedRow < scroll)
            scroll = selectedRow;
        else if (selectedRow >= scroll + rowsVisible)
            scroll = selectedRow - rowsVisible + 1;
        int totalRows = (itemCount + cols - 1) / cols;
        return Math.max(0, Math.min(scroll, Math.max(0, totalRows - rowsVisible)));
    }

    public static void render(
            TextGraphics graphics,
            TerminalSize size,
            ContainerViewState state,
            ContainerIconCache iconCache) {
        int width = size.getColumns();
        int height = size.getRows();

        graphics.setBackgroundColor(Theme.page());
        graphics.fill(' ');

        if (height < 15 || width < 48) {
            Panel.draw(graphics, 0, 0, width, height, "THYME");
            Theme.put(graphics, 2, Math.max(1, height / 2), width - 4,
                    "Terminal too small (" + width + "x" + height + "). Minimum 48x15.", Theme.warm());
            return;
        }

        drawHeader(graphics, width, state);
        drawFooter(graphics, width, height - 1, state);
        drawBody(graphics, size, state, iconCache);

        if (state.details())
            drawDetailOverlay(graphics, width, height, state, iconCache);
        if (state.pendingAction() != null)
            drawConfirmOverlay(graphics, width, height, state);
    }

    private static void drawHeader(TextGraphics graphics, int width, ContainerViewState state) {
        Theme.put(graphics, 1, 0, 7, "THYME", Theme.accent(), true);
        int total = state.allContainers().size();
        int shown = state.filteredContainers().size();
        String title = state.filterQuery().isEmpty() ? "Containers · " + total
                : "Containers · " + shown + "/" + total + " (filtered)";
        Theme.put(graphics, 9, 0, Math.max(0, width - 10), title, Theme.inkSecondary());

        String currentErr = state.error();
        String healthStatus = currentErr == null ? "● running" : "● error";
        TextColor healthColor = currentErr == null ? Theme.good() : Theme.critical();

        String liveText = "LIVE • " + (state.lastSampleTime() != null
                ? java.time.LocalTime.ofInstant(state.lastSampleTime(), ZoneId.systemDefault()).format(TIME_FMT)
                : "--:--:--");

        String rightStatus = healthStatus + "   " + liveText;
        int rightX = Math.max(20, width - rightStatus.length() - 1);
        if (rightX < width - 1) {
            Theme.put(graphics, rightX, 0, healthStatus.length(), healthStatus, healthColor);
            int liveX = rightX + healthStatus.length() + 3;
            if (liveX < width)
                Theme.put(graphics, liveX, 0, width - liveX, liveText, Theme.inkMuted());
        }

        graphics.setForegroundColor(Theme.hairline());
        graphics.drawLine(0, 1, width - 1, 1, Theme.H);
    }

    private static void drawFooter(TextGraphics graphics, int width, int y, ContainerViewState state) {
        String hints = null;
        if (state.pendingAction() != null)
            hints = "y confirm  n cancel  Esc close";
        else if (state.filtering())
            hints = "Filter: " + state.filterQuery() + "_   (Enter apply · Esc cancel)";
        else if (!state.filterQuery().isEmpty())
            hints = "Filter: " + state.filterQuery() + "   (/ edit · Esc clear)   ↑↓ select  Enter details";
        else if (!state.touchMode())
            hints = state.details()
                    ? (state.readOnly()
                            ? "←/→ container  ↑↓ select/expand log  read-only  Esc close"
                            : "←/→ container  ↑↓ select/expand log  a start  s stop  r restart  Esc close")
                    : "←↑↓→ select  Click/Enter details  t theme  / filter  r refresh  q quit";
        TextColor hintColor = state.filtering() ? Theme.accent() : Theme.inkMuted();
        PageChrome.drawFooter(graphics, width, y, 1, state.touchMode(), hints, hintColor);
    }

    private static void drawBody(
            TextGraphics graphics,
            TerminalSize size,
            ContainerViewState state,
            ContainerIconCache iconCache) {
        int width = size.getColumns();
        int y = 2;
        List<RContainerSnapshot> all = state.allContainers();
        List<RContainerSnapshot> list = state.filteredContainers();
        long total = all.size();
        long running = all.stream().filter(c -> "running".equalsIgnoreCase(c.state())).count();
        long stopped = total - running;
        int restarts = all.stream().mapToInt(RContainerSnapshot::restartCount).sum();

        if (showsKpis(size)) {
            int kpiH = 4;
            int numCards = 4;
            int cardW = Math.max(12, (width - (numCards - 1)) / numCards);
            int kpiX = 0;

            StatCard.draw(graphics, kpiX, y, cardW, kpiH, "Total", String.valueOf(total),
                    Theme.ink(), new double[0], "configured", false);
            kpiX += cardW + 1;
            StatCard.draw(graphics, kpiX, y, cardW, kpiH, "Running", String.valueOf(running),
                    running > 0 ? Theme.good() : Theme.inkMuted(), new double[0], "active", false);
            kpiX += cardW + 1;
            StatCard.draw(graphics, kpiX, y, cardW, kpiH, "Stopped", String.valueOf(stopped),
                    stopped > 0 ? Theme.warm() : Theme.inkMuted(), new double[0], "exited", false);
            kpiX += cardW + 1;
            int lastW = Math.max(12, width - kpiX);
            StatCard.draw(graphics, kpiX, y, lastW, kpiH, "Restarts", String.valueOf(restarts),
                    restarts > 0 ? Theme.critical() : Theme.inkMuted(), new double[0], "all time", false);
        }

        int gridY = gridY(size);
        String currentErr = state.error();
        if (currentErr != null || list.isEmpty()) {
            Panel.draw(graphics, 0, gridY, width, gridHeight(size),
                    state.filterQuery().isEmpty() ? "Containers · " + total
                    : "Containers · " + list.size() + "/" + total + " (filtered)");
            String text;
            TextColor color = Theme.inkMuted();
            if (currentErr != null) {
                text = "Docker unavailable: " + currentErr;
                color = Theme.critical();
            } else if (state.filterQuery().isEmpty())
                text = "No containers found. " + state.message();
            else
                text = "No containers match '" + state.filterQuery() + "'. Press Esc to clear filter.";
            Theme.put(graphics, 2, gridY + 2, width - 4, text, color);
            return;
        }

        for (CardRect card : computeCards(size, list.size(), state.scrollRow()))
            drawContainerCard(graphics, card, list.get(card.containerIndex()),
                    card.containerIndex() == state.selectedIndex(), iconCache);
    }

    private static void drawContainerCard(
            TextGraphics graphics,
            CardRect card,
            RContainerSnapshot c,
            boolean isSelected,
            ContainerIconCache iconCache) {
        graphics.setBackgroundColor(Theme.page());
        Panel.draw(graphics, card.x(), card.y(), card.width(), card.height(), null,
                isSelected ? Theme.accent() : Theme.hairline());
        int budget = card.width() - 4;
        if (budget > 0) {
            String title = (isSelected ? " ▸ " : " ") + c.name() + " › ";
            Theme.put(graphics, card.x() + 2, card.y(), budget, Theme.clipToWidth(title, budget),
                    isSelected ? Theme.accent() : Theme.inkSecondary(), true);
        }
        int ix = Panel.interiorX(card.x());
        int iy = Panel.interiorY(card.y());
        int iw = Panel.interiorW(card.width());
        boolean isRunning = "running".equalsIgnoreCase(c.state());
        ContainerIconCache.Icon icon = iconCache.resolve(c);
        TextColor iconColor = icon.placeholder() ? Theme.inkMuted()
                : isRunning ? Theme.cpuSeries() : Theme.warm();
        String[] rows = icon.rows(Theme.BRAILLE);
        for (int row = 0; row < rows.length; row++)
            Theme.put(graphics, ix + 1, iy + row, 6, rows[row], iconColor);
        int metaX = ix + 8;
        int metaW = iw - 8;
        if (metaW <= 0)
            return;
        String state = (isRunning ? "● " : "○ ") + c.state();
        if (c.restartCount() > 0 && state.length() + 5 <= metaW)
            state = state + " ↻" + c.restartCount();
        Theme.put(graphics, metaX, iy, metaW, state, isRunning ? Theme.good() : Theme.warm());
        Theme.put(graphics, metaX, iy + 1, metaW, "CPU " + blank(c.cpuPercent()),
                Theme.inkSecondary());
        Theme.put(graphics, metaX, iy + 2, metaW, "MEM " + usedMemory(c.memoryUsage()),
                Theme.inkMuted());
    }

    private static void drawDetailOverlay(
            TextGraphics graphics,
            int termW,
            int termH,
            ContainerViewState state,
            ContainerIconCache iconCache) {
        RContainerSnapshot c = state.selectedContainer();
        if (c == null)
            return;

        PageChrome.OverlayRect rect = PageChrome.computeOverlayRect(new TerminalSize(termW, termH));
        if (rect == null)
            return;
        boolean fullWidth = termW < 100;
        int ow = rect.width();
        int oh = rect.height();
        int ox = rect.x();
        int oy = rect.y();

        graphics.setBackgroundColor(Theme.surface());
        int fillHeight = fullWidth ? termH - oy : oh;
        graphics.fillRectangle(new TerminalPosition(ox, oy), new TerminalSize(ow, fillHeight), ' ');

        Panel.draw(graphics, ox, oy, ow, oh, c.name() + "  ·  Esc close");

        int ix = ox + 2;
        int iy = oy + 2;
        int iw = ow - 4;

        boolean showIcon = ow >= 60;
        int headW = showIcon ? iw - 8 : iw;
        if (showIcon) {
            ContainerIconCache.Icon icon = iconCache.resolve(c);
            String[] iconRows = icon.rows(Theme.BRAILLE);
            for (int row = 0; row < iconRows.length; row++)
                Theme.put(graphics, ox + ow - 9, iy + row, 6, iconRows[row],
                        icon.placeholder() ? Theme.inkMuted() : Theme.cpuSeries());
        }
        Theme.put(graphics, ix, iy, headW, "Image: " + c.image(), Theme.inkSecondary());
        iy++;
        Theme.put(graphics, ix, iy, headW, "ID: " + c.id(), Theme.inkMuted());
        iy++;
        Theme.put(graphics, ix, iy, headW, "State: " + c.state() + " (" + c.status() + ")",
                "running".equalsIgnoreCase(c.state()) ? Theme.good() : Theme.warm());
        iy++;
        Theme.put(graphics, ix, iy, iw, "Uptime: " + c.runningFor() + "  •  Restarts: " + c.restartCount()
                + "  •  Exit code: " + (c.exitCode() == null ? "n/a" : c.exitCode()), Theme.inkSecondary());
        iy++;
        Theme.put(graphics, ix, iy, iw, "CPU: " + blank(c.cpuPercent()) + "  •  Memory: " + usedMemory(c.memoryUsage())
                + " (" + blank(c.memoryPercent()) + ")  •  PIDs: " + blank(c.processCount()), Theme.inkSecondary());
        iy++;
        Theme.put(graphics, ix, iy, iw, "Network I/O: " + blank(c.networkIo()) + "  •  Block I/O: "
                + blank(c.blockIo()), Theme.inkSecondary());
        iy++;

        iy++;
        String logText = state.logs();
        if (logText == null) {
            Theme.put(graphics, ix, iy, iw, "Loading recent logs...", Theme.accent());
        } else {
            List<String> logLines = logText.lines().toList();
            Theme.put(graphics, ix, iy, iw, "Recent logs (" + logLines.size()
                    + " lines, ↑/↓ scroll & expand, ←/→ container):", Theme.accent());
            iy++;

            int availableLogRows = Math.max(1, oy + oh - 2 - iy);
            drawScrollableLogs(graphics, ix, iy, iw, availableLogRows, logLines, state.selectedLogLine());
        }

        String actions = "←/→ container  ↑↓ select/expand log  a start  s stop  r restart  Esc close";
        Theme.put(graphics, ix, oy + oh - 2, iw, actions, Theme.accent());
    }

    private static void drawScrollableLogs(
            TextGraphics graphics, int x, int y, int w, int maxRows, List<String> logLines, int selectedLogLine) {
        if (logLines.isEmpty() || maxRows <= 0)
            return;

        int sel = Math.max(0, Math.min(selectedLogLine, logLines.size() - 1));
        List<String> wrappedSelected = wrapText(logLines.get(sel), Math.max(10, w - 2));
        int selectedHeight = Math.min(maxRows, wrappedSelected.size());

        int halfRemaining = Math.max(0, (maxRows - selectedHeight) / 2);
        int start = Math.max(0, sel - halfRemaining);
        if (start + maxRows - selectedHeight + 1 > logLines.size())
            start = Math.max(0, logLines.size() - (maxRows - selectedHeight + 1));

        int curY = y;
        int remainingRows = maxRows;

        for (int i = start; i < logLines.size() && remainingRows > 0; i++) {
            boolean isSelected = i == sel;
            String rawLine = logLines.get(i);
            boolean isError = looksLikeError(rawLine);

            if (isSelected) {
                TextColor selectedColor = isError ? Theme.critical() : Theme.accent();
                for (int sub = 0; sub < wrappedSelected.size() && remainingRows > 0; sub++) {
                    String prefix = (sub == 0) ? "› " : "  ";
                    Theme.put(graphics, x, curY, w, prefix + wrappedSelected.get(sub), selectedColor, true);
                    curY++;
                    remainingRows--;
                }
            } else {
                Theme.put(graphics, x + 2, curY, w - 2, rawLine, isError ? Theme.critical() : Theme.inkMuted());
                curY++;
                remainingRows--;
            }
        }
    }

    private static List<String> wrapText(String text, int width) {
        String clean = Theme.sanitize(text);
        if (clean.isBlank())
            return List.of("");
        if (width <= 0)
            return List.of(clean);
        List<String> lines = new ArrayList<>();
        int length = clean.length();
        int offset = 0;
        while (offset < length) {
            int end = Math.min(offset + width, length);
            lines.add(clean.substring(offset, end));
            offset = end;
        }
        return lines;
    }

    private static void drawConfirmOverlay(
            TextGraphics graphics, int termW, int termH, ContainerViewState state) {
        RContainerSnapshot c = state.selectedContainer();
        String cName = c != null ? c.name() : "container";
        List<String> lines = List.of(
                "Are you sure you want to " + state.pendingAction() + " " + cName + "?",
                "",
                "Press 'y' to confirm or 'n' / Esc to cancel."
        );
        Overlay.draw(graphics, termW, termH, 50, 9, "Confirm Action", lines, 0, "y confirm  ·  n cancel");
    }

    static boolean looksLikeError(String line) {
        return line.matches("(?i).*\\b(error|err|fatal|panic|failed|exception|warning)\\b.*");
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? "n/a" : value;
    }

    private static String usedMemory(String value) {
        if (value == null || value.isBlank())
            return "n/a";
        int slash = value.indexOf('/');
        String used = slash >= 0 ? value.substring(0, slash).strip() : value.strip();
        return used.isEmpty() ? "n/a" : used;
    }
}
