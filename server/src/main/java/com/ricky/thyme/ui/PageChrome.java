package com.ricky.thyme.ui;

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.graphics.TextGraphics;
import com.ricky.thyme.ui.widgets.Dock;

/**
 * Shared page chrome: dock labels, footer bar, and responsive overlay geometry.
 */
public final class PageChrome {

    private static final String[] DOCK_LABELS = {"Home", "Containers"};

    private PageChrome() {
    }

    /** Bounds of a centered or full-width drill-in overlay. */
    public record OverlayRect(int x, int y, int width, int height) {
        public boolean contains(int col, int row) {
            return col >= x && col < x + width && row >= y && row < y + height;
        }
    }

    public static OverlayRect computeOverlayRect(TerminalSize size) {
        if (size == null || size.getColumns() < 48 || size.getRows() < 15) {
            return null;
        }
        return computeOverlayRect(size.getColumns(), size.getRows() - 1);
    }

    public static OverlayRect computeOverlayRect(int width, int height) {
        boolean fullWidth = width < 100;
        int overlayWidth = fullWidth ? width
                : Math.max(44, Math.min(width - 4, (int) Math.round(width * 0.85)));
        int overlayHeight = Math.max(11, Math.min(height - 1, (int) Math.round(height * 0.90)));
        int x = fullWidth ? 0 : (width - overlayWidth) / 2;
        int y = Math.max(2, (height - overlayHeight) / 2 + 1);
        return new OverlayRect(x, y, overlayWidth, overlayHeight);
    }

    public static void drawFooter(
            TextGraphics graphics,
            int width,
            int y,
            int activeDockIndex,
            boolean touchMode,
            String hints,
            TextColor hintColor) {
        graphics.setForegroundColor(Theme.hairline());
        graphics.drawLine(0, y, width - 1, y, Theme.H);
        if (!touchMode) {
            Dock.draw(graphics, 1, y, width - 2, DOCK_LABELS, activeDockIndex);
        }
        if (hints == null || hints.isEmpty()) {
            return;
        }
        int hintsX = Math.max(1, width - hints.length() - 1);
        if (hintsX > 25) {
            Theme.put(graphics, hintsX, y, hints.length(), hints,
                    hintColor == null ? Theme.inkMuted() : hintColor);
        }
    }
}
