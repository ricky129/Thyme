package com.ricky.thyme.feature.dashboard;

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.graphics.TextGraphics;
import com.ricky.thyme.feature.telemetry.EventLogBuffer;
import com.ricky.thyme.ui.PageChrome;
import com.ricky.thyme.ui.Theme;
import com.ricky.thyme.ui.widgets.Panel;
import com.ricky.thyme.ui.widgets.StatusPill;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Render-only drill-in overlay for {@link EventLogBuffer}, modeled on
 * {@code ContainerPage}'s scrollable and expandable log viewer.
 */
final class EventsOverlayRenderer {

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    private EventsOverlayRenderer() {
        // Render-only utility class.
    }

    static List<EventLogBuffer.Event> filteredNewestFirst(EventLogBuffer eventLog, String eventFilter) {
        if (eventLog == null)
            return List.of();
        String query = eventFilter == null || eventFilter.isBlank()
                ? null : eventFilter.toLowerCase(Locale.ROOT);
        List<EventLogBuffer.Event> snapshot = eventLog.snapshot();
        List<EventLogBuffer.Event> result = new ArrayList<>(snapshot.size());
        for (int index = snapshot.size() - 1; index >= 0; index--) {
            EventLogBuffer.Event event = snapshot.get(index);
            if (query == null
                    || event.message().toLowerCase(Locale.ROOT).contains(query)
                    || event.severity().name().toLowerCase(Locale.ROOT).contains(query))
                result.add(event);
        }
        return List.copyOf(result);
    }

    enum ControlHit {
        FILTER, CLEAR
    }

    static int filterStartX(int ix, int iw, boolean hasFilter) {
        return Math.max(ix, ix + iw - (hasFilter ? 16 : 8));
    }

    static ControlHit hitTestControl(TerminalSize size, boolean hasFilter, int col, int row) {
        return hitTestControl(size, hasFilter, col, row, false);
    }

    static ControlHit hitTestControl(TerminalSize size, boolean hasFilter, int col, int row, boolean touchMode) {
        PageChrome.OverlayRect rect = PageChrome.computeOverlayRect(size);
        if (rect == null)
            return null;
        boolean rowMatches = touchMode
                ? row >= rect.y() + 1 && row <= rect.y() + 3
                : row == rect.y() + 2;
        if (!rowMatches)
            return null;
        int fx = filterStartX(rect.x() + 2, rect.width() - 4, hasFilter);
        if (col >= fx && col < fx + 8)
            return ControlHit.FILTER;
        if (hasFilter && col >= fx + 9 && col < fx + 16)
            return ControlHit.CLEAR;
        return null;
    }

    static void draw(
            TextGraphics graphics,
            int termWidth,
            int termHeight,
            EventLogBuffer eventLog,
            boolean filteringEvents,
            String eventFilter,
            int selectedIndex,
            boolean touchMode) {
        PageChrome.OverlayRect rect =
                PageChrome.computeOverlayRect(new TerminalSize(termWidth, termHeight));
        if (rect == null)
            return;
        boolean fullWidth = termWidth < 100;
        int ox = rect.x();
        int oy = rect.y();
        int ow = rect.width();
        int oh = rect.height();

        graphics.setBackgroundColor(Theme.surface());
        int fillHeight = fullWidth ? termHeight - 1 - oy : oh;
        graphics.fillRectangle(new TerminalPosition(ox, oy), new TerminalSize(ow, Math.max(1, fillHeight)), ' ');
        Panel.draw(graphics, ox, oy, ow, oh, touchMode ? "Events" : "Events  ·  Esc close", Theme.overlayBorder());

        int ix = ox + 2;
        int iy = oy + 2;
        int iw = ow - 4;
        if (iw < 8 || oh < 6)
            return;

        List<EventLogBuffer.Event> items = filteredNewestFirst(eventLog, eventFilter);
        int critical = 0;
        int warm = 0;
        int good = 0;
        for (EventLogBuffer.Event event : items) {
            switch (event.severity()) {
                case CRITICAL -> critical++;
                case WARM -> warm++;
                case GOOD -> good++;
                default -> throw new IllegalStateException("Unexpected severity: " + event.severity());
            }
        }

        boolean hasFilter = eventFilter != null && !eventFilter.isEmpty();
        int fx = filterStartX(ix, iw, hasFilter);
        drawSummaryLine(graphics, ix, iy, Math.max(0, fx - ix - 1), items.size(), critical, warm, good);
        putPiece(graphics, fx, iy, ix + iw, "[Filter]",
                (filteringEvents || hasFilter) ? Theme.accent() : Theme.inkSecondary(), true);
        if (hasFilter)
            putPiece(graphics, fx + 9, iy, ix + iw, "[Clear]", Theme.inkMuted(), false);
        iy++;

        if (filteringEvents || hasFilter) {
            String filterBar = filteringEvents
                    ? "Filter: " + (eventFilter == null ? "" : eventFilter) + "_   (Enter apply · Esc clear)"
                    : "Filter: \"" + eventFilter + "\"   (/ edit · Esc clear)";
            Theme.put(graphics, ix, iy, iw, filterBar, Theme.accent(), true);
            iy++;
        }

        String listHeader = touchMode
                ? "Recent events (" + items.size() + ", newest first):"
                : "Recent events (" + items.size() + ", newest first, ↑/↓ scroll & expand, / filter):";
        Theme.put(graphics, ix, iy, iw, listHeader, Theme.inkSecondary());
        iy++;

        int listRows = Math.max(1, oy + oh - 2 - iy);
        if (items.isEmpty()) {
            String empty = hasFilter ? "No matching events" : "No events recorded yet.";
            Theme.put(graphics, ix, iy, iw, empty, Theme.inkMuted());
        } else
            drawScrollableEvents(graphics, ix, iy, iw, listRows, items, selectedIndex);

        if (!touchMode) {
            graphics.setBackgroundColor(Theme.surface());
            String actions = filteringEvents
                    ? "Type query   Enter apply   Esc clear"
                    : "↑↓ select/expand   / filter   Esc close";
            Theme.put(graphics, ix, oy + oh - 2, iw, actions, Theme.inkMuted());
        }
    }

    private static void drawSummaryLine(
            TextGraphics graphics, int x, int y, int width,
            int total, int critical, int warm, int good) {
        int col = x;
        int limit = x + width;
        col = putPiece(graphics, col, y, limit, "Total: " + total + " events  ·  ", Theme.inkSecondary(), false);
        col = putPiece(graphics, col, y, limit, critical + " critical", Theme.critical(), true);
        col = putPiece(graphics, col, y, limit, "  ·  ", Theme.inkMuted(), false);
        col = putPiece(graphics, col, y, limit, warm + " warm", Theme.warm(), true);
        col = putPiece(graphics, col, y, limit, "  ·  ", Theme.inkMuted(), false);
        putPiece(graphics, col, y, limit, good + " good", Theme.good(), true);
    }

    private static void drawScrollableEvents(
            TextGraphics graphics, int x, int y, int w, int maxRows,
            List<EventLogBuffer.Event> items, int selectedIndex) {
        int sel = Math.max(0, Math.min(selectedIndex, items.size() - 1));
        int prefixW = 13; // "› 21:44:12 ● "
        int msgW = Math.max(8, w - prefixW);
        List<String> wrappedSelected = wrapText(items.get(sel).message(), msgW);
        int selectedHeight = Math.min(maxRows, wrappedSelected.size());

        int halfRemaining = Math.max(0, (maxRows - selectedHeight) / 2);
        int start = Math.max(0, sel - halfRemaining);
        if (start + maxRows - selectedHeight + 1 > items.size())
            start = Math.max(0, items.size() - (maxRows - selectedHeight + 1));

        int curY = y;
        int remaining = maxRows;
        for (int index = start; index < items.size() && remaining > 0; index++) {
            EventLogBuffer.Event event = items.get(index);
            String time = CLOCK.format(event.time());
            TextColor dotColor = severityColor(event.severity());
            if (index == sel) {
                TextColor textColor = event.severity() == EventLogBuffer.Severity.GOOD
                        ? Theme.accent() : dotColor;
                graphics.setBackgroundColor(Theme.raised());
                for (int sub = 0; sub < wrappedSelected.size() && remaining > 0; sub++) {
                    graphics.fillRectangle(new TerminalPosition(x, curY), new TerminalSize(w, 1), ' ');
                    if (sub == 0) {
                        Theme.put(graphics, x, curY, 2, "› ", Theme.accent(), true);
                        Theme.put(graphics, x + 2, curY, 8, time, Theme.inkSecondary(), true);
                        Theme.put(graphics, x + 10, curY, 3, " " + StatusPill.DOT + " ", dotColor, true);
                    }
                    Theme.put(graphics, x + prefixW, curY, Math.max(0, w - prefixW),
                            wrappedSelected.get(sub), textColor, true);
                    curY++;
                    remaining--;
                }
                graphics.setBackgroundColor(Theme.surface());
            } else {
                Theme.put(graphics, x + 2, curY, 8, time, Theme.inkMuted());
                Theme.put(graphics, x + 10, curY, 3, " " + StatusPill.DOT + " ", dotColor);
                TextColor msgColor = event.severity() == EventLogBuffer.Severity.CRITICAL
                        ? Theme.critical() : Theme.inkMuted();
                Theme.put(graphics, x + prefixW, curY, Math.max(0, w - prefixW), event.message(), msgColor);
                curY++;
                remaining--;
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

    private static int putPiece(
            TextGraphics graphics, int col, int y, int limit, String text, TextColor color, boolean bold) {
        if (col >= limit || text == null || text.isEmpty())
            return col;
        String clipped = Theme.clipToWidth(text, limit - col);
        Theme.put(graphics, col, y, clipped.length(), clipped, color, bold);
        return col + clipped.length();
    }

    private static TextColor severityColor(EventLogBuffer.Severity severity) {
        return switch (severity) {
            case GOOD -> Theme.good();
            case WARM -> Theme.warm();
            case CRITICAL -> Theme.critical();
        };
    }
}
